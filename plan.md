# MediBrief original project plan

This plan records the early design. See the [README](README.md) and [architecture notes](docs/architecture.md) for the current workflow.

---

## 1. What we are building

An AI assistant that saves doctors time in hospital OPDs (outpatient departments).

**The problem**
- OPDs are crowded; doctors spend much of each consultation collecting history and reading through reports.
- Patients forget to mention symptoms, or forget to bring reports.
- Elderly patients need someone with them who knows their symptoms.

**The solution**
- Before the visit, the **patient** uses a mobile app to describe their symptoms by voice and upload their reports/prescriptions (photos or PDFs).
- AI agents build a summary, ask the patient a limited number of follow-up questions, and produce a final summary **in the format the doctor prefers**.
- The **doctor** opens a website and sees the formatted summary, the full Q&A, and all the original reports and the patient's own words.

**Scope**
- English only (voice and documents).
- This is a college project for an AI subject. The AI/agent design must be clear and visible in the code, logs, and demo.
- Use only synthetic/test data. Never use real patient data.

**Explicitly out of scope (do NOT build)**
- Red-flag / emergency detection logic.
- Diagnosis or treatment suggestions. The system collects and organises information only.
- Multi-language support.
- Python services, LangGraph, or LangChain (Python). Everything AI-related stays in Java.

---

## 2. Tech stack

| Part | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3.x (latest stable), Maven |
| AI integration | Spring AI 1.x OpenAI client (no auto-configuration), pointed at two OpenAI-compatible providers: **Groq** and **Gemini**. One `ChatClient` per agent, built in `AiProvidersConfig` (see `AI_agent_update`) |
| Speech-to-text | Groq Whisper (`whisper-large-v3-turbo`, language `en`) |
| Report reading | Gemini vision (`gemini-3.8-flash`): images as base64 data URLs, PDF pages rendered to PNG with PDFBox (max 5 pages) |
| Agents | Summary Agent and Formatter Agent on Groq (`openai/gpt-oss-120b`, reasoning effort low); Follow-up Agent on Gemini (`gemini-3.8-flash`) |
| Database | MySQL 8 (installed locally), Spring Data JPA, Flyway migrations |
| File storage | Local filesystem behind a `StorageService` interface (so S3 can be swapped in later) |
| Auth | Spring Security with JWT; two roles: `PATIENT`, `DOCTOR` |
| Patient app | Native Android app in Kotlin (Jetpack Compose, Retrofit), Android Studio |
| Doctor website | React + Vite + TypeScript, simple clean UI |
| Local dev | Local MySQL 8 server (no Docker) |

Model names must **not** be hard-coded. Each agent reads its provider and model from the `ai:` section of
`application.yml` (`ai.providers.*`, `ai.agents.*`), so switching a model is a config change only. Keys come
only from environment variables (`backend/.env`, git-ignored), are never logged, and the backend refuses to
start if one is missing:
- `GROQ_API_KEY` (transcription, Summary Agent, Formatter Agent)
- `GEMINI_API_KEY` (report extraction, Follow-up Agent)
- Optional model overrides: `AI_TRANSCRIPTION_MODEL`, `AI_VISION_MODEL`, `AI_SUMMARY_MODEL`, `AI_FOLLOWUP_MODEL`,
  `AI_FORMATTER_MODEL`, and `MAX_FOLLOW_UP_QUESTIONS`

Every agent returns JSON (JSON mode + the exact schema in its prompt), parsed with Jackson into a record. An
unparsable answer is retried once with a "return valid JSON only" correction. HTTP 429/5xx are retried by
`RateLimitRetry` (retry-after header, else 2 s / 4 s / 8 s), and a per-minute token guard keeps Groq under its
free-tier limit. Each `AgentLog` row records provider, model and prompt/completion/total tokens.

**Team context:** the team knows Spring Boot REST APIs well and only basic Python. Write code that a student learning Spring Boot can read and explain in a viva:
- Simple, conventional layered structure (controller → service → repository).
- Short comments that explain *why*, especially in agent classes.
- No clever abstractions, no unnecessary libraries.

---

## 3. Repository layout

```
/backend        Spring Boot application
/patient-app    Kotlin Android app (Jetpack Compose)
/doctor-web     React + Vite website for doctors
/eval           Synthetic test cases + evaluation outputs
/docs           Architecture diagram, agent descriptions, report material
CLAUDE.md
```

---

## 4. Overall flow

```
PATIENT APP (one page per step)
  1. Chooses a doctor, then records voice describing symptoms ──► Speech-to-text (Groq Whisper) ──► transcript
  2. Next page: adds documents (optional, "I have no documents, continue"): lab reports, prescriptions, or
     photos of medicine packs ──► Vision LLM ──► extracted text (stored per document; type MEDICINE for a pack)

BACKEND (agents)
  3. Summary Agent, pass 1 : transcript + documents ──► INITIAL SUMMARY (written once, never edited);
                             medicine photos are matched to the prescription items
  4. Follow-up Agent       : acts as the doctor. Reads the initial summary + patient's words + documents
                             + Q&A so far + the DOCTOR'S OWN QUESTIONS ──► next question OR "DONE"
       next page in the app: patient answers ──► answer APPENDED to the log
       loop until DONE or max questions reached
  5. Last page in the app  : the patient sees a preview of everything (description, documents, answers),
                             can edit any of it, and presses Submit (edits are APPENDED as corrections)
  6. Summary Agent, pass 2 : initial summary + all Q&A + corrections ──► COMPLETE SUMMARY
  7. Formatter Agent       : complete summary + raw extractions + doctor's template ──► FINAL SUMMARY

DOCTOR WEBSITE
  8. Sees the final summary, full Q&A log, the original transcript, and every original report file
```

### Core design rule: the append-only case log
- Everything that happens in a visit is stored as an **entry** in an append-only log (`case_entries` table).
- Entries are **never updated or deleted**. The initial summary is never rewritten.
- The "current state" of a case = the initial summary + all question/answer entries (and the patient's
  corrections) in order.
- The Q&A is folded into the summary only once, after Submit (Summary Agent pass 2), and structure is created
  only once, at the end, by the Formatter Agent.
- Reason: rewriting a summary every round causes facts to drift or disappear. Appending avoids that.

---

## 5. Data model

Use Flyway migrations. Suggested entities:

**User**
- `id`, `email` (doctors) or `phone` (patients), `passwordHash`, `role` (`PATIENT` / `DOCTOR`), `fullName`, `createdAt`

**PatientProfile**
- `userId`, `age`, `gender`, `knownConditions` (free text, optional)

**DoctorProfile**
- `userId`, `specialization`, `hospitalName`
- `summaryTemplate` (TEXT): the doctor's preferred summary format, written in plain language/markdown. Seed a sensible default (see section 7.3).

**Report** (belongs to a patient, part of their report history)
- `id`, `patientId`, `originalFilename`, `contentType`, `storagePath`, `uploadedAt`
- `reportType` (filled by extraction: e.g. `LAB_REPORT`, `PRESCRIPTION`, `MEDICINE` (photo of a medicine pack), `IMAGING`, `DISCHARGE_SUMMARY`, `OTHER`)
- `reportDate` (if found in the document)
- `extractedText` (TEXT, immutable once set)
- `extractionStatus` (`PENDING`, `DONE`, `FAILED`)
- `extractionConfidence` (`HIGH`, `MEDIUM`, `LOW`)

**Visit** (one OPD visit = one case)
- `id`, `patientId`, `doctorId`, `createdAt`
- `status`: `CREATED` → `TRANSCRIBING` → `SUMMARISING` → `FOLLOW_UP` → `REVIEW` → `FORMATTING` → `READY` (plus `FAILED`)
- `complaintCategory` (chosen by the Summary Agent: one of the question categories, or `general`)
- `questionsAsked` (int), `maxQuestions` (int, default from config)

**VisitReport** (join table: which reports from the history are attached to this visit)

**CaseEntry** (append-only log)
- `id`, `visitId`, `sequenceNo`, `type`, `content` (TEXT), `createdAt`
- `type` values: `TRANSCRIPT`, `REPORT_EXTRACTION`, `INITIAL_SUMMARY`, `QUESTION`, `ANSWER`, `DESCRIPTION_EDIT`,
  `ANSWER_EDIT` ("Q2: new answer"), `SUBMITTED`, `UPDATED_SUMMARY`, `FINAL_SUMMARY`
- Repository must expose insert and read methods only. No update or delete methods.

**DoctorQuestion** (the doctor's own follow-up questions)
- `id`, `doctorId`, `category`, `text`, `createdAt`

**AgentLog** (makes the AI visible for the project demo and the evaluation)
- `id`, `visitId`, `agentName`, `inputText`, `outputText`, `reasoning`, `model`, `latencyMs`, `createdAt`
- Every LLM call made by any agent or extractor must write one row.

---

## 6. The doctor's follow-up questions (how the Follow-up Agent is "taught")

- **Nothing is hard-coded.** Each doctor keeps their own list of questions in the `doctor_questions` table and
  manages it on the website (**Follow-up questions** page): add, edit, delete.
- Every question has a **category**: `general` (asked in every visit), `fever`, `cough`, `cold`, `headache`,
  `stomach-pain`, `diabetes-follow-up` (`QuestionCategory`). The Summary Agent puts each visit in one category.
- Every new doctor (and every existing doctor, via migration V4) starts with **five starter questions**:

| Category | Starter question |
|---|---|
| General | Since when have you had this problem, and is it getting better, worse or staying the same? |
| General | Which medicines are you taking now, including any you bought without a prescription? |
| General | Are you allergic to any medicine or food? |
| Fever | Did you check your temperature at home? What was the highest reading? |
| Diabetes follow-up | What were your last sugar readings at home, and were they before or after food? |

- In a visit, the Follow-up Agent gets the doctor's questions of the visit's category plus the General ones. It
  asks them first (in simple words, skipping any already answered), then works out what else a doctor would
  need from what the patient said and their documents.

---

## 7. The agents

Each agent is its own Spring `@Service` class in `backend/.../agents/`, with:
- its own system prompt stored as a resource file in `backend/src/main/resources/prompts/` (so prompts are easy to read and change),
- a typed Java `record` for its output, filled using Spring AI structured output (`.entity(...)`),
- a call to `AgentLogService` recording input, output, reasoning, model, and latency.

Agents never diagnose, never suggest treatment, and never invent information that is not in their inputs.

### 7.0 Extraction steps (not agents, but LLM-powered)

**TranscriptionService**
- Input: an audio file from the patient app (m4a/wav).
- Calls Groq Whisper (`language=en`), returns plain text, and stores it as a `TRANSCRIPT` case entry.

**ReportExtractionService**
- Runs asynchronously (`@Async`) when a report is uploaded, so the app doesn't wait.
- Sends the image (or each PDF page rendered as an image, using Apache PDFBox) to the vision model.
- Prompt goal: extract the **meaning**, not just raw OCR text. Preserve which value belongs to which test.
- Output record: `reportType`, `reportDate`, `labName`, `findings` (list of `{test, value, unit, referenceRange, flag}`), `medications` (list of `{name, dose, frequency, confidence}`), `otherText` (impressions/notes), and an overall `confidence`.
- Handwritten prescriptions: if a medicine name is unclear, mark it `LOW` confidence. Never guess silently.
- Store the result as readable text in `Report.extractedText` (and keep the JSON too if useful).

### 7.1 Summary Agent (runs twice)

**Pass 1: initial summary**
- **Input:** patient profile (age, gender, known conditions), the transcript, the extracted text of every attached document, and the list of question categories.
- **Job:** write a clear, factual initial summary of what the patient said and what the documents show, match every medicine photo to the prescription items ("matches …", "different strength", "NOT on any attached prescription"), then choose the best matching `complaintCategory`.
- **Output record:** `{ summary: String, complaintCategory: String, reasoning: String }`
- **Rules:**
  - Only use facts present in the inputs. Mark report-derived facts with their source, e.g. `[Report: CBC, 28-Oct-2026]`, and patient statements with `[Patient]`.
  - Copy numbers exactly as extracted.
  - Note low-confidence prescription items as uncertain.
- Saved once as an `INITIAL_SUMMARY` entry. Never modified afterwards. The Follow-up Agent reads it.

**Pass 2: complete summary** (after the patient submits)
- **Input:** patient profile, the initial summary, every question with its answer, and the patient's corrections from the review page.
- **Job:** add everything learned from the answers (tagged `[Answer to Q<n>]`) and the corrections (`[Patient, corrected]`) to the summary, with a "Follow-up questions and answers" group. A later answer that contradicts an earlier statement wins, and the change is shown.
- **Output record:** `{ summary: String, reasoning: String }`, saved once as `UPDATED_SUMMARY`. This is what the Formatter Agent formats.

### 7.2 Follow-up Agent (the agent loop)

- **Input:** the initial summary (from the Summary Agent), the patient's own words, the documents' extracted text, all `QUESTION`/`ANSWER` entries so far (in order), the doctor's own questions for `complaintCategory` plus their General ones, questions asked so far, and the maximum.
- **Job:** acting as the doctor taking a history, decide the single most useful next question, or decide it is done.
- **Output record:** `{ done: boolean, question: String, fromDoctorList: boolean, reasoning: String }`
- **Rules:**
  - Ask **one** question at a time, in short, simple English a non-medical person understands.
  - Never ask something already answered in the summary or a previous answer.
  - Ask the doctor's own questions first, then anything else a doctor would need for this complaint (onset, change, severity, related symptoms, medicines taken).
  - If a medicine photo is not on the prescription, or shows a different strength, ask about it.
  - If a prescription item had low confidence, it may ask the patient to confirm it ("Are you taking Metformin 500 mg twice a day?").
  - Return `done = true` when nothing important is missing.
  - The backend enforces the hard limit: when `questionsAsked >= maxQuestions`, stop without calling the agent.
  - When the loop ends, the visit moves to `REVIEW` and waits for the patient's Submit.
- This is the "observe → decide → act → observe" loop. Document it clearly in `/docs`.

### 7.3 Formatter Agent

- **Input:** the complete summary from the Summary Agent's second pass (it contains the full Q&A), the raw report extractions, the patient profile, and the doctor's `summaryTemplate`.
- **Job:** produce the final summary in exactly the doctor's format.
- **Output record:** `{ formattedSummary: String (markdown), reasoning: String }`
- **Rules:**
  - Follow the doctor's template's sections and order.
  - Take lab values from the raw extractions, not from the summary.
  - Keep contradictions, corrections and medicine-photo matches visible, as the complete summary shows them.
  - Keep it short enough to read in under a minute.
  - Keep source tags so the doctor can check the originals.

**Doctor templates.** Doctors choose one of the predefined templates in
`backend/src/main/resources/templates/catalog/` (one file each; adding a file adds a template). Writing a template
of your own is shown on the website as "coming soon" and is not possible yet.

| Template | Sections |
|---|---|
| **Clinical sections** (`sectioned`, default for new doctors) | 1. History and current symptoms · 2. Report summary · 3. Medication · 4. Allergies · 5. Points to clarify |
| **Detailed OPD summary** (`detailed`) | Chief complaint · History of present illness · Current medications · Allergies · Relevant past history · Key report findings · Points to clarify |
| **Quick review** (`quick`) | Chief complaint · Key findings · Current medication · Needs clarification |

### 7.4 Verification (plain code, no LLM)

After formatting, `SummaryVerifier` checks that every number in the final summary that looks like a lab value appears in the raw extractions. If something doesn't match, attach a visible warning to the visit (e.g. "Check value: Hb 12 not found in reports"). Do not block the doctor from seeing the summary.

### 7.5 Orchestration

`VisitOrchestrator` is a plain Spring service that moves a visit through its statuses and calls the right agent at each step. **Do not** use a workflow or agent framework. State lives in the database (the case log), so the follow-up loop works naturally across separate HTTP requests while the patient takes time to answer.

---

## 8. REST API

All endpoints are under `/api`. Return JSON DTOs (never JPA entities). Use proper status codes and a global exception handler.

**Auth**
- `POST /api/auth/register/patient`
- `POST /api/auth/register/doctor`
- `POST /api/auth/login` → JWT

**Patient** (role `PATIENT`)
- `GET  /api/doctors`: list doctors to choose from
- `POST /api/reports` (multipart): upload a report and start async extraction
- `GET  /api/reports`: my report history
- `GET  /api/reports/{id}`: details + extraction status
- `GET  /api/reports/{id}/file`: download the original file
- `POST /api/visits` (multipart: `doctorId`, `audio`, `reportIds[]`): create a visit. Transcribe, wait for any pending extractions, run the Summary Agent, then the first Follow-up Agent call. Return the visit plus the first question (or done).
- `GET  /api/visits`: my visits
- `GET  /api/visits/{id}`: status + current pending question, if any
- `POST /api/visits/{id}/answers` (JSON `{ answerText }` or multipart audio): append the answer and return the next question, or status `REVIEW` when the questions are done
- `GET  /api/visits/{id}/review`: the description, every question with its answer, and the attached documents
- `POST /api/visits/{id}/submit` (JSON `{ description?, answers?: [{number, answer}] }`): append the changes, then run Summary Agent pass 2, the Formatter Agent and the verifier, and set the status to `READY`

**Doctor** (role `DOCTOR`)
- `GET  /api/doctor/visits?status=READY`: today's queue
- `GET  /api/doctor/visits/{id}`: final summary, warnings, full case log, attached reports, patient profile
- `GET  /api/doctor/visits/{id}/agent-logs`: AI trace for this visit
- `GET  /api/doctor/reports/{id}/file`: view an original report
- `GET  /api/doctor/templates`: the predefined templates (with sections), marking the one I use
- `GET  /api/doctor/template` / `PUT /api/doctor/template` (`{templateId}`): view / choose my template
- `POST /api/doctor/template/preview` (`{templateId}`): re-format my latest visit with a template (not saved)
- `GET  /api/doctor/question-categories`: the categories
- `GET  /api/doctor/questions`, `POST /api/doctor/questions` (`{category, text}`), `PUT`/`DELETE /api/doctor/questions/{id}`: my own follow-up questions

Long-running AI work can be synchronous for the MVP where it is simple, but report extraction must be async. Make the app poll `GET /api/visits/{id}` while the status is `TRANSCRIBING`/`SUMMARISING`/`FORMATTING`.

---

## 9. Patient app (Kotlin, Android)

Screens:
1. **Login / Register** (phone + password)
2. **Home**: "Start new visit", "My reports", "My visits"
3. **My reports**: list with type, date, and status; upload from camera or gallery or PDF; tap to view the original.
   Every report is **kept on the phone** (app storage), so it opens without internet. Each report has
   "Add to my next visit"; marked reports are already ticked when the next visit starts (new uploads are marked
   automatically, and the mark is cleared once the visit is sent)
4. **New visit**, one page per step with "Step N of 5" at the top:
   1. choose a doctor
   2. record voice ("Describe your problem: what you feel, since when, any medicines you're taking"), with a big record button, playback, and re-record
   3. documents: select from history or upload new ones (photo of a report, a prescription, or a medicine strip/bottle). Optional: "I have no documents, continue"
5. **Follow-up questions** (step 4): one question at a time, large text. Answer by voice (sent as audio) or by typing. Show progress ("Question 2 of up to 6").
6. **Check and submit** (step 5): a preview of the description, the documents and every answer; "Change" on each one; then "Submit to Dr. X"
7. **Done**: "Your information has been sent to Dr. X."
8. **My visits**: past visits and their status; a visit waiting for answers or for the review can be continued

Layouts stay a readable width (max 640 dp, centred) on tablets and in landscape.

UI must be simple and large-text: elderly patients or their family members will use it. Show one static line on the start-visit screen: "If your symptoms are severe or sudden, go to the emergency department instead of waiting for OPD." (Static text only; no detection logic.)

---

## 10. Doctor website (React)

Pages:
1. **Login**
2. **Queue**: today's visits with patient name, age, chief complaint (one line), status, and time submitted
3. **Visit detail**, as a two-column layout:
   - **Left:** the formatted final summary (rendered markdown) and verifier warnings at the top
   - **Right:** tabs for **Reports** (thumbnails, click to open the original full-size; searchable by type/date), **Q&A** (full follow-up conversation in order), **Patient's words** (original transcript), and **AI trace** (agent logs: which agent, what it decided, and why)
   - A small label: "AI-generated summary. Verify against the original reports."
4. **Templates**: a gallery of the predefined templates (sections listed), "Use this template", a preview using the latest visit, and a disabled "Create your own template (coming soon)" card
5. **Follow-up questions**: the doctor's own questions grouped by category, with category filters, add / edit / delete

The website is responsive: on phones the queue becomes a list of cards, the navigation scrolls, and the two-column layouts stack.

---

## 11. Evaluation (important for the AI project grade)

Build this in `/eval` plus a Spring profile `eval` with a runner:
- Create 12–15 **synthetic** test cases. Each has a patient transcript (text, so speech-to-text is skipped), 1–3 synthetic report images (generate simple lab-report and prescription images), and a set of scripted answers for follow-up questions. Also write an "expected facts" checklist.
- Cover a range of complaints: fever, cough, stomach pain, headache, diabetes follow-up, and an unclear complaint.
- The runner processes every case end-to-end and writes `eval/results.csv` with:
  - lab-value extraction accuracy (extracted vs expected),
  - number of follow-up questions asked,
  - repeated or irrelevant questions (flag for manual review),
  - expected facts present in the final summary (%),
  - verifier warnings count,
  - total latency.
- Write a short `eval/README.md` that explains the method and summarises the results.

---

## 12. Build order

Work phase by phase. At the end of each phase, make sure it builds and its tests pass, then summarise what was done before moving on.

1. **Backend skeleton**: project setup, MySQL connection, Flyway, entities, JWT auth, global error handling.
2. **Reports**: upload, storage, report history, async vision extraction, `AgentLog`.
3. **Visit flow**: transcription, Summary Agent, Follow-up Agent loop, Formatter Agent, verifier, orchestrator, doctor follow-up questions, patient review + submit. Write integration tests with a mocked `ChatClient`.
4. **Doctor website**: all pages from section 10.
5. **Patient app**: all screens from section 9.
6. **Evaluation**: section 11.
7. **Docs**: in `/docs`, include an architecture diagram (Mermaid), an explanation of each agent (role, input, output, prompt), the agent-loop diagram, and setup instructions in the root `README.md`.

---

## 13. Coding rules

- Never commit secrets. Use environment variables and provide `.env.example`.
- Validate inputs (file type and size limits for uploads; reject anything but images, PDFs, and audio).
- Patients can only access their own reports and visits; doctors only visits assigned to them. Enforce this in the service layer.
- Unit-test agent orchestration logic with a mocked LLM. Don't call the real API in normal tests.
- Keep prompts in resource files, not inline strings.
- Seed data (`dev` profile): 2 doctors, 2 patients, and a few synthetic reports, so the demo works immediately.
- When unsure about a product decision, ask instead of guessing.
