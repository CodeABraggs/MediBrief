# MediBrief: OPD pre-visit intake assistant

MediBrief is an AI-assisted outpatient intake system that turns patient voice notes and medical reports into structured summaries for doctors.

- **Patients** describe their symptoms by voice or text, upload report photos or PDFs, and save reusable background information in the Android app.
- **The intake workflow** reads attached reports, collects missing details before follow-up questions, and lets the patient review and correct the intake before submitting.
- **Doctors** see a structured consultation summary alongside the original reports, patient transcript, questions and answers, and the AI trace. The dashboard includes a daily queue, searchable visit history, and individual patient timelines.

MediBrief is a college project for **synthetic data only**. Its scope is pre-visit information collection and organisation.

| Part | Folder | Technology |
|---|---|---|
| Backend + AI agents | [`backend/`](backend/) | Java 21, Spring Boot 3.5, Spring AI 1.1, Groq, Gemini, MySQL 8, Flyway, JWT |
| Patient app | [`patient-app/`](patient-app/) | Kotlin, Jetpack Compose, Retrofit (Android 8+) |
| Doctor website | [`doctor-web/`](doctor-web/) | React 19, Vite, TypeScript |
| Evaluation | [`eval/`](eval/) | 13 synthetic cases + runner (`eval` profile) |
| Documentation | [`docs/`](docs/) | [Architecture](docs/architecture.md) · [Agents](docs/agents.md) · [Agent loop](docs/agent-loop.md) |

## How it works

```mermaid
flowchart LR
    P["Patient app<br/>voice + reports"] -->|upload| X["Vision model<br/>reads reports"]
    P -->|create visit| S["Summary Agent<br/>initial summary"]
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

The **append-only case log** records the transcript, profile snapshot, questions, answers, review corrections, and summaries. The consultation page shows patient details, symptoms, main problem, medication, lab findings, follow-up Q&A, and health history. Patients can edit the health profile for future visits while earlier visits retain their own snapshots.

---

## Setup

### Prerequisites

| Tool | Version used | Needed for |
|---|---|---|
| JDK | 21 or newer (developed with 23) | backend |
| MySQL Server | 8.x, running locally | backend |
| Node.js | 20.19+ on Node 20, or 22.12+ (developed with 24) | doctor website |
| Android Studio | recent, with Android SDK 37 | patient app |
| AI keys | a **Groq** key (<https://console.groq.com/keys>) and a **Gemini** key (<https://aistudio.google.com/apikey>) | AI features |

Maven and Gradle do not need to be installed: the projects include wrappers (`mvnw`, `gradlew`).

### 1. Backend

```bash
cd backend
cp .env.example .env        # then edit .env (see below)
./mvnw spring-boot:run      # Windows: mvnw.cmd spring-boot:run
```

Fill in `backend/.env` (git-ignored, never commit it):

| Variable | What to put |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Your MySQL login. The `medibrief` database is created automatically. |
| `JWT_SECRET` | Any random string of 32+ characters. |
| `GROQ_API_KEY` | Groq key: speech-to-text (Whisper), Summary Agent, Formatter Agent. **Required.** |
| `GEMINI_API_KEY` | Gemini key: reading reports and prescriptions, Follow-up Agent. **Required.** |
| `AI_*_MODEL` (optional) | Override a model, e.g. `AI_SUMMARY_MODEL`, `AI_FOLLOWUP_MODEL`. Defaults and providers are in `application.yml` under `ai:`. |

The backend refuses to start if a key is missing, and logs which provider and model each agent uses
(never the key). See [docs/agents.md](docs/agents.md) for the full AI setup.

The backend runs on <http://localhost:8080>. On first start (profile `dev`) Flyway creates the tables and demo
data is added:

| Role | Login | Password |
|---|---|---|
| Doctor | `dr.mehta@medibrief.test` | `password123` |
| Doctor | `dr.iyer@medibrief.test` | `password123` |
| Patient | `9000000001` (Ramesh, diabetic: 2 reports) | `password123` |
| Patient | `9000000002` (Sunita: 1 report) | `password123` |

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

- **Overview** shows today’s visit queue and intake counts.
- **Visit history** lists saved visits with search, sorting, and filters for a specific day, month, year, or date range.
- **Patients** groups assigned visits into a chronological timeline for each patient.
- **Consultations** use one layout with patient details, symptoms, main problem, medication, lab findings, follow-up answers, and health history. The Android app’s **My health profile** stores background information for future visits. During intake, missing details are clarified before the follow-up stage.

### 3. Patient app (Android)

Open `patient-app/` in Android Studio and press **Run**, or build from the command line:

```bash
cd patient-app
./gradlew assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

- **Emulator:** works as is (the app uses `http://10.0.2.2:8080/`, the emulator's name for your computer).
- **Real phone:** connect it to the same Wi-Fi as your computer. On the login screen, tap **Server settings** and
  enter `http://<your computer's IP>:8080/`. Allow Java through the Windows firewall if asked.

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
| Patient | `GET`/ `PUT /patient/profile` · `GET /doctors` · `POST /reports` (multipart `file`) · `GET /reports` · `GET /reports/{id}` · `GET /reports/{id}/file` |
| Patient | `POST /visits` (multipart: `doctorId`, `audio` **or** `description`, `reportIds`) · `GET /visits` · `GET /visits/{id}` · `POST /visits/{id}/answers` (JSON `{answerText}` or multipart `audio`) · `GET /visits/{id}/review` · `POST /visits/{id}/submit` (JSON `{description?, answers?: [{number, answer}]}`) · `POST /visits/{id}/retry` |
| Doctor | `GET /doctor/visits?status=&date=` · `GET /doctor/visits/{id}` · `GET /doctor/visits/{id}/agent-logs` · `GET /doctor/reports/{id}/file` · `GET /doctor/templates` · `GET`/`PUT /doctor/template` (`{templateId}`) · `POST /doctor/template/preview` · `GET /doctor/question-categories` · `GET`/`POST /doctor/questions` · `PUT`/`DELETE /doctor/questions/{id}` |

## Project rules (from the plan)

- Out of scope: emergency/red-flag detection logic, diagnosis or treatment suggestions, multiple languages.
  The app only shows a static line: *"If your symptoms are severe or sudden, go to the emergency department."*
- Prompts live in `backend/src/main/resources/prompts/`. Follow-up questions are not hard-coded: each doctor
  keeps their own list (five starter questions are added for every new doctor) on the **Follow-up questions** page.
- See [plan.md](plan.md) for the full project plan.
