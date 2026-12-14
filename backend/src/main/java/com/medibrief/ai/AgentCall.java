package com.medibrief.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.content.Media;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.medibrief.agentlog.AgentLogService;
import com.medibrief.config.AiProperties;

/**
 * Runs ONE AI step and returns its answer as a Java record. Used by the three agents
 * and by the report extractor. In order:
 *
 *  1. Token guard: for Groq, wait if this call would go over the tokens-per-minute limit.
 *  2. Call the model (JSON mode is set on the client). 429 / 5xx are retried by {@link RateLimitRetry}.
 *  3. Parse the answer with Jackson, after removing ```json fences.
 *  4. If it is not valid JSON, ask ONCE more with a short "return valid JSON only" message.
 *  5. Always write one agent-log row: provider, model, input, raw output, reasoning, tokens, time.
 *
 * Only the answer content is parsed. The reasoning text of reasoning models (gpt-oss)
 * comes back in a separate field and is never mixed into it.
 */
@Component
public class AgentCall {

    private static final Pattern CODE_FENCE = Pattern.compile("^```[a-zA-Z]*\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final String JSON_CORRECTION =
            "Your previous reply was unreadable or did not match the schema. Return valid JSON only, exactly matching the schema "
                    + "in the instructions. No other text.";

    /** What to run: which agent, its client and settings, the prompt, and what it belongs to. */
    public record Request(
            String agentName,
            AiProperties.Agent settings,
            ChatClient client,
            String promptFile,
            String systemPrompt,
            String userText,
            List<Media> media,
            Long visitId,
            Long reportId) {
    }

    private record Reply(String text, Integer promptTokens, Integer completionTokens, Integer totalTokens,
                         String finishReason) {
    }

    private final RateLimitRetry retry;
    private final TokenGuard tokenGuard;
    private final AgentLogService agentLogs;
    private final ObjectMapper json;

    public AgentCall(RateLimitRetry retry, TokenGuard tokenGuard, AgentLogService agentLogs) {
        this.retry = retry;
        this.tokenGuard = tokenGuard;
        this.agentLogs = agentLogs;
        // Forgiving where it is safe: extra fields are ignored, enum values match in any case,
        // and an unknown enum value becomes null (the agent code then applies a default).
        this.json = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL)
                .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
                .build();
    }

    public <T> T run(Request req, Class<T> outputType, Function<T, String> reasoningOf) {
        return run(req, outputType, reasoningOf, true);
    }

    /** A step with a fallback can switch providers instead of waiting for HTTP backoff. */
    public <T> T run(Request req, Class<T> outputType, Function<T, String> reasoningOf,
                     boolean retryProviderFailures) {
        return run(req, outputType, reasoningOf, retryProviderFailures, value -> true);
    }

    public <T> T run(Request req, Class<T> outputType, Function<T, String> reasoningOf, Predicate<T> valid) {
        return run(req, outputType, reasoningOf, true, valid);
    }

    private <T> T run(Request req, Class<T> outputType, Function<T, String> reasoningOf,
                      boolean retryProviderFailures, Predicate<T> valid) {
        long start = System.currentTimeMillis();
        String logInput = "[prompt: prompts/" + req.promptFile() + "]\n" + req.userText()
                + (req.media().isEmpty() ? "" : "\n[" + req.media().size() + " image(s) attached]");

        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(req.systemPrompt()));
        messages.add(UserMessage.builder().text(req.userText()).media(req.media()).build());

        List<Reply> replies = new ArrayList<>();
        try {
            Reply first = send(req, messages, retryProviderFailures);
            replies.add(first);
            T value = tryParse(first.text(), outputType);
            if (value == null || !valid.test(value)) {
                // A blank JSON-mode reply has nothing to feed back. Resend the original media and input.
                if (first.text() == null || first.text().isBlank()) {
                    messages.set(1, UserMessage.builder().text(req.userText() + "\n\n" + JSON_CORRECTION)
                            .media(req.media()).build());
                } else {
                    messages.add(new AssistantMessage(first.text()));
                    messages.add(new UserMessage(JSON_CORRECTION));
                }
                Reply second = send(req, messages, retryProviderFailures);
                replies.add(second);
                value = tryParse(second.text(), outputType);
            }
            if (value == null || !valid.test(value)) {
                Reply last = replies.get(replies.size() - 1);
                String why = "length".equalsIgnoreCase(last.finishReason())
                        ? " (the answer was cut off: max-output-tokens may be too low)" : "";
                log(req, logInput, rawOutputs(replies), null, replies, start, false);
                throw new AgentStepException(req.agentName() + " failed: the AI's answer could not be read as JSON"
                        + why + ".", null);
            }
            log(req, logInput, rawOutputs(replies), reasoningOf.apply(value), replies, start, true);
            return value;
        } catch (AgentStepException e) {
            throw e;
        } catch (RuntimeException e) {
            String output = "ERROR: " + e.getMessage() + (replies.isEmpty() ? "" : "\n\n" + rawOutputs(replies));
            log(req, logInput, output, null, replies, start, false);
            String reason = e instanceof AiUnavailableException ? e.getMessage() : req.agentName() + " failed: " + e.getMessage();
            throw new AgentStepException(reason, e);
        }
    }

    private Reply send(Request req, List<Message> messages, boolean retryProviderFailures) {
        String provider = req.settings().provider();
        // Rough estimate: about 4 characters per token, plus the longest answer we allow.
        int promptChars = messages.stream().mapToInt(m -> m.getText() == null ? 0 : m.getText().length()).sum();
        int estimate = (promptChars + 3) / 4
                + (req.settings().maxOutputTokens() == null ? 500 : req.settings().maxOutputTokens());
        TokenGuard.Reservation reservation = tokenGuard.reserve(provider, estimate);

        Supplier<ChatResponse> call = () -> req.client().prompt().messages(messages).call().chatResponse();
        ChatResponse response = retryProviderFailures ? retry.call(req.agentName(), call) : call.get();

        Usage usage = response == null || response.getMetadata() == null ? null : response.getMetadata().getUsage();
        Integer prompt = usage == null ? null : positiveOrNull(usage.getPromptTokens());
        Integer completion = usage == null ? null : positiveOrNull(usage.getCompletionTokens());
        Integer total = usage == null ? null : positiveOrNull(usage.getTotalTokens());
        tokenGuard.recordActual(provider, reservation, total);

        String text = response == null || response.getResult() == null ? null : response.getResult().getOutput().getText();
        String finish = response == null || response.getResult() == null ? null
                : response.getResult().getMetadata().getFinishReason();
        return new Reply(text, prompt, completion, total, finish);
    }

    /** Returns the parsed record, or null if the text is not valid JSON for it. */
    <T> T tryParse(String text, Class<T> type) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String cleaned = text.strip();
        Matcher fence = CODE_FENCE.matcher(cleaned);
        if (fence.matches()) {
            cleaned = fence.group(1).strip();
        }
        try {
            return json.readValue(cleaned, type);
        } catch (Exception e) {
            return null;
        }
    }

    private void log(Request req, String input, String output, String reasoning, List<Reply> replies,
                     long start, boolean success) {
        agentLogs.record(new AgentLogService.Entry(req.visitId(), req.reportId(), req.agentName(),
                req.settings().provider(), req.settings().model(), input, output, reasoning,
                sum(replies, Reply::promptTokens), sum(replies, Reply::completionTokens), sum(replies, Reply::totalTokens),
                System.currentTimeMillis() - start, success));
    }

    private static String rawOutputs(List<Reply> replies) {
        if (replies.size() == 1) {
            return replies.get(0).text();
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < replies.size(); i++) {
            sb.append(i == 0 ? "FIRST ANSWER (unreadable or invalid):\n" : "\n\nAFTER CORRECTION:\n").append(replies.get(i).text());
        }
        return sb.toString();
    }

    private static Integer sum(List<Reply> replies, Function<Reply, Integer> f) {
        Integer total = null;
        for (Reply r : replies) {
            Integer v = f.apply(r);
            if (v != null) {
                total = (total == null ? 0 : total) + v;
            }
        }
        return total;
    }

    private static Integer positiveOrNull(Integer v) {
        return v == null || v <= 0 ? null : v;
    }
}
