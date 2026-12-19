import type { JobSource } from "../../core/ports.js";
import { createAshbySource } from "./ashby.js";
import { createGreenhouseSource } from "./greenhouse.js";
import { createLeverSource } from "./lever.js";
import { createSmartRecruitersSource } from "./smartrecruiters.js";
import { createVietnamWorksSource } from "./vietnamworks.js";
import { createWorkdaySource } from "./workday.js";

/**
 * Each company's `source` names one of these. Each source needs a terms check before it is added; `devOnly` adds the
 * ones the owner allowed outside production without it.
 */
export function createJobSources({ devOnly }: { readonly devOnly: boolean }): Readonly<Record<string, JobSource>> {
  return {
    greenhouse: createGreenhouseSource(),
    lever: createLeverSource(),
    ashby: createAshbySource(),
    smartrecruiters: createSmartRecruitersSource(),
    ...(devOnly ? { vietnamworks: createVietnamWorksSource(), workday: createWorkdaySource() } : {})
  };
}
