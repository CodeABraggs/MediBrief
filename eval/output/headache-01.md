# headache-01: One-sided headaches with nausea and light sensitivity

Status: **OK** · visit #14 · category: headache (expected headache) · 435.3 s

## Patient's words

> I get headaches on one side of my head, about twice a month, for the last year. Bright light makes it worse and I feel like vomiting.

## Report extraction

| Test | Expected | Extracted | OK |
|---|---|---|---|

Medication ✓ Naproxen

## Follow-up questions

1. **Q:** Do you have any problem with your vision during the headache?
   **A:** Sometimes I see zigzag lines before it starts.
2. **Q:** Which medicines have you already taken for these headaches, and did they help?
   **A:** Naproxen helps a little.
3. **Q:** How long does each headache usually last?
   **A:** Each headache lasts most of the day, around 8 hours.
4. **Q:** Is the pain on one side of your head, or all over?  ⚠ *no scripted answer: review relevance*
   **A:** I don't know.
5. **Q:** Can you tell me where you usually feel the headache pain? For example, is it on one side, in the front, at the back, or all over your head?  ⚠ *no scripted answer: review relevance*
   **A:** I don't know.
6. **Q:** Does loud noise make your headache worse?  ⚠ *no scripted answer: review relevance*
   **A:** I don't know.

## Final summary

### 1. Chief complaint
- Recurrent headaches for 1 year [Patient]

### 2. History of present illness
- **Onset:** 1 year ago [Patient]
- **Duration:** Around 8 hours per episode (lasts most of the day) [Patient]
- **Pattern:** Occurs about twice a month [Patient]; initially reported as unilateral headache, but later unsure of exact pain location [Patient]
- **Associated symptoms:** Visual symptoms (sees zigzag lines before onset) [Patient], feeling of vomiting [Patient], worsened by bright light [Patient]

### 3. Current medications
- Naproxen 250 mg, when needed (SOS when headache) [Report: PRESCRIPTION, 2026-06-12] (patient reported it helps a little [Patient])

### 4. Allergies
- Not reported

### 5. Relevant past history
- Age 30, Female, no known medical conditions reported [Profile]

### 6. Key report findings
- Prescription (2026-06-12): Naproxen 250 mg PRN [Report: PRESCRIPTION, 2026-06-12]

### 7. Points the patient was unsure about / needs clarification
- Pain location: Initially stated unilateral headaches [Patient]; later replied "I don't know" when asked if pain is on one side, front, back, or all over [Patient]
- Noise sensitivity: Unsure if loud noise worsens headache ("I don't know") [Patient]

## Expected facts: 6/6

- ✓ One-sided
- ✓ Twice a month
- ✓ Light sensitivity
- ✓ Nausea
- ✓ Naproxen
- ✓ Visual aura

## Verifier warnings: 0


## AI trace

| Agent | OK | Time (s) | Why |
|---|---|---|---|
| SummaryAgent | ✓ | 60.6 | The patient's primary complaint is recurrent unilateral headaches with associated symptoms, which directly matches the 'headache' question bank. |
| FollowUpAgent | ✓ | 60.5 | The summary confirms the duration, frequency, location, nausea, and light sensitivity. The most critical missing 'Must ask' item is vision changes, which helps distinguish between migraine types and rule out other causes. |
| FollowUpAgent | ✓ | 60.5 | The summary mentions a prescription for Naproxen, but it is unclear if the patient actually takes it or if it is effective. The question bank lists 'Which medicines have you already taken, and did they help?' as a 'Must ask' item. This is crucial to determine if the current treatment is working or if a change is needed. |
| FollowUpAgent | ✓ | 2.6 | The patient has confirmed the frequency (twice a month) and duration of the condition (last year), but the specific duration of individual episodes is missing. This is a 'Must ask' item in the question bank and is critical for distinguishing between migraine and other headache types. |
| FollowUpAgent | ✓ | 60.5 | The summary mentions 'unilateral headaches', but it is important to confirm the specific location (e.g., left, right, or alternating) to help the doctor distinguish between migraine types or other causes. This is a 'Must ask' item from the question bank that has not been explicitly confirmed by the patient yet. |
| FollowUpAgent | ✓ | 91.8 | The location of the pain was asked but the patient did not know, which is important for diagnosis. This must-ask item needs clarification. |
| FollowUpAgent | ✓ | 60.5 | The patient confirmed sensitivity to bright light, but the question bank lists 'Does light or noise make it worse?' as a 'Must ask' item. Since light is already covered, noise sensitivity is the remaining part of this specific checklist item that is missing. This is the most important remaining item from the mandatory list before the visit. |
| FormatterAgent | ✓ | 14.2 | Resolved contradiction regarding headache location: initial summary stated unilateral headaches, but follow-up Q4 and Q5 responses were 'I don't know'; included both statements to show the change and flagged it in section 7. Documented patient uncertainty regarding noise sensitivity. |
| ReportExtractor | ✓ | 22.7 | Read as PRESCRIPTION with overall confidence HIGH |
