-- Initial schema for MediBrief (MySQL 8).
-- Enum-like columns are stored as VARCHAR so they are readable in the database.

CREATE TABLE users (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    email         VARCHAR(255) UNIQUE,          -- doctors log in with email
    phone         VARCHAR(20)  UNIQUE,          -- patients log in with phone
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL,        -- PATIENT / DOCTOR
    full_name     VARCHAR(150) NOT NULL,
    created_at    DATETIME(6)  NOT NULL
);

CREATE TABLE patient_profiles (
    user_id          BIGINT PRIMARY KEY,
    age              INT,
    gender           VARCHAR(20),
    known_conditions TEXT,
    CONSTRAINT fk_patient_profile_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE doctor_profiles (
    user_id          BIGINT PRIMARY KEY,
    specialization   VARCHAR(100),
    hospital_name    VARCHAR(200),
    summary_template TEXT NOT NULL,             -- the doctor's preferred summary format
    CONSTRAINT fk_doctor_profile_user FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE reports (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    patient_id            BIGINT        NOT NULL,
    original_filename     VARCHAR(255)  NOT NULL,
    content_type          VARCHAR(100)  NOT NULL,
    storage_path          VARCHAR(500)  NOT NULL,
    uploaded_at           DATETIME(6)   NOT NULL,
    report_type           VARCHAR(30),             -- LAB_REPORT, PRESCRIPTION, IMAGING, ...
    report_date           DATE,
    extracted_text        MEDIUMTEXT,              -- immutable once set
    extracted_json        MEDIUMTEXT,              -- structured extraction, kept for evaluation
    extraction_status     VARCHAR(20)   NOT NULL,  -- PENDING / DONE / FAILED
    extraction_confidence VARCHAR(10),             -- HIGH / MEDIUM / LOW
    extraction_error      VARCHAR(1000),
    CONSTRAINT fk_report_patient FOREIGN KEY (patient_id) REFERENCES users (id)
);
CREATE INDEX idx_reports_patient ON reports (patient_id);

CREATE TABLE visits (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    patient_id         BIGINT       NOT NULL,
    doctor_id          BIGINT       NOT NULL,
    created_at         DATETIME(6)  NOT NULL,
    updated_at         DATETIME(6)  NOT NULL,
    status             VARCHAR(20)  NOT NULL,
    complaint_category VARCHAR(100),
    chief_complaint    VARCHAR(300),            -- one line for the doctor's queue
    questions_asked    INT          NOT NULL DEFAULT 0,
    max_questions      INT          NOT NULL,
    warnings           TEXT,                    -- verifier warnings, one per line
    failure_reason     VARCHAR(1000),
    CONSTRAINT fk_visit_patient FOREIGN KEY (patient_id) REFERENCES users (id),
    CONSTRAINT fk_visit_doctor  FOREIGN KEY (doctor_id)  REFERENCES users (id)
);
CREATE INDEX idx_visits_patient ON visits (patient_id);
CREATE INDEX idx_visits_doctor_status ON visits (doctor_id, status);

-- Which reports from the patient's history are attached to a visit.
CREATE TABLE visit_reports (
    visit_id  BIGINT NOT NULL,
    report_id BIGINT NOT NULL,
    PRIMARY KEY (visit_id, report_id),
    CONSTRAINT fk_visit_reports_visit  FOREIGN KEY (visit_id)  REFERENCES visits (id),
    CONSTRAINT fk_visit_reports_report FOREIGN KEY (report_id) REFERENCES reports (id)
);

-- Append-only case log. Rows are inserted, never updated or deleted.
CREATE TABLE case_entries (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    visit_id    BIGINT      NOT NULL,
    sequence_no INT         NOT NULL,
    type        VARCHAR(30) NOT NULL,           -- TRANSCRIPT, QUESTION, ANSWER, ...
    content     MEDIUMTEXT  NOT NULL,
    created_at  DATETIME(6) NOT NULL,
    CONSTRAINT fk_case_entry_visit FOREIGN KEY (visit_id) REFERENCES visits (id),
    CONSTRAINT uq_case_entry_sequence UNIQUE (visit_id, sequence_no)
);

-- One row per LLM call, so the AI's work is visible in the demo and evaluation.
CREATE TABLE agent_logs (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    visit_id    BIGINT,                         -- null for report extraction
    report_id   BIGINT,                         -- set for report extraction
    agent_name  VARCHAR(50)  NOT NULL,
    input_text  MEDIUMTEXT,
    output_text MEDIUMTEXT,
    reasoning   TEXT,
    model       VARCHAR(100),
    latency_ms  BIGINT,
    success     BOOLEAN      NOT NULL,
    created_at  DATETIME(6)  NOT NULL,
    CONSTRAINT fk_agent_log_visit  FOREIGN KEY (visit_id)  REFERENCES visits (id),
    CONSTRAINT fk_agent_log_report FOREIGN KEY (report_id) REFERENCES reports (id)
);
CREATE INDEX idx_agent_logs_visit ON agent_logs (visit_id);
