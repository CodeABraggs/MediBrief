# stomach-02: Right lower abdominal pain with vomiting, raised WBC

Status: **OK** · visit #17 · category: stomach-pain (expected stomach-pain) · 154.7 s

## Patient's words

> Since two days I have pain in the right lower side of my stomach. I vomited twice today and I feel feverish.

## Report extraction

| Test | Expected | Extracted | OK |
|---|---|---|---|
| Haemoglobin | 15.0 | Haemoglobin: 15.0 | ✓ |
| Total WBC Count | 13500 | Total WBC Count: 13500 | ✓ |
| Neutrophils | 82 | Neutrophils: 82 | ✓ |


## Follow-up questions

1. **Q:** Is the stomach pain constant, or does it come and go?
   **A:** The pain is constant and getting worse.
2. **Q:** Have you had any loose motions or constipation?
   **A:** No loose motions. I have not passed stool today.
3. **Q:** Have you noticed any blood or black colour in your stools?
   **A:** No loose motions. I have not passed stool today.
4. **Q:** Which medicines have you already taken for this pain?
   **A:** I took one antacid tablet.
5. **Q:** Have you eaten any outside food recently?
   **A:** I don't feel like eating.
6. **Q:** Do you have any known allergies to any medicines?
   **A:** I took one antacid tablet.

## Final summary

### 1. Chief complaint
- Right lower abdominal pain, fever, vomiting for 2 days

### 2. History of present illness
- **Onset**: 2 days ago [Patient]
- **Pattern**: Constant pain, getting worse [Patient]
- **Associated symptoms**: Vomited twice today [Patient]; feels feverish [Patient]; no loose motions; no stool passed today [Patient]; no appetite [Patient]

### 3. Current medications
- One antacid tablet taken [Patient]

### 4. Allergies
- Not reported (Patient repeated medication history when asked about allergies) [Patient]

### 5. Relevant past history
- Age 40, Male [Profile]
- No known conditions reported [Profile]

### 6. Key report findings
- Total WBC Count: 13500 cells/cu mm (ref: 4000 - 11000) [HIGH] [Report: LAB_REPORT, 2026-11-10]
- Neutrophils: 82 % (ref: 40 - 75) [HIGH] [Report: LAB_REPORT, 2026-11-10]
- Haemoglobin: 15.0 g/dL (ref: 13.0 - 17.0) [Report: LAB_REPORT, 2026-11-10]

### 7. Points the patient was unsure about / needs clarification
- Allergies: Patient did not answer the allergy question, repeating the medication history instead [Patient]

## Expected facts: 5/5

- ✓ Right lower abdominal pain
- ✓ 2 days
- ✓ Vomiting
- ✓ WBC 13500
- ✓ Neutrophils 82%

## Verifier warnings: 0


## AI trace

| Agent | OK | Time (s) | Why |
|---|---|---|---|
| SummaryAgent | ✓ | 0.8 | The patient's primary complaint is pain in the right lower side of the stomach, which directly matches the 'stomach-pain' question bank. |
| FollowUpAgent | ✓ | 4.1 | The patient's summary already covers location (right lower side), duration (2 days), vomiting, and feverish feeling. The nature of the pain (constant vs intermittent) is the next unasked 'Must ask' item. |
| FollowUpAgent | ✓ | 8.0 | The timing, location, pain nature (constant), vomiting, and fever are already documented. Bowel habits (loose motions/constipation) remain an unaddressed 'Must ask' item from the question bank that helps understand the nature of the abdominal symptom. |
| FollowUpAgent | ✓ | 6.3 | The patient's abdominal pain location and lab results suggest acute appendicitis or related lower GI issues. Checking for blood or black stool is a key 'Must ask' item to rule out gastrointestinal bleeding. |
| FollowUpAgent | ✓ | 54.0 | The patient has not reported any medications taken for the current symptoms, which is critical for treatment decisions and to avoid potential interactions or masked symptoms. |
| FollowUpAgent | ✓ | 60.5 | The patient has right lower abdominal pain, vomiting, and signs of infection (high WBC). Asking about recent outside food helps identify a potential source of infection or food poisoning, which is a relevant 'Ask if relevant' item given the acute nature of the symptoms. |
| FollowUpAgent | ✓ | 7.5 | Most essential symptoms and timeline details are covered. With only one question remaining, asking about medicine allergies is critical before the doctor prescribes any painkillers or antibiotics for acute abdominal pain. |
| FormatterAgent | ✓ | 2.6 | Patient answered the allergy question (Q6) by repeating the medication history (Q4). This is treated as 'Not reported' for allergies and flagged for clarification. No other contradictions found. |
| ReportExtractor | ✓ | 9.9 | Read as LAB_REPORT with overall confidence HIGH |
