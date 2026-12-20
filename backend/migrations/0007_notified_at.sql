-- Up Migration
-- notified_at: when the user was last sent a new-match alert. An alert goes only when a match arrived since then.
ALTER TABLE feed_state ADD COLUMN notified_at timestamptz;

-- Down Migration
ALTER TABLE feed_state DROP COLUMN notified_at;
