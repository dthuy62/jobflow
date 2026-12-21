import type { Pool } from "pg";
import type { DeviceRepository } from "../core/ports.js";
import { inTransaction } from "./pg-transaction.js";

export function createPgDeviceRepository(pool: Pick<Pool, "query" | "connect">): DeviceRepository {
  return {
    async remove(userId, installationId) {
      await pool.query("DELETE FROM devices WHERE user_id = $1 AND installation_id = $2", [userId, installationId]);
    },

    async upsert(userId, installationId, fcmToken, max) {
      await inTransaction(pool, async (client) => {
        await client.query("DELETE FROM devices WHERE fcm_token = $1 AND user_id <> $2", [fcmToken, userId]);
        await client.query(
          `INSERT INTO devices (user_id, installation_id, fcm_token) VALUES ($1, $2, $3)
           ON CONFLICT (user_id, installation_id) DO UPDATE SET fcm_token = EXCLUDED.fcm_token, updated_at = now()`,
          [userId, installationId, fcmToken]
        );
        await client.query(
          `DELETE FROM devices WHERE user_id = $1 AND installation_id IN (
             SELECT installation_id FROM devices WHERE user_id = $1 ORDER BY updated_at DESC, installation_id OFFSET $2)`,
          [userId, max]
        );
      });
    },

    async tokens(userId) {
      const { rows } = await pool.query<{ fcm_token: string }>("SELECT fcm_token FROM devices WHERE user_id = $1 ORDER BY updated_at DESC", [userId]);
      return rows.map(({ fcm_token }) => fcm_token);
    },

    async removeToken(fcmToken) {
      await pool.query("DELETE FROM devices WHERE fcm_token = $1", [fcmToken]);
    }
  };
}
