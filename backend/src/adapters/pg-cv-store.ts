import type { Pool } from "pg";
import { openCv, sealCv } from "../core/cv.js";
import type { UserId } from "../core/identity.js";
import type { CvStore, KeyManager, SealedCv } from "../core/ports.js";
import type { GuestMergeStep } from "./pg-user-repository.js";

interface CvRow {
  readonly wrapped_key: Buffer;
  readonly nonce: Buffer;
  readonly ciphertext: Buffer;
  readonly updated_at: Date;
}

const toSealed = ({ wrapped_key, nonce, ciphertext }: CvRow): SealedCv => ({ wrappedKey: wrapped_key, nonce, ciphertext });

export function createPgCvStore(pool: Pick<Pool, "query">): CvStore {
  return {
    async find(userId) {
      const { rows } = await pool.query<CvRow>("SELECT wrapped_key, nonce, ciphertext, updated_at FROM cvs WHERE user_id = $1", [userId]);
      const [row] = rows;
      return row && { ...toSealed(row), updatedAt: row.updated_at };
    },
    async replace(userId, { wrappedKey, nonce, ciphertext }) {
      const { rows } = await pool.query<{ updated_at: Date }>(
        `INSERT INTO cvs (user_id, wrapped_key, nonce, ciphertext) VALUES ($1, $2, $3, $4)
         ON CONFLICT (user_id) DO UPDATE SET wrapped_key = EXCLUDED.wrapped_key, nonce = EXCLUDED.nonce, ciphertext = EXCLUDED.ciphertext, updated_at = now()
         RETURNING updated_at`,
        [userId, wrappedKey, nonce, ciphertext]
      );
      return (rows[0] as { updated_at: Date }).updated_at;
    }
  };
}

/**
 * The guest's row always goes: a merged guest keeps its users row, so nothing else would remove it. Its CV moves only
 * when the member has none, sealed again for the member, because a CV opens only for the user it was sealed for. A
 * guest's CV that cannot be opened fails the whole merge, which then changes nothing.
 */
export const mergeGuestCv =
  (keys: KeyManager): GuestMergeStep =>
  async (client, guestId, memberId) => {
    const { rows } = await client.query<CvRow & { member_has_one: boolean }>(
      `DELETE FROM cvs WHERE user_id = $1
       RETURNING wrapped_key, nonce, ciphertext, updated_at, EXISTS (SELECT 1 FROM cvs WHERE user_id = $2) AS member_has_one`,
      [guestId, memberId]
    );
    const [guest] = rows;
    if (!guest || guest.member_has_one) return;
    const moved = await sealCv(keys, memberId as UserId, await openCv(keys, guestId as UserId, toSealed(guest)));
    // A save by the member that got in first keeps: theirs is the newer choice.
    await client.query(
      "INSERT INTO cvs (user_id, wrapped_key, nonce, ciphertext, updated_at) VALUES ($1, $2, $3, $4, $5) ON CONFLICT (user_id) DO NOTHING",
      [memberId, moved.wrappedKey, moved.nonce, moved.ciphertext, guest.updated_at]
    );
  };
