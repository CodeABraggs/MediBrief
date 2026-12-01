-- Which provider served each AI call, and how many tokens it used
-- (from the API response's "usage" field; null when the API does not report it).
ALTER TABLE agent_logs ADD COLUMN provider VARCHAR(30);
ALTER TABLE agent_logs ADD COLUMN prompt_tokens INT;
ALTER TABLE agent_logs ADD COLUMN completion_tokens INT;
ALTER TABLE agent_logs ADD COLUMN total_tokens INT;
