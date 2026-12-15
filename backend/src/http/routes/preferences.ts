import { PreferencesDtoSchema, type PreferencesDto } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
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

export function registerPreferencesRoutes(scope: FastifyInstance, preferences: PreferencesRepository): void {
  scope.get("/me/preferences", async (request) =>
    PreferencesDtoSchema.parse((await stored(request, "preferences", () => preferences.find(request.auth.userId))) ?? EMPTY_PREFERENCES)
  );

  scope.put("/me/preferences", async (request) => {
    const body = parseRequest(PreferencesDtoSchema, request.body);
    await stored(request, "preferences", () => preferences.replace(request.auth.userId, body));
    return body;
  });
}
