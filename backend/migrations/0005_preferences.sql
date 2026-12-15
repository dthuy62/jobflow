-- Up Migration
-- One row per user, from the first PUT. No row means the user has saved nothing yet.
-- `data` is the whole PreferencesDto: the API replaces it whole and validates it on the way in and out.
CREATE TABLE preferences (
  user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  data jsonb NOT NULL CHECK (jsonb_typeof(data) = 'object'),
  updated_at timestamptz NOT NULL DEFAULT now()
);

GRANT SELECT, INSERT, UPDATE, DELETE ON preferences TO jobflow_app;

-- Down Migration
DROP TABLE preferences;
