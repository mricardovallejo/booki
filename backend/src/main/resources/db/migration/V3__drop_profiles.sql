-- V3: retire the profile model (ADR-035). Since V2 every session carries its
-- agent snapshot and every edited tutor profile lives on as an agent, so the
-- old tables and links have nothing left to do. Irreversible: the profiles are
-- gone after this runs.

-- Any session row that somehow missed V2's backfill runs on BooKI.
UPDATE sessions
SET agent_name         = COALESCE(agent_name, 'BooKI'),
    agent_system       = COALESCE(agent_system, agent_id IS NULL),
    agent_fixed_skills = COALESCE(agent_fixed_skills, 'explain'),
    agent_snapshot_at  = COALESCE(agent_snapshot_at, created_at)
WHERE agent_name IS NULL OR agent_system IS NULL
   OR agent_fixed_skills IS NULL OR agent_snapshot_at IS NULL;

ALTER TABLE sessions ALTER COLUMN agent_name SET NOT NULL;
ALTER TABLE sessions ALTER COLUMN agent_system SET NOT NULL;
ALTER TABLE sessions ALTER COLUMN agent_fixed_skills SET NOT NULL;
ALTER TABLE sessions ALTER COLUMN agent_snapshot_at SET NOT NULL;

-- Links to the old profiles, and difficulty (the agent's text sets how
-- demanding BooKI is now).
ALTER TABLE users DROP CONSTRAINT fk_users_default_reader_profile;
ALTER TABLE users DROP COLUMN default_reader_profile_id;
ALTER TABLE users DROP COLUMN enabled_capabilities;

ALTER TABLE sessions DROP COLUMN ai_profile_id;
ALTER TABLE sessions DROP COLUMN reader_profile_id;
ALTER TABLE sessions DROP COLUMN difficulty;

ALTER TABLE quiz_requests DROP COLUMN difficulty;

ALTER TABLE quiz_attempts DROP COLUMN ai_profile_id;
ALTER TABLE quiz_attempts DROP COLUMN difficulty;

ALTER TABLE agents DROP COLUMN legacy_ai_profile_id;

DROP TABLE app_profile_slots;
DROP TABLE ai_profiles;
DROP TABLE reader_profiles;
