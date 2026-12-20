import { PreferencesDtoSchema, type PreferencesDto } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import type { UserId } from "../../core/identity.js";
import type { PreferencesRepository } from "../../core/ports.js";
import { parseRequest, stored } from "../errors.js";

/** What GET answers before the first PUT, as the contract says: never 404. */
export const EMPTY_PREFERENCES: PreferencesDto = {
  roles: [],
  keywordsInclude: [],
  keywordsExclude: [],
  locations: [],
  remotePolicies: [],
  countries: [],
  minimumSalary: null,
  seniority: [],
  aim: null
};

export interface PreferencesRouteDeps {
  readonly preferences: PreferencesRepository;
  readonly matchSoon: (userId: UserId, version: string) => Promise<unknown>;
}

export function registerPreferencesRoutes(scope: FastifyInstance, { preferences, matchSoon }: PreferencesRouteDeps): void {
  scope.get("/me/preferences", async (request) =>
    PreferencesDtoSchema.parse((await stored(request, "preferences", () => preferences.find(request.auth.userId))) ?? EMPTY_PREFERENCES)
  );

  scope.put("/me/preferences", async (request) => {
    const body = parseRequest(PreferencesDtoSchema, request.body);
    const version = await stored(request, "preferences", () => preferences.replace(request.auth.userId, body));
    // Matched in seconds instead of on the next minute's sweep; the sweep still covers a queue that is down.
    await matchSoon(request.auth.userId, version).catch((error: unknown) => request.log.warn({ err: error }, "match enqueue failed"));
    return body;
  });
}
