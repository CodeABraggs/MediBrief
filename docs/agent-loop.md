# The follow-up agent loop

The patient chooses a doctor, adds audio or a description, attaches reports and prescription or medicine images, then chooses which health history versions to share. The Summary Agent reads the ordered transcript, extracted documents and selected history snapshot. Its initial summary can include up to three intake clarification questions, which appear before the follow-up loop.

The Follow-up Agent works in an **observe → decide → act → observe** loop, playing the doctor taking a
history. Unlike a chatbot, the loop is not one long conversation held in memory: each turn is a fresh LLM
call that **re-reads the whole case from the append-only case log**. That is why a patient can take minutes
to answer, close the app, or come back later. Nothing is lost.

```mermaid
flowchart TD
    START([Summary Agent pass 1:<br/>initial summary written]) --> CHECK{questionsAsked<br/>≥ maxQuestions?}
    CHECK -- yes --> REVIEW
    CHECK -- no --> OBSERVE["OBSERVE<br/>initial summary + patient's words<br/>+ documents + all Q&A<br/>+ doctor's own questions"]
    OBSERVE --> DECIDE["DECIDE (Follow-up Agent, as the doctor)<br/>is anything important missing?"]
    DECIDE -- "done = true" --> REVIEW
    DECIDE -- "done = false" --> ACT["ACT<br/>append QUESTION to case log<br/>questionsAsked + 1"]
    ACT --> WAIT[/"Patient answers in the app<br/>(text or voice → transcript)"/]
    WAIT --> APPEND["append ANSWER to case log"]
    APPEND --> CHECK
    REVIEW[/"REVIEW: patient checks everything,<br/>may correct it, presses Submit"/] --> PASS2["Summary Agent pass 2<br/>current description, answers and corrections<br/>→ complete summary"]
    PASS2 --> FORMAT[Formatter Agent<br/>+ SummaryVerifier]
    FORMAT --> READY([Status READY:<br/>doctor can read it])

    style CHECK fill:#fdf5e1,stroke:#a16207
    style DECIDE fill:#e6f4f2,stroke:#0f766e
```

## One turn, in code

`VisitOrchestrator.askNextQuestionOrReview(visit)`:

1. **Hard limit (code, not AI).** If `questionsAsked >= maxQuestions`, the visit moves to REVIEW. The agent
   is not even called, so a model that "wants" to keep asking cannot.
2. **Observe.** Build the input from the case log: the initial summary, the transcript, every document's
   extracted text, every `QUESTION`/`ANSWER` pair in order, and the doctor's own questions for the visit's
   category plus their "General" ones (`DoctorQuestionService.forVisit`).
3. **Decide.** `FollowUpAgent.run(...)` returns `{done, question, fromDoctorList, reasoning}` (a typed record).
4. **Act.** If `done`, the visit moves to REVIEW. Otherwise append the `QUESTION` entry, increase
   `questionsAsked`, and return. The HTTP request ends here.
5. **Next observation.** `POST /api/visits/{id}/answers` appends the `ANSWER` and calls step 1 again.

## After the loop: review and submit

- `GET /api/visits/{id}/review` gives the patient their description, every question with its answer, and
  the attached documents.
- `POST /api/visits/{id}/submit` sends only what the patient changed. Each change is **appended** as a
  `DESCRIPTION_EDIT` or `ANSWER_EDIT` ("Q2: …") entry, then `SUBMITTED`. Nothing earlier is edited.
- The review corrections and submission timestamp commit together. That timestamp makes the visit visible to
  the assigned doctor. The patient can discard an unsubmitted visit from the dashboard.
- Then the Summary Agent's second pass writes the complete summary (`UPDATED_SUMMARY`), and the Formatter
  Agent fills the shared consultation layout (`FINAL_SUMMARY`).

## Why the case log is append-only

If an agent rewrote "the current summary" after every answer, each rewrite could silently drop or change a
fact (for example, a lab value or a "no allergies"). Instead:

- the initial summary is written **once**, and the follow-up loop always reads that same summary;
- questions, answers and the patient's corrections are only **added**;
- the Q&A is folded into the summary **once**, at the end (Summary Agent pass 2), with source tags;
- structure is created **once**, by the Formatter Agent, with lab values from the raw report extractions,
  not from any summary.

## Statuses

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> TRANSCRIBING
    TRANSCRIBING --> SUMMARISING
    SUMMARISING --> FOLLOW_UP
    FOLLOW_UP --> FOLLOW_UP: answer → next question
    FOLLOW_UP --> REVIEW: done or limit reached
    REVIEW --> FORMATTING: patient submits
    FORMATTING --> READY
    TRANSCRIBING --> FAILED
    SUMMARISING --> FAILED
    FOLLOW_UP --> FAILED
    FORMATTING --> FAILED
    FAILED --> FOLLOW_UP: "Try again"<br/>(not yet submitted)
    FAILED --> FORMATTING: "Try again"<br/>(already submitted)
    READY --> [*]
```

A visit fails only when the AI service keeps failing after automatic retries (`RateLimitRetry`: 3 retries on
HTTP 429/5xx, using the provider's retry-after header or 2/4/8 s), or returns something that is still not valid
JSON after one correction attempt (`AgentCall`). Because everything done so far is in the case
log, **"Try again"** continues from where it stopped: answers already given are kept, and after a submit only
the last step is repeated.
