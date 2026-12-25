-- Up Migration
-- One CV per user, encrypted by the API before it gets here: the database never sees the text. wrapped_key is this
-- row's own data key, wrapped by the key service and useless without it. ciphertext ends with the GCM tag.
CREATE TABLE cvs (
  user_id uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
  wrapped_key bytea NOT NULL,
  nonce bytea NOT NULL,
  ciphertext bytea NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

GRANT SELECT, INSERT, UPDATE, DELETE ON cvs TO jobflow_app;

-- Down Migration
DROP TABLE cvs;
