import { PreferencesDtoSchema, type PreferencesDto } from "@jobflow/contract";
import type { FastifyInstance, FastifyRequest } from "fastify";
import type { PreferencesRepository } from "../../core/ports.js";
import { ApiError, parseRequest } from "../errors.js";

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

/** A database failure is retryable: 503, and the app keeps its session. */
async function stored<Result>(request: FastifyRequest, work: () => Promise<Result>): Promise<Result> {
  try {
    return await work();
  } catch (error) {
    request.log.error({ err: error }, "preferences storage failed");
    throw new ApiError(503, "UNAVAILABLE", "The service is temporarily unavailable.");
  }
}

export function registerPreferencesRoutes(scope: FastifyInstance, preferences: PreferencesRepository): void {
  scope.get("/me/preferences", async (request) =>
    PreferencesDtoSchema.parse((await stored(request, () => preferences.find(request.auth.userId))) ?? EMPTY_PREFERENCES)
  );

  scope.put("/me/preferences", async (request) => {
    const body = parseRequest(PreferencesDtoSchema, request.body);
    await stored(request, () => preferences.replace(request.auth.userId, body));
    return body;
  });
}
