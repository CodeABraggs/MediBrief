# Evaluation results (generated)

Generated 2026-11-11 19:23 · chat model `auto` · vision model `auto`

Cases completed: **13 of 13**

| Metric | Result |
|---|---|
| Lab-value extraction accuracy | 32 / 32 (100.0%) |
| …of which the H/L flag was written inside the value | 7 |
| Prescription medicines detected | 12 / 12 (100.0%) |
| Correct question bank chosen | 13 / 13 |
| Expected facts in final summary | 72 / 74 (97.3%) |
| Follow-up questions per case (average) | 5.9 |
| Questions flagged as possible repeats | 2 |
| Questions with no scripted answer (review relevance) | 14 |
| Verifier warnings per case (average) | 0.0 |
| LLM calls per case (average) | 9.4 |
| Total time per case (average) | 746.3 s |

## Per case

| Case | Status | Category | Labs | Facts | Questions | Repeats | Unmatched | Warnings | Time (s) |
|---|---|---|---|---|---|---|---|---|---|
| [cold-01](output/cold-01.md) | OK | cold | 0/0 | 5/5 | 5 | 0 | 0 | 0 | 326 |
| [cough-01](output/cough-01.md) | OK | cough | 3/3 | 6/6 | 6 | 0 | 1 | 0 | 291 |
| [cough-02](output/cough-02.md) | OK | cough | 3/3 | 6/6 | 6 | 2 | 0 | 0 | 307 |
| [diabetes-01](output/diabetes-01.md) | OK | diabetes-follow-up | 3/3 | 7/7 | 6 | 0 | 1 | 0 | 304 |
| [diabetes-02](output/diabetes-02.md) | OK | diabetes-follow-up | 3/3 | 5/6 | 6 | 0 | 2 | 0 | 582 |
| [fever-01](output/fever-01.md) | OK | fever | 3/3 | 5/5 | 6 | 0 | 0 | 0 | 430 |
| [fever-02](output/fever-02.md) | OK | fever | 5/5 | 6/6 | 6 | 0 | 2 | 0 | 6470 |
| [fever-03](output/fever-03.md) | OK | fever | 3/3 | 7/7 | 6 | 0 | 1 | 0 | 120 |
| [headache-01](output/headache-01.md) | OK | headache | 0/0 | 6/6 | 6 | 0 | 3 | 0 | 435 |
| [headache-02](output/headache-02.md) | OK | headache | 2/2 | 5/5 | 6 | 0 | 2 | 0 | 138 |
| [stomach-01](output/stomach-01.md) | OK | stomach-pain | 2/2 | 4/5 | 6 | 0 | 1 | 0 | 92 |
| [stomach-02](output/stomach-02.md) | OK | stomach-pain | 3/3 | 5/5 | 6 | 0 | 0 | 0 | 155 |
| [unclear-01](output/unclear-01.md) | OK | general | 2/2 | 5/5 | 6 | 0 | 1 | 0 | 52 |
