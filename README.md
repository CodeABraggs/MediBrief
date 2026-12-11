# MediBrief: OPD pre-visit intake assistant

MediBrief is an AI-assisted outpatient intake system that turns patient voice notes and medical reports into structured summaries for doctors.

- **Patients** attach multiple recordings, add reports and medicine images in separate steps, and choose which saved health history to share.
- **The intake workflow** reads attached reports, collects missing details before follow-up questions, and lets the patient review and correct the intake before submitting.
- **Doctors** switch between the AI summary and the patient's original responses and documents. They can save clinical insights and medicine instructions during the consultation. The dashboard includes a daily queue, searchable visit history, and individual patient timelines.

MediBrief is a college project for **synthetic data only**. Its scope is pre-visit information collection and organisation.

| Part | Folder | Technology |
|---|---|---|
| Backend + AI agents | [`backend/`](backend/) | Java 21, Spring Boot 3.5, Spring AI 1.1, DeepSeek, Groq, MySQL 8, Flyway, JWT |
| Patient app | [`patient-app/`](patient-app/) | Kotlin, Jetpack Compose, Retrofit (Android 8+) |
| Doctor website | [`doctor-web/`](doctor-web/) | React 19, Vite, TypeScript |
| Evaluation | [`eval/`](eval/) | 13 synthetic cases + runner (`eval` profile) |
| Documentation | [`docs/`](docs/) | [Architecture](docs/architecture.md) · [Agents](docs/agents.md) · [Agent loop](docs/agent-loop.md) |

## How it works

```mermaid
flowchart LR
    P["Patient app<br/>doctor → audio → reports → medicines → history"] -->|upload images and PDFs| X["Vision model<br/>reads documents"]
    P -->|upload recordings| T["Whisper<br/>transcribes recordings in order"]
    T --> S["Summary Agent<br/>initial summary"]
    P -->|typed description, reused intake, selected history| S
    X --> S
    S --> C["Intake clarification<br/>missing details if needed"]
    C --> F["Follow-up Agent<br/>one question at a time"]
    F <-->|answers| P
    F --> R["Patient review<br/>check, edit, submit"]
    R --> S2["Summary Agent<br/>adds the Q&A"]
    S2 --> M["Formatter Agent<br/>shared consultation layout"]
    M --> V["Verifier<br/>(plain code)"]
    V --> D["Doctor website"]
```

The **append-only case log** records the transcript, selected health history, questions, answers, review corrections, and summaries. Patients can open the same AI summary from **My visits** after submission. Doctor-entered insights and medicines are stored with the consultation. Changes to a patient's current profile apply to future selections. Earlier visits retain the versions shared at intake.

---

## Setup

### Prerequisites

| Tool | Version used | Needed for |
|---|---|---|
| JDK | 21 or newer (developed with 23) | backend |
| MySQL Server | 8.x, running locally | backend |
| Node.js | 20.19+ on Node 20, or 22.12+ (developed with 24) | doctor website |
| Android Studio | recent, with Android SDK 37 | patient app |
| AI keys | A Groq key, plus a DeepSeek key to use DeepSeek Flash | AI features |

Maven and Gradle do not need to be installed: the projects include wrappers (`mvnw`, `gradlew`).

### 1. Backend

```bash
cd backend
cp .env.example .env
# Fill in .env before starting the server.
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

On Windows PowerShell, run the following from the repository root.

```powershell
Set-Location backend
Copy-Item .env.example .env
# Fill in .env before starting the server.
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.profiles=dev'
```

Fill in `backend/.env` (git-ignored, never commit it):

| Variable | What to put |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Your MySQL login. The `medibrief` database is created automatically. |
| `JWT_SECRET` | Generate a unique random value of at least 32 characters, for example with `openssl rand -hex 32`. |
| `GROQ_API_KEY` | Required for `whisper-large-v3-turbo` and the configured Groq steps and fallbacks. |
| `DEEPSEEK_API_KEY` | Adding this key selects `deepseek-flash` for document reading, summaries, follow-up and formatting. Whisper stays on Groq. |
| `DEEPSEEK_MODEL`, `AI_DEEPSEEK_ENABLED` | The model defaults to `deepseek-flash`. Set `AI_DEEPSEEK_ENABLED=false` to route all steps through Groq, or `true` to require the DeepSeek key at startup. |
| `AI_VISION_FALLBACK_ENABLED` | Defaults to `true`. If the primary reader fails, Groq can try `qwen/qwen3.8-27b` in batches of up to three page images. |
| `AI_FOLLOWUP_FALLBACK_ENABLED` | Defaults to `true`. Groq's `qwen/qwen3.8-27b` can continue the current follow-up turn after a primary failure. |
| `AI_*_MODEL` | Override individual Groq models. The DeepSeek workflow uses `DEEPSEEK_MODEL` for its primary chat and vision steps. |

The backend refuses to start if a key is missing, and logs which provider and model each agent uses
(never the key). See [docs/agents.md](docs/agents.md) for the full AI setup.

The backend runs on <http://localhost:8080>. Flyway applies schema migrations on startup. The commands above explicitly enable the `dev` profile, which seeds the accounts below when the database is empty. Use this profile for local synthetic demos. Existing accounts keep the password stored for them in MySQL.

| Role | Login | Password |
|---|---|---|
| Doctor | `dr.mehta@medibrief.test` | `qwerty123` |
| Doctor | `dr.iyer@medibrief.test` | `qwerty123` |
| Patient | `9000000001` (Ramesh: 2 documents) | `qwerty123` |
| Patient | `9000000002` (Sunita: 1 report) | `qwerty123` |

The backend retries transient provider errors. If a supported visit step still fails, use **Try again** in the app.

**Check your keys** with one full synthetic visit (voice, report, all agents) and a printed AI trace:

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev,smoke
```

### 2. Doctor website

```bash
cd doctor-web
npm ci
npm run dev
```

Open <http://localhost:5173> and log in as a demo doctor. In development, `/api` is forwarded to the backend.

- **Overview** shows today's submitted visits by submission time, including summaries that are still being prepared.
- **Visit history** lists saved visits with search, sorting, and filters for a specific day, month, year, or date range.
- **Patients** groups assigned visits into a chronological timeline for each patient.
- **Consultations** have an **AI summary** tab and a **Patient responses** tab with original answers, documents, and the selected health history versions. The consultation panel saves the doctor's clinical insights and medicines.

### 3. Patient app (Android)

Open `patient-app/` in Android Studio and press **Run**, or build from the command line:

```bash
cd patient-app
./gradlew assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

- **Emulator:** works as is (the app uses `http://10.0.2.2:8080/`, the emulator's name for your computer).
- **Real phone:** connect it to the same Wi-Fi as your computer. On the login screen, tap **Server settings** and
  enter `http://<your computer's IP>:8080/`. Allow Java through the Windows firewall if asked.

To start a visit:

1. **Doctor**. Choose the doctor who will receive the visit.
2. **Audio**. Record or select audio files, listen to them, and remove any attachment before tapping **Next**. You can also type a description or reuse and preview recordings from past visits. Audio files can be up to 15 MB each and the server allows a 60 MB multipart request.
3. **Reports**. Select multiple saved or new report images and PDFs. Uncheck any document to omit it from the visit.
4. **Prescriptions and medicines**. Add saved files from **My reports**, choose prescription images or PDFs, or take medicine photos. **Browse other saved files** shows items outside the current category. Both document steps support previews and are optional.
5. **Health history**. Select the current profile or any saved versions. Use **Add a health history version** to save and select another named entry. You can share several versions or continue without sharing history.
6. **Follow-up and review**. Answer any intake clarifications or follow-up questions, preview the attached documents and recordings, then submit. Completed visits show the shared summary in **My visits**.

The patient dashboard's **Visit drafts** section provides **Continue** and **Discard**. Before the guided intake is uploaded, progress stays on the device. Once the intake has reached the server, the patient can return to their pending questions or review. Unsent edits stay on the same device. The assigned doctor gets the visit once the patient presses **Submit** on the review screen.

Log in with a demo patient, then **Start new visit**.

### Tests

```bash
(cd backend && ./mvnw test)               # Mocked AI and in-memory H2
(cd doctor-web && npm ci && npm run build) # Type-check and production build
(cd patient-app && ./gradlew assembleDebug)
```

### Evaluation

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=eval
```

Runs the 13 synthetic cases through the real AI pipeline in a separate `medibrief_eval` database and writes
`eval/results.csv`, `eval/results-summary.md` and a review page per case. See [eval/README.md](eval/README.md).

---

## REST API (summary)

All endpoints are under `/api` and use `Authorization: Bearer <token>` except auth.

| Who | Endpoints |
|---|---|
| Anyone | `POST /auth/register/patient`, `POST /auth/register/doctor`, `POST /auth/login` |
| Patient | `GET`/`PUT /patient/profile` · `GET`/`POST /patient/profile/history` (`{label, profile}` for POST) · `GET /doctors` · `POST /reports` (multipart `file` and optional `intakeCategory`) · `GET /reports` · `GET /reports/{id}` · `GET /reports/{id}/file` |
| Patient | `POST /visits` (multipart `doctorId`, repeated `audio` files or one `description` or one `previousVisitId`. Optional `reportIds`, `includeCurrentProfile`, `healthHistoryIds`, and retry key `clientDraftId`) · `GET /visits` · `GET /visits/previous-intakes` · `GET /visits/{id}` · `DELETE /visits/{id}` (discard an unsubmitted draft) · `GET /visits/{id}/summary` · `POST /visits/{id}/answers` (JSON `{answerText}` or multipart `audio`) · `GET /visits/{id}/review` · `POST /visits/{id}/submit` (JSON `{description?, answers?: [{number, answer}]}`) · `POST /visits/{id}/retry` |
| Doctor | `GET /doctor/visits?status=&date=` · `GET /doctor/visits/{id}` · `PUT /doctor/visits/{id}/consultation` (`{insights, medicines}`) · `GET /doctor/visits/{id}/agent-logs` · `GET /doctor/reports/{id}/file` · `GET /doctor/templates` · `GET`/`PUT /doctor/template` (`{templateId}`) · `POST /doctor/template/preview` · `GET /doctor/question-categories` · `GET`/`POST /doctor/questions` · `PUT`/`DELETE /doctor/questions/{id}` |

## Project rules (from the plan)

- Out of scope: emergency/red-flag detection logic, diagnosis or treatment suggestions, multiple languages.
  The app only shows a static line: *"If your symptoms are severe or sudden, go to the emergency department."*
- Prompts live in `backend/src/main/resources/prompts/`. Follow-up questions are not hard-coded: each doctor
  keeps their own list (five starter questions are added for every new doctor) on the **Follow-up questions** page.
- See [plan.md](plan.md) for the full project plan.
