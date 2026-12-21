import { htmlToText } from "@jobflow/safety";
import { z } from "zod";
import type { JobSource, SourcedJob } from "../../core/ports.js";
import { countriesIn } from "../../core/vocabulary.js";
import { fetchJson } from "./fetch-json.js";

const BoardSchema = z.object({ jobs: z.array(z.unknown()) });
const PostingSchema = z.object({
  id: z.union([z.number(), z.string()]),
  title: z.string(),
  absolute_url: z.string(),
  location: z.object({ name: z.string().nullish() }).nullish(),
  content: z.string().nullish()
});

/** Greenhouse names no work policy, so only a location that says it is read. */
export function remotePolicyFromText(text: string | null): SourcedJob["remotePolicy"] {
  if (text === null) return "unknown";
  if (/\bhybrid\b/i.test(text)) return "hybrid";
  if (/\bremote\b/i.test(text)) return "remote";
  return "unknown";
}

/** Greenhouse's public Job Board API: https://developers.greenhouse.io/job-board.html */
export function createGreenhouseSource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(slug, companyName, signal) {
      const url = `https://boards-api.greenhouse.io/v1/boards/${encodeURIComponent(slug)}/jobs?content=true`;
      const board = BoardSchema.parse(await fetchJson(url, signal, fetchImpl));
      const jobs = board.jobs.flatMap((raw): SourcedJob[] => {
        const posting = PostingSchema.safeParse(raw);
        if (!posting.success) return [];
        const { id, title, absolute_url, location, content } = posting.data;
        const place = location?.name?.trim() || null;
        return [
          {
            source: "greenhouse",
            externalId: String(id),
            title,
            company: companyName,
            location: place,
            remotePolicy: remotePolicyFromText(place),
            salary: null,
            url: absolute_url,
            // The board states no country; the location often names it.
            acceptedCountries: place ? countriesIn(place) : [],
            acceptedTimezones: [],
            // The content is HTML escaped once more: the first pass unescapes it, the second reads the HTML.
            descriptionText: content ? htmlToText(htmlToText(content)) : ""
          }
        ];
      });
      return { jobs, dropped: board.jobs.length - jobs.length };
    }
  };
}
