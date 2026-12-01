# The AI agents

MediBrief uses **three agents** and **two AI extraction steps**, split across two providers:

| Step | Class | Provider | Model (default) | Key |
|---|---|---|---|---|
| Voice → text | `TranscriptionService` | Groq | `whisper-large-v3-turbo` | `GROQ_API_KEY` |
| Report, prescription and medicine-photo images → structured text | `ReportExtractionService` | Gemini | `gemini-3.8-flash` | `GEMINI_API_KEY` |
| Initial summary, then complete summary with the Q&A | `SummaryAgent` | Groq | `openai/gpt-oss-120b` | `GROQ_API_KEY` |
| Follow-up questions | `FollowUpAgent` | Gemini | `gemini-3.8-flash` | `GEMINI_API_KEY` |
| Doctor-format summary | `FormatterAgent` | Groq | `openai/gpt-oss-120b` | `GROQ_API_KEY` |

Why this split: Gemini reads images and handwriting (the Groq text models do not accept images), and
the Follow-up Agent makes the most calls per visit, so it runs on Gemini to keep Groq's daily token
limit free for the summary and the formatter.

Every provider and model comes from `application.yml` (`ai.providers.*`, `ai.agents.*`). Nothing is
hard-coded in Java, so switching a model (or moving an agent to the other provider) is a config change.

## How every AI step works

Both Groq and Gemini expose **OpenAI-compatible APIs**, so `AiProvidersConfig` builds Spring AI's OpenAI
client for each agent with that provider's base URL, key, model and options, and injects it by name
(e.g. `@Qualifier("summaryChatClient")`). At startup it logs each agent's provider and model (never the
key) and refuses to start if a key is missing.

All three agents and the report extractor go through **`AgentCall`**:

1. **Token guard** (`TokenGuard`): for Groq, estimate the call size (characters ÷ 4 + max answer
   length) and wait if it would push the last minute over ~7,000 tokens (free tier: 8K/min).
2. **Call the model** in JSON mode (`response_format: json_object`). The system prompt contains the
   exact JSON schema. For the gpt-oss reasoning models, `reasoning_effort: low` keeps reasoning tokens
   down; only the final answer content is parsed, never the reasoning text.
3. **Rate limits** (`RateLimitRetry`): on HTTP 429 or 5xx, wait for the provider's `retry-after`
   header if it sent one, otherwise 2 s, 4 s, 8 s; after 3 retries the step fails gracefully with a
   message the patient can read.
4. **Parse** with Jackson after removing ```json fences. If the answer is not valid JSON, ask **once**
   more with "Your previous reply was not valid JSON. Return valid JSON only…". If it still fails,
   the step is marked FAILED and the raw answers are kept.
5. **Agent log**: one `agent_logs` row per step: agent, provider, model, input, raw output,
   reasoning, prompt/completion/total tokens (from the API's `usage` field), time, success.

Shared rules in every prompt (`backend/src/main/resources/prompts/`): the agent **assists a doctor**,
never diagnoses, never suggests treatment, uses **only facts in its inputs**, copies numbers exactly,
and tags facts with their source: `[Patient]`, `[Report: <type>, <date>]`, `[Answer to Q<n>]`
(and `[Profile]`, `[Medicine photo]`, `[Patient, corrected]`).

```mermaid
sequenceDiagram
    autonumber
    participant P as Patient app
    participant O as VisitOrchestrator
    participant X as Report Extractor (Gemini vision)
    participant T as Transcriber (Groq Whisper)
    participant S as Summary Agent (Groq)
    participant F as Follow-up Agent (Gemini)
    participant M as Formatter Agent (Groq)
    participant V as SummaryVerifier (code)
    participant L as Case log (append-only)

    P->>X: upload report / prescription / medicine photo
    X-->>L: (stored on the report) extracted text, type MEDICINE for a medicine pack
    P->>O: create visit (voice + document ids, or none)
    O->>T: audio
    T-->>O: transcript
    O->>L: TRANSCRIPT, REPORT_EXTRACTION entries
    O->>S: pass 1: profile + transcript + documents + categories
    S-->>O: initial summary (medicine photos matched to the prescription), category
    O->>L: INITIAL_SUMMARY (never edited)
    loop until done or max-questions reached
        O->>F: initial summary + patient's words + documents + Q&A so far + doctor's own questions
        F-->>O: done? / next question, reasoning
        O->>L: QUESTION
        P->>O: answer (text or voice)
        O->>L: ANSWER
    end
    Note over P,O: status REVIEW: the patient checks everything, may correct it, presses Submit
    P->>O: submit (+ changed description / answers)
    O->>L: DESCRIPTION_EDIT / ANSWER_EDIT (only what changed), SUBMITTED
    O->>S: pass 2: initial summary + every Q&A + corrections
    S-->>O: complete summary
    O->>L: UPDATED_SUMMARY
    O->>M: template + profile + complete summary + raw extractions
    M-->>O: formattedSummary, reasoning
    O->>L: FINAL_SUMMARY
    O->>V: check lab values against the reports
    V-->>O: warnings (shown to the doctor)
```

---

## 0. Extraction steps (AI-powered, not agents)

### TranscriptionService: Groq Whisper
- Spring AI's OpenAI transcription client pointed at Groq (`POST /openai/v1/audio/transcriptions`),
  model `whisper-large-v3-turbo`, `language=en`. The Android app records `.m4a`.
- Retried on 429/5xx like every other call; logged in the agent log (Whisper reports no tokens).
- An empty transcript becomes "We could not hear any speech… please record again" for the patient.

### ReportExtractionService: Gemini vision
- **When:** right after a document is uploaded, in the background (`@Async`), so the app does not wait.
- **Input:** the image, or each PDF page rendered to a PNG with PDFBox (first 5 pages), sent as base64
  `image_url` data URLs in the OpenAI-compatible message format.
- **What it can be:** a lab report, a prescription, an imaging report, a discharge summary, or a
  **photo of a medicine pack** (strip, bottle, box). The model decides first; a medicine pack is
  `reportType: MEDICINE`, with each medicine's name (brand and salt), strength, and no frequency.
- **Output record `ReportExtraction`:** `reportType`, `reportDate`, `labName`,
  `findings[] {test, value, unit, referenceRange, flag}`, `medications[] {name, dose, frequency, confidence}`,
  `otherText`, overall `confidence`.
- **Prompt (`report-extraction.md`):** extract meaning, not raw OCR; keep each value with its own test;
  copy numbers exactly; `value` holds only the result (flags go in `flag`); unclear handwritten
  medicines are marked `LOW` confidence: never a silent guess.
- Stored as readable text (`Report.extractedText`, immutable once set) and as JSON. Uncertain
  medicines are written as `[UNCERTAIN - hard to read, needs confirmation]`; a medicine pack is listed
  under "Medicine pack shows:".

---

## 1. Summary Agent: `SummaryAgent` (Groq), runs twice

**Pass 1, `run()`: the initial summary.**

| | |
|---|---|
| **Role** | Write a short, factual initial summary of what the patient said and what the documents show, match medicine photos to the prescription, and choose the complaint category. The Follow-up Agent reads this summary. |
| **Input** | Patient profile, transcript, extracted text of every attached document, the complaint categories (`QuestionCategory`). |
| **Output** | `SummaryResult { summary, complaintCategory, reasoning }` |
| **Prompt** | `prompts/summary-agent.md` |
| **Key rules** | Only facts from the inputs, with source tags. Copy numbers exactly. Keep uncertain prescription items marked uncertain. Each medicine photo gets one line: "matches prescription item …" (with any strength difference), "NOT on any attached prescription", or "no prescription attached to compare". Never decides which is right. |
| **Guard in code** | An unknown category becomes `general`. Saved once as `INITIAL_SUMMARY`, never modified. |

**Pass 2, `update()`: the complete summary.** Runs when the patient presses Submit.

| | |
|---|---|
| **Role** | Add everything learned from the follow-up answers, and the patient's corrections from the review page, to the initial summary. |
| **Input** | Patient profile, initial summary, every question with its answer, the corrections. |
| **Output** | `UpdateResult { summary, reasoning }` |
| **Prompt** | `prompts/summary-update.md` |
| **Key rules** | Keep every earlier fact and tag. Add answers tagged `[Answer to Q<n>]`, and a "Follow-up questions and answers" group listing every Q&A. A later answer that contradicts an earlier statement wins, and the change is shown. Corrections are tagged `[Patient, corrected]`. "I don't know" goes under "Points to clarify". |
| **Guard in code** | Saved once as `UPDATED_SUMMARY`. A "Try again" after the formatter failed reuses it instead of calling the agent again. |

## 2. Follow-up Agent: `FollowUpAgent` (Gemini), the agent loop

| | |
|---|---|
| **Role** | Act as the doctor taking a history: decide the single most useful next question, or that nothing important is missing. |
| **Input** | The Summary Agent's initial summary, the patient's own words, the documents' extracted text, every question and answer so far (Q1/A1…), **the doctor's own questions** for the visit's category plus their "General" ones, questions asked and the maximum. |
| **Output** | `FollowUpResult { done, question, fromDoctorList, reasoning }` |
| **Prompt** | `prompts/follow-up-agent.md` |
| **Key rules** | One short, simple question at a time. Never repeat a question or ask about anything already known. The doctor's own questions come first (skipped if already answered). Then it works out what else a doctor would need (onset, change, severity, related symptoms, medicines taken). Uses the documents: confirms an uncertain prescription item, asks about a medicine photo that is not on the prescription or has a different strength. |
| **Guards in code** | The **backend** enforces `ai.agents.follow-up.max-questions` (default 6): when it is reached the visit moves to REVIEW **without calling the model**. `done: false` with an empty question is treated as done. |

**No question is hard-coded.** Each doctor has their own list in the `doctor_questions` table, one
category per question (`general`, `fever`, `cough`, `cold`, `headache`, `stomach-pain`,
`diabetes-follow-up`). Every doctor starts with five starter questions and manages the list on the
website (**Follow-up questions** page). See [agent-loop.md](agent-loop.md).

## 3. Formatter Agent: `FormatterAgent` (Groq)

| | |
|---|---|
| **Role** | Write the final summary in **exactly** the doctor's format. The only place the doctor's structure is created. |
| **Input** | The shared consultation layout, the visit's patient profile snapshot, the **complete summary** from the Summary Agent's second pass, and the **raw** report extractions. |
| **Output** | `FormatterResult { formattedSummary (markdown), reasoning }` |
| **Prompt** | `prompts/formatter-agent.md` |
| **Key rules** | Template sections in order ("Not reported" if empty). Lab values from the raw extractions. Keep source tags, corrections, medicine-photo matches and uncertain markers. Readable in under a minute. |
| **After it runs** | The queue's one-line chief complaint is taken from the complaint (or symptoms/history) section. `SummaryVerifier` (plain code) checks every lab-like value in the summary against the reports and shows visible warnings; it never blocks the doctor. |

New visits use the same consultation layout. The website displays the patient details and saved health history from the visit snapshot and the follow-up Q&A from the case log.

---

## Rate limits to know (free tiers)

- **Groq:** `openai/gpt-oss-120b` about 30 requests/min, 8K tokens/min, 200K tokens/day; Whisper about
  20 requests/min and 2,000/day. The token guard and retries handle the per-minute limits.
- **Gemini:** limits are per Google Cloud project and shown in AI Studio. On free keys this can be as
  low as about 20 requests per model per day, while one visit uses about 1 call per document plus up to
  6 follow-up calls. If you hit it, use a paid key, or move the Follow-up Agent to Groq in
  `application.yml` (`ai.agents.follow-up.provider: groq`, `model: openai/gpt-oss-120b`).

## Where to look in the demo

- **Doctor website → visit → "AI trace" tab:** every call in order, with provider, model, tokens,
  time, the agent's own reasoning, and the full input and output.
- **Database:** `case_entries` (the append-only log) and `agent_logs`.
- **Smoke test:** `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,smoke` runs one full visit with
  the real keys and prints the same trace.
