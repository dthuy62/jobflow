import { z } from "zod";
import type { JobSource, SourcedJob } from "../../core/ports.js";
import { countriesIn } from "../../core/vocabulary.js";
import { fetchJson } from "./fetch-json.js";
import { remotePolicyFromText } from "./greenhouse.js";

const BoardSchema = z.object({ jobs: z.array(z.unknown()) });
const PostingSchema = z.object({
  id: z.string(),
  title: z.string(),
  jobUrl: z.string(),
  location: z.string().nullish(),
  workplaceType: z.string().nullish(),
  isRemote: z.boolean().nullish(),
  isListed: z.boolean().nullish(),
  descriptionPlain: z.string().nullish()
});

const WORKPLACE: Readonly<Record<string, SourcedJob["remotePolicy"]>> = { remote: "remote", hybrid: "hybrid", onsite: "onsite" };

/** Ashby's public Job Postings API: https://developers.ashbyhq.com/docs/public-job-posting-api */
export function createAshbySource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(slug, companyName, signal) {
      // shortcut: compensation is not read, so Ashby jobs have no salary; parse `compensation` when salary filters need it.
      const url = `https://api.ashbyhq.com/posting-api/job-board/${encodeURIComponent(slug)}`;
      const board = BoardSchema.parse(await fetchJson(url, signal, fetchImpl));
      let dropped = 0;
      const jobs = board.jobs.flatMap((raw): SourcedJob[] => {
        const posting = PostingSchema.safeParse(raw);
        if (!posting.success) dropped++;
        // An unlisted posting is not on the board: it is not counted as unreadable, so the scan closes it.
        if (!posting.success || posting.data.isListed === false) return [];
        const job = posting.data;
        const place = job.location?.trim() || null;
        const workplace = WORKPLACE[job.workplaceType?.toLowerCase() ?? ""];
        return [
          {
            source: "ashby",
            externalId: job.id,
            title: job.title,
            company: companyName,
            location: place,
            remotePolicy: workplace ?? (job.isRemote ? "remote" : remotePolicyFromText(place)),
            salary: null,
            url: job.jobUrl,
            // The board states no country; the location often names it.
            acceptedCountries: place ? countriesIn(place) : [],
            acceptedTimezones: [],
            descriptionText: job.descriptionPlain ?? ""
          }
        ];
      });
      return { jobs, dropped };
    }
  };
}
