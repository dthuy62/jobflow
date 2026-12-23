-- Up Migration
-- last_used_at: when the session last refreshed its access token, kept to the day. Guests are removed by it.
-- Sessions from before this count from today, so nobody is removed for activity that was never recorded.
ALTER TABLE sessions ADD COLUMN last_used_at timestamptz NOT NULL DEFAULT now();
-- Removing a user looks for the guests merged into it; without this each removal reads the whole table.
CREATE INDEX users_merged_into ON users (merged_into) WHERE merged_into IS NOT NULL;

-- Down Migration
DROP INDEX users_merged_into;
ALTER TABLE sessions DROP COLUMN last_used_at;
