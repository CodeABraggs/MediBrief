-- Which predefined summary template the doctor chose (see resources/templates/catalog).
-- summary_template keeps the template text itself, which the Formatter Agent follows.
-- Existing doctors were using the original 7-part template, which is "detailed".
ALTER TABLE doctor_profiles ADD COLUMN template_id VARCHAR(50) NOT NULL DEFAULT 'detailed';
