-- Up Migration
-- notified_at: when the user was last sent a new-match alert. An alert goes only when a match arrived since then.
ALTER TABLE feed_state ADD COLUMN notified_at timestamptz;
-- Registering a token removes it from other users, and a dead token is deleted, both by token.
CREATE INDEX devices_fcm_token ON devices (fcm_token);

-- Down Migration
DROP INDEX devices_fcm_token;
ALTER TABLE feed_state DROP COLUMN notified_at;
