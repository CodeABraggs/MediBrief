package com.medibrief.transcription;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.audio.transcription.AudioTranscriptionPrompt;
import org.springframework.ai.audio.transcription.TranscriptionModel;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;

import com.medibrief.agentlog.AgentLogService;
import com.medibrief.ai.AgentStepException;
import com.medibrief.ai.AiFailure;
import com.medibrief.ai.AiUnavailableException;
import com.medibrief.ai.RateLimitRetry;
import com.medibrief.common.ApiException;
import com.medibrief.config.AiProperties;
import com.medibrief.storage.FileTypeDetector.FileType;

/**
 * Voice -> text with Groq's Whisper (whisper-large-v3-turbo by default, language "en").
 *
 * Uses Spring AI's OpenAI transcription client pointed at Groq's OpenAI-compatible
 * endpoint. Every call is written to the agent log; Whisper does not report tokens.
 */
@Service
public class TranscriptionService {

    public static final String AGENT_NAME = "Transcriber";
    private static final Logger log = LoggerFactory.getLogger(TranscriptionService.class);

    private final TranscriptionModel whisper;
    private final RateLimitRetry retry;
    private final AgentLogService agentLogs;
    private final AiProperties.Agent settings;

    public TranscriptionService(TranscriptionModel whisper, RateLimitRetry retry, AgentLogService agentLogs,
                                AiProperties ai) {
        this.whisper = whisper;
        this.retry = retry;
        this.agentLogs = agentLogs;
        this.settings = ai.agents().transcription();
    }

    /**
     * Returns the transcript. Throws ApiException (400) if no speech was heard, so the
     * patient can record again, or AgentStepException if the AI call failed.
     */
    public String transcribe(Long visitId, byte[] audio, FileType type) {
        long start = System.currentTimeMillis();
        String input = "[audio recording, " + type.mimeType() + ", " + audio.length + " bytes, language "
                + settings.language() + "]";
        // The API needs a file name to know the audio format.
        ByteArrayResource file = new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return "recording." + type.extension();
            }
        };

        String text;
        try {
            text = retry.call(AGENT_NAME, () -> whisper.call(new AudioTranscriptionPrompt(file)).getResult().getOutput());
        } catch (RuntimeException e) {
            if (visitId == null) {
                log.warn("Transcription failed | {}", AiFailure.describe(e), e);
            }
            record(visitId, input, "ERROR: " + e.getMessage(), start, false);
            throw new AgentStepException(e instanceof AiUnavailableException ? e.getMessage()
                    : "Could not transcribe the recording: " + e.getMessage(), e);
        }

        text = text == null ? "" : text.strip();
        record(visitId, input, text, start, true);
        if (text.isEmpty()) {
            throw ApiException.badRequest("We could not hear any speech in the recording. Please record again.");
        }
        return text;
    }

    private void record(Long visitId, String input, String output, long start, boolean success) {
        agentLogs.record(new AgentLogService.Entry(visitId, null, AGENT_NAME, settings.provider(), settings.model(),
                input, output, null, null, null, null, System.currentTimeMillis() - start, success));
    }
}
