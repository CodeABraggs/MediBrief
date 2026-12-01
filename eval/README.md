# MediBrief evaluation

This folder holds the synthetic test cases for MediBrief and the results of running them
through the real AI pipeline. **All patients, reports and answers are invented.** No real
patient data is used.

## What is measured

Each case is run end to end by the backend's `eval` profile. Only the *patient* is simulated;
every AI step is the real one:

1. **Report reading (vision model).** The case's lab reports and prescriptions are drawn as images
   (`SyntheticReportImages`). The real vision model then reads them, exactly as it would read a photo
   uploaded from the app.
2. **Summary Agent.** It gets the patient's description (typed text, so speech-to-text is skipped),
   the extracted reports and the profile. It writes the initial summary and picks the complaint category.
3. **Intake clarifications and follow-up.** Every question is answered from the case's *scripted answers*:
   the first answer whose keywords appear in the question. If no keyword matches, the patient says
   "I am not sure." and the question is flagged for manual review.
4. **Formatter Agent + verifier.** The final summary is written in the shared consultation layout and the
   number check runs on it.

| Metric (column in `results.csv`) | How it is computed |
|---|---|
| `lab_accuracy_pct` | For every expected lab row, find the extracted test with matching name words and check the value is **exactly** the same (`11,900` = `11900`; `Positive` = `positive`). |
| `medications_found` | Expected prescription medicine names found in the extraction. |
| `category_correct` | The Summary Agent chose the expected complaint category. |
| `questions_asked` | Follow-up questions in the visit (limit: 6). |
| `repeated_questions_flagged` | A question that shares ≥ 50 % of its meaningful words with an earlier one (Jaccard similarity). **Flag for manual review**: rewording the same question, or asking again after an unclear answer, are both counted. |
| `unmatched_questions_flagged` | Questions none of the scripted answers fit. These are either irrelevant, or relevant but not anticipated by the script. **Review them manually** in `output/<case>.md`. |
| `facts_present_pct` | Share of the case's *expected facts* that appear in the final summary. A fact counts if any of its listed phrasings appears (simple text match). |
| `verifier_warnings` | Number of lab-like values in the final summary that the verifier could not find in the reports. |
| `llm_calls`, `failed_llm_calls`, `total_latency_s` | From the agent log and the wall-clock time for the whole case (report reading + visit). |

## Cases

13 cases in `cases/`, covering every complaint category and an unclear complaint:

| Case | Complaint | Reports |
|---|---|---|
| fever-01 | Short fever with chills | CBC |
| fever-02 | Fever with rash, low platelets | CBC, dengue serology |
| fever-03 | Elderly diabetic, fever with urinary burning (family member answering) | Urine routine, prescription |
| cough-01 | Dry night-time cough for 3 weeks | CBC |
| cough-02 | Smoker, productive cough and fever | CBC |
| stomach-01 | Upper abdominal burning, on painkillers | Prescription, LFT |
| stomach-02 | Right lower abdominal pain with vomiting | CBC |
| headache-01 | One-sided recurring headaches | Prescription |
| headache-02 | Morning headaches, stopped BP tablet | Prescription, kidney function |
| diabetes-01 | Poor sugar control, uncertain prescription item `(?)` | Diabetes panel, prescription |
| diabetes-02 | Diabetes follow-up with early kidney changes | Diabetes/kidney panel, prescription |
| cold-01 | Running nose and sneezing | Prescription |
| unclear-01 | Vague weakness and pains (should use the general bank) | Thyroid profile |

To add a case, copy a JSON file in `cases/` and change it. The test `EvalScorerTest.allCaseFilesAreValid`
checks that every file is well-formed.

## How to run

The evaluation uses its own MySQL database (`medibrief_eval`), so the demo data is not touched.
From the `backend` folder:

```bash
# all cases
./mvnw spring-boot:run -Dspring-boot.run.profiles=eval

# only some cases
./mvnw spring-boot:run -Dspring-boot.run.profiles=eval -Dspring-boot.run.arguments=--app.eval.cases=fever-01,cough-01

# run finished cases again
./mvnw spring-boot:run -Dspring-boot.run.profiles=eval -Dspring-boot.run.arguments=--app.eval.rerun=true
```

It writes:

- `results.csv`: one row per case (the numbers above)
- `results-summary.md`: totals and averages, generated
- `output/<case>.md`: everything needed for manual review of one case (extraction table, every
  question and answer with flags, the final summary, which facts were missing, the AI trace)
- `results.json`: the same data, used to **resume**. Cases that already finished OK are skipped.
  This matters on a free AI tier with a daily limit: when the quota runs out the runner stops cleanly,
  and the next run continues where it stopped.

## Limitations of this method

- Scripted answers are matched by keywords, so a relevant question can be counted as "unmatched".
  Read the flagged questions before drawing conclusions.
- Expected facts are checked by simple text matching. A fact written in different words (e.g. "pyrexia"
  for "fever") is counted as missing. Each fact lists a few phrasings to reduce this.
- The report images are clean, computer-drawn images. Real phone photos of paper reports, especially
  handwritten prescriptions, will be harder to read, so extraction accuracy here is an **upper bound**.
- The drawn reports carry a "SYNTHETIC TEST DOCUMENT" notice, and the agents sometimes repeat it in the
  summary (e.g. as a point to clarify). This is a side effect of the test images, not of real use.
- LLM outputs vary between runs. For stronger conclusions, run the cases several times and compare.
- 13 cases is a small sample: enough to show the system works and where it fails, not a clinical validation.

## Results

See [`results-summary.md`](results-summary.md) for the latest generated numbers. The discussion below
was written after the run recorded there.

> **Note:** the results below come from the **previous AI layer** (all agents through the FreeLLM API
> router). The AI layer has since been rebuilt (Groq Whisper + gpt-oss-120b for summary/formatter,
> Gemini for vision and follow-up; see `docs/agents.md`), with new prompts. Re-run the evaluation with the
> new keys to get current numbers. The runner now waits 20 s between cases to stay under the free-tier limits.
>
> Since then the visit flow changed too: follow-up questions are no longer fixed "question bank" files. The
> Follow-up Agent acts as the doctor, asks the doctor's own questions first (the eval doctor has the five starter
> questions), then its own. The scripted patient submits the review page unchanged, and the Summary Agent adds
> the Q&A to the summary before the Formatter Agent runs. "Question bank" in the old results means the
> complaint category.

### Run of 11 November 2026 (all 13 cases, previous AI layer)

AI access: the **FreeLLM API** router (`model: auto`). It picks the strongest enabled model and fails over
between keys and providers. The models enabled for this run are Gemini 3.5–3.8 Flash on four Google
accounts, Qwen 3.8 27B on Groq and dots-3 on OpenRouter. Most calls were served by Gemini Flash models.

| Metric | Result |
|---|---|
| Cases completed | **13 / 13** |
| Lab values extracted exactly (value with the right test) | **32 / 32 (100 %)** |
| Prescription medicines detected | **12 / 12 (100 %)**, including the item written as `Glimepiride 2 mg (?)`, which was marked uncertain |
| Correct question bank chosen | **13 / 13** (including `general` for the unclear complaint) |
| Expected facts present in the final summary | **72 / 74 (97.3 %)** |
| Follow-up questions per case | 5.9 on average (limit 6) |
| Verifier warnings | 0. No number in any final summary was missing from the reports. |
| LLM calls | 122 in total (9.4 per case), 0 failed after FreeLLM's failover and our retries |
| Time per case | median **304 s** (52 s – 582 s; one case took 6 470 s while the PC/router stalled) |

**What went well**

- **Extraction.** Every lab value and every medicine was read correctly from the drawn images, including
  units, reference ranges and the uncertain `(?)` prescription item.
- **No invented numbers.** The verifier found nothing to warn about in 13 final summaries. Lab values in
  the summaries matched the reports exactly, with source tags and dates.
- **Question-bank choice** was right every time, including routing the vague "not feeling well" case to `general`.
- **Contradictions were handled.** For example, in `cold-01` an old prescription listed cetirizine but the
  patient said they had not taken anything yet. The final summary put "None" under current medications
  (from the patient) and listed the prescription under "needs clarification".

**What went wrong (from the manual review of the flagged questions)**

The 14 "unmatched" and 2 "repeat" flags were reviewed one by one in `output/<case>.md`:

| Kind | Count | Example | Verdict |
|---|---|---|---|
| Asked something the patient had **already said** | 3 | `headache-01`: "Is the pain on one side of your head?" after the patient said "on one side of my head", then asked again in other words | **Agent error.** The prompt says not to, but it still happens. |
| Re-asked after an "I don't know" answer | 2 | `diabetes-02`: thirst question re-worded after "I am not sure" | Allowed by the prompt (rule 5), but it used up a question. |
| Relevant question the answer script did not cover | 9 | "Is the fever continuous or does it come and go?", "Any weakness, numbness or trouble speaking?" | **Relevant.** The gap is in the test script, not the agent. |
| Repeat caused by the answer script | 2 | `cough-02`: a medicines question got the scripted *fever* answer (keyword clash), so the agent asked again | **Script error**, not an agent error. |

- **Missing facts (2/74):** "sour taste" (`stomach-01`) and "ankle swelling" (`diabetes-02`) only exist in
  answers to questions the agent never asked. With a 6-question limit it chose other "Must ask" items.
  The summaries were not wrong; they were incomplete for those two details.
- **Formatting slip in extraction:** in 7 of 32 values the model wrote the high/low flag inside the value
  (e.g. `8.9 H`). The number was correct, so this was counted as correct but reported separately. All 7 came
  from the 3 cases run **before** the extraction prompt was tightened; the 10 cases afterwards had none.
- **Speed:** a full visit takes about 5 minutes on average, because the router prefers slower,
  stronger models and sometimes fails over after a timeout. Calling Gemini directly was about 1 minute
  per case, but the free daily quota ran out after about 2 cases.

**Changes made because of this evaluation**

1. Extraction prompt: the value field must contain only the result, with flags in the `flag` field.
2. Structured output: if a model answers in prose instead of JSON, the call is retried once with a reminder.
   (One case failed this way before the fix; it passed when re-run.)
3. The scorer now matches a lab test to the *best* matching extracted name. Earlier, "Post Prandial Blood
   Sugar" was wrongly matched to "Fasting Blood Sugar". The finished cases were re-scored from the stored
   extractions, with no AI calls (`--app.eval.rescore-only=true`).

**Suggested next steps:** add an explicit "do not ask about anything in the patient's own words" check
with an example to the Follow-up Agent prompt (the most common real error); extend the answer scripts
to cover the 9 relevant but unscripted questions; run every case 3 times to measure variation.
