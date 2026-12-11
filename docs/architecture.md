# Architecture

MediBrief has three parts: a **patient Android app**, a **Spring Boot backend** that runs the AI
agents, and a **doctor website**. Only the backend talks to the AI provider and the database.

```mermaid
flowchart LR
    subgraph Phone["Patient app (Kotlin, Jetpack Compose)"]
        A1[Choose doctor and add audio or a description]
        A2[Attach reports and medicine images and select health history]
        A3[Answer intake clarifications and follow-up questions]
        A4[Check, edit, submit]
    end

    subgraph Backend["Backend (Java 21, Spring Boot 3.5, Spring AI)"]
        API[REST API + JWT security]
        ORCH[VisitOrchestrator]
        EXT[ReportExtractionService<br/>vision model, @Async]
        TR[TranscriptionService]
        SA[Summary Agent<br/>pass 1 + pass 2]
        FA[Follow-up Agent]
        FO[Formatter Agent]
        VER[SummaryVerifier<br/>plain code, no AI]
        LOG[(Append-only case log<br/>+ agent log)]
        FILES[(StorageService<br/>local disk)]
    end

    subgraph Web["Doctor website (React + Vite + TypeScript)"]
        W1[Queue]
        W2[Summary + originals + AI trace]
        W3[Visit history and follow-up settings]
    end

    LLM{{"AI providers<br/>Groq Whisper for audio<br/>DeepSeek Flash for chat and vision when configured"}}
    DB[(MySQL 8)]

    A1 & A2 & A3 & A4 -->|HTTPS + JWT| API
    W1 & W2 & W3 -->|HTTPS + JWT| API
    API --> ORCH
    API --> EXT
    ORCH --> TR --> LLM
    ORCH --> SA --> LLM
    ORCH --> FA --> LLM
    ORCH --> FO --> LLM
    ORCH --> VER
    EXT --> LLM
    ORCH --> LOG
    EXT --> FILES
    LOG --> DB
```

## Backend layers

Conventional Spring Boot layering: **controller → service → repository**, one package per feature.

| Package | Responsibility |
|---|---|
| `auth`, `security` | Register / login, JWT creation and checking, role rules (`PATIENT`, `DOCTOR`). |
| `report`, `report.extraction`, `storage` | Upload, file-type check by magic bytes, local storage, background extraction with the configured vision provider. |
| `visit` | Patient visit API (incl. review + submit), `VisitService` (ownership + input checks), `VisitOrchestrator` (the workflow). |
| `user` | Patient profiles and independently saved health history versions. The visit snapshots the entries the patient chooses to share. |
| `agents` | The three agents (Summary with two passes, Follow-up, Formatter): each builds its input and declares its output record. |
| `ai` | `AgentCall` (JSON call + one correction retry + agent log), `RateLimitRetry` (429/5xx with retry-after or 2/4/8 s backoff), `TokenGuard` (Groq tokens/minute), `ProviderErrorHandler`, `PromptLoader`. |
| `config` | `AiProperties` (the `ai:` section of application.yml) and `AiProvidersConfig` (one client per agent, key check at startup). |
| `transcription` | Voice → text with Groq Whisper. |
| `caselog`, `agentlog` | Append-only case log and the AI trace. Repositories expose insert + read only. |
| `verify` | `SummaryVerifier`: checks lab values in the final summary against the reports. |
| `question` | The doctor's own follow-up questions (`doctor_questions` table), the fixed categories (`QuestionCategory`), five starter questions per new doctor, CRUD under `/api/doctor/questions`. |
| `doctor` | Doctor queue, visit detail, AI trace, report files, and the shared consultation layout. |
| `eval` | Evaluation runner (profile `eval`). |
| `seed` | Demo data and synthetic report images (profile `dev`). |

## Data model

```mermaid
erDiagram
    USERS ||--o| PATIENT_PROFILES : has
    USERS ||--o{ PATIENT_HEALTH_VERSIONS : saves
    USERS ||--o| DOCTOR_PROFILES : has
    USERS ||--o{ DOCTOR_QUESTIONS : "own follow-up questions"
    USERS ||--o{ REPORTS : uploads
    USERS ||--o{ VISITS : "patient / doctor"
    VISITS }o--o{ REPORTS : "visit_reports"
    VISITS ||--o{ VISIT_RECORDINGS : "ordered recordings"
    VISITS ||--o{ CONSULTATION_NOTES : "doctor-entered notes"
    VISITS ||--o{ CASE_ENTRIES : "append-only log"
    VISITS ||--o{ AGENT_LOGS : "AI trace"
    REPORTS ||--o{ AGENT_LOGS : "extraction trace"

    VISITS {
        string status "CREATED..FOLLOW_UP, REVIEW, FORMATTING, READY / FAILED"
        string complaint_category
        int questions_asked
        int max_questions
        text warnings
    }
    CASE_ENTRIES {
        int sequence_no
        string type "RECORDING_TRANSCRIPT, TRANSCRIPT, PATIENT_PROFILE, REPORT_EXTRACTION, INITIAL_SUMMARY, QUESTION, ANSWER, DESCRIPTION_EDIT, ANSWER_EDIT, SUBMITTED, UPDATED_SUMMARY, FINAL_SUMMARY"
        text content
    }
    AGENT_LOGS {
        string agent_name
        text input_text
        text output_text
        text reasoning
        string model
        long latency_ms
        bool success
    }
```

## Key design decisions

1. **Append-only case log.** Nothing about a case is ever edited. The initial summary is written once, each
   question and answer is appended, the patient's review-page corrections are appended as new entries, the
   Q&A is folded into the summary once (Summary Agent pass 2), and structure is created only once at the end
   by the Formatter Agent.
   Rewriting a summary every round would let facts drift or disappear. `CaseEntry` is `@Immutable` and its
   repository has no update/delete methods.
2. **No agent framework.** `VisitOrchestrator` is a plain Spring service. State lives in the database, so the
   follow-up loop continues naturally across separate HTTP requests while the patient takes time to answer.
   A visit with multiple recordings checkpoints each completed transcript in upload order. A retry after a
   transient transcription failure resumes with the first unfinished recording.
3. **Typed agent outputs.** Every agent returns a Java `record` filled from the model's JSON (structured
   output). The code never parses free text.
4. **Everything the AI does is logged.** One `agent_logs` row per AI step: input, output, reasoning, provider,
   model, prompt/completion/total tokens, latency, success. The doctor sees it as the "AI trace".
5. **Code, not the AI, enforces the rules that matter:** the maximum number of questions, that only the
   patient's Submit starts the final summary, who can see what,
   accepted file types, and the number check (`SummaryVerifier`).
6. **One client type.** DeepSeek and Groq expose OpenAI-compatible APIs, so every agent uses Spring
   AI's OpenAI client with its own base URL, key and model from `application.yml`. Moving an agent to another
   model or provider is a config change; keys come only from the environment and are never logged.
7. **Resilient to rate limits and quirky answers.** `RateLimitRetry` handles 429/5xx (retry-after header, else
   2/4/8 s), `TokenGuard` keeps Groq under its tokens-per-minute limit, and `AgentCall` asks once more if an
   answer is not valid JSON. A visit that still fails can be resumed with "Try again", because its state is in
   the case log.

## Security

- JWT (HS256) for both apps, stateless. Patients log in with phone, doctors with email. Passwords use BCrypt.
- URL rules by role (`/api/doctor/**` → DOCTOR, `/api/visits/**` → PATIENT), plus **ownership checks in the
  service layer**: a patient sees only their own reports/visits, and a doctor only visits assigned to them and
  reports attached to those visits. Other people's data returns 404.
- Uploads: file type detected from the bytes (not the client's Content-Type). Only JPG/PNG/WEBP/PDF for reports
  and common audio formats for voice. Size limit 15 MB. Files are stored under random names.
- Secrets only in `backend/.env` (git-ignored). `.env.example` documents them.
- Development-only shortcuts to remove before any real deployment: plain HTTP (the Android app allows cleartext),
  local file storage, demo accounts.
