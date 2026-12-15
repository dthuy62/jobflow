import type { JobSource } from "../../core/ports.js";
import { createAshbySource } from "./ashby.js";
import { createGreenhouseSource } from "./greenhouse.js";
import { createLeverSource } from "./lever.js";

/** Each company's `source` names one of these. Each source needs a terms check before it is added. */
export function createJobSources(): Readonly<Record<string, JobSource>> {
  return { greenhouse: createGreenhouseSource(), lever: createLeverSource(), ashby: createAshbySource() };
}
