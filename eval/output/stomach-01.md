# stomach-01: Upper abdominal burning after food, on painkillers

Status: **OK** · visit #16 · category: stomach-pain (expected stomach-pain) · 91.9 s

## Patient's words

> I have burning pain in the upper part of my stomach for one week. It gets worse after eating. I take painkillers for my back pain.

## Report extraction

| Test | Expected | Extracted | OK |
|---|---|---|---|
| SGPT (ALT) | 28 | SGPT (ALT): 28 | ✓ |
| Total Bilirubin | 0.8 | Total Bilirubin: 0.8 | ✓ |

Medication ✓ Ibuprofen
Medication ✓ Pantoprazole

## Follow-up questions

1. **Q:** Have you had any nausea or vomiting?
   **A:** Some nausea but no vomiting.
2. **Q:** Have you noticed any blood or black color in your stools?
   **A:** Stools are normal, not black.
3. **Q:** Is the stomach pain constant, or does it come and go?  ⚠ *no scripted answer: review relevance*
   **A:** I don't know.
4. **Q:** Do you have any fever?
   **A:** No fever.
5. **Q:** Have you had loose motions or constipation?
   **A:** Stools are normal, not black.
6. **Q:** Which medicines have you already taken for this stomach pain?
   **A:** I still take ibuprofen almost every day for back pain.

## Final summary

## 1. Chief complaint
- Upper stomach burning pain for one week, worsening after eating [Patient]

## 2. History of present illness
- **Onset/Duration**: 1 week [Patient]
- **Pattern**: Patient unsure if constant or intermittent [Patient]
- **Associated symptoms**: Nausea (no vomiting) [Patient]; No fever [Patient]; No blood/black stools [Patient]; Normal bowel movements [Patient]

## 3. Current medications
- Ibuprofen 400 mg (1-0-1) for back pain, taken almost daily [Patient, Report: PRESCRIPTION, 2026-10-20]
- Pantoprazole 40 mg (1-0-0) [Report: PRESCRIPTION, 2026-10-20]

## 4. Allergies
- Not reported

## 5. Relevant past history
- No known conditions [Profile]

## 6. Key report findings
- No abnormal values reported [Report: LAB_REPORT, 2026-11-06]
- SGPT (ALT): 28 U/L (ref: 7 - 56) [Report: LAB_REPORT, 2026-11-06]
- Total Bilirubin: 0.8 mg/dL (ref: 0.2 - 1.2) [Report: LAB_REPORT, 2026-11-06]

## 7. Points the patient was unsure about / needs clarification
- Unsure if stomach pain is constant or comes and goes [Patient]

## Expected facts: 4/5

- ✓ Upper abdominal burning
- ✓ 1 week
- ✓ Worse after food
- ✓ Ibuprofen use
- ✗ Sour taste

## Verifier warnings: 0


## AI trace

| Agent | OK | Time (s) | Why |
|---|---|---|---|
| SummaryAgent | ✓ | 0.8 | The patient's primary complaint is burning pain in the upper stomach that worsens after eating, which directly corresponds to the 'stomach-pain' question bank. |
| FollowUpAgent | ✓ | 5.8 | The patient has upper stomach pain related to food and NSAID use. We already know the location, duration, and food relationship, but we need to check for associated gastrointestinal symptoms starting with nausea and vomiting. |
| FollowUpAgent | ✓ | 5.3 | The patient has burning upper stomach pain and is taking Ibuprofen (an NSAID). Checking for red flag symptoms like blood or black-colored stools is a priority to rule out gastrointestinal bleeding. |
| FollowUpAgent | ✓ | 4.0 | The duration, location, relationship to food, nausea/vomiting, and stool appearance are already documented. The nature of the pain (whether it is constant or intermittent) is the next important missing detail from the 'Must ask' checklist. |
| FollowUpAgent | ✓ | 3.8 | We have covered duration, location, relationship to food, nausea/vomiting, stool color, and pain pattern (patient was unsure). Fever is a key must-ask item from the question bank to rule out infection or systemic inflammation. |
| FollowUpAgent | ✓ | 61.0 | The patient has answered questions about nausea, stool color, pain pattern, and fever. According to the 'Must ask' list, we still need to know about bowel habits (loose motions or constipation) to rule out other causes of abdominal pain. This is a high-priority item before moving to 'Ask if relevant' items. |
| FollowUpAgent | ✓ | 0.4 | The patient's current medication list includes Ibuprofen, which can cause stomach issues, but it is not explicitly confirmed if they are taking it for the current pain or just for back pain. This is a 'Must ask' item from the question bank and is critical for the doctor to assess the cause of the burning pain. |
| FormatterAgent | ✓ | 1.2 | Patient's answer to Q5 (loose motions/constipation) was identical to Q2 (stool color), interpreted as 'normal stools'. No contradictions found. All lab values were within reference ranges. |
| ReportExtractor | ✓ | 7.4 | Read as PRESCRIPTION with overall confidence HIGH |
| ReportExtractor | ✓ | 1.1 | Read as LAB_REPORT with overall confidence HIGH |
