-- Follow-up questions are no longer fixed files: each doctor keeps their own list,
-- one category per question ("general" questions apply to every visit).
CREATE TABLE doctor_questions (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    doctor_id     BIGINT       NOT NULL,
    category      VARCHAR(50)  NOT NULL,
    question_text VARCHAR(500) NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    CONSTRAINT fk_doctor_question_doctor FOREIGN KEY (doctor_id) REFERENCES users (id)
);
CREATE INDEX idx_doctor_questions_doctor ON doctor_questions (doctor_id, category);

-- Existing doctors get the same five starter questions as new ones.
INSERT INTO doctor_questions (doctor_id, category, question_text, created_at)
SELECT user_id, 'general', 'Since when have you had this problem, and is it getting better, worse or staying the same?', CURRENT_TIMESTAMP(6) FROM doctor_profiles;
INSERT INTO doctor_questions (doctor_id, category, question_text, created_at)
SELECT user_id, 'general', 'Which medicines are you taking now, including any you bought without a prescription?', CURRENT_TIMESTAMP(6) FROM doctor_profiles;
INSERT INTO doctor_questions (doctor_id, category, question_text, created_at)
SELECT user_id, 'general', 'Are you allergic to any medicine or food?', CURRENT_TIMESTAMP(6) FROM doctor_profiles;
INSERT INTO doctor_questions (doctor_id, category, question_text, created_at)
SELECT user_id, 'fever', 'Did you check your temperature at home? What was the highest reading?', CURRENT_TIMESTAMP(6) FROM doctor_profiles;
INSERT INTO doctor_questions (doctor_id, category, question_text, created_at)
SELECT user_id, 'diabetes-follow-up', 'What were your last sugar readings at home, and were they before or after food?', CURRENT_TIMESTAMP(6) FROM doctor_profiles;
