import { htmlToText } from "@jobflow/safety";
import { z } from "zod";
import type { SalaryPeriod } from "../../core/matcher.js";
import type { JobSource, SourcedJob } from "../../core/ports.js";
import { fetchJson } from "./fetch-json.js";
import { remotePolicyFromText } from "./greenhouse.js";

const PostingSchema = z.object({
  id: z.string(),
  text: z.string(),
  hostedUrl: z.string(),
  categories: z.object({ location: z.string().nullish() }).nullish(),
  workplaceType: z.string().nullish(),
  country: z.string().nullish(),
  descriptionPlain: z.string().nullish(),
  description: z.string().nullish(),
  additionalPlain: z.string().nullish(),
  lists: z.array(z.object({ text: z.string().nullish(), content: z.string().nullish() })).nullish(),
  salaryRange: z
    .object({ min: z.number().nullish(), max: z.number().nullish(), currency: z.string().nullish(), interval: z.string().nullish() })
    .nullish()
});

const WORKPLACE: Readonly<Record<string, SourcedJob["remotePolicy"]>> = { remote: "remote", hybrid: "hybrid", "on-site": "onsite", onsite: "onsite" };
const PERIODS: readonly SalaryPeriod[] = ["year", "month", "week", "day", "hour"];

function salaryOf(range: z.infer<typeof PostingSchema>["salaryRange"]): SourcedJob["salary"] {
  if (!range || (range.min == null && range.max == null)) return null;
  const currency = range.currency?.toUpperCase() ?? null;
  return {
    min: range.min ?? null,
    max: range.max ?? null,
    currency: currency && /^[A-Z]{3}$/.test(currency) ? currency : null,
    // "per-year-salary", "per-hour-wage" and the like.
    period: PERIODS.find((period) => range.interval?.includes(period)) ?? null
  };
}

/** Lever's public Postings API: https://github.com/lever/postings-api */
export function createLeverSource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(slug, companyName, signal) {
      const url = `https://api.lever.co/v0/postings/${encodeURIComponent(slug)}?mode=json`;
      const postings = z.array(z.unknown()).parse(await fetchJson(url, signal, fetchImpl));
      const jobs = postings.flatMap((raw): SourcedJob[] => {
        const posting = PostingSchema.safeParse(raw);
        if (!posting.success) return [];
        const job = posting.data;
        const place = job.categories?.location?.trim() || null;
        const lists = (job.lists ?? []).map(({ text, content }) => [text ?? "", content ? htmlToText(content) : ""].join("\n"));
        const country = job.country?.toUpperCase();
        return [
          {
            source: "lever",
            externalId: job.id,
            title: job.text,
            company: companyName,
            location: place,
            remotePolicy: WORKPLACE[job.workplaceType?.toLowerCase() ?? ""] ?? remotePolicyFromText(place),
            salary: salaryOf(job.salaryRange),
            url: job.hostedUrl,
            // Lever states the posting's country; that is where the job can be taken.
            acceptedCountries: country && /^[A-Z]{2}$/.test(country) ? [country] : [],
            acceptedTimezones: [],
            descriptionText: [job.descriptionPlain || (job.description ? htmlToText(job.description) : ""), ...lists, job.additionalPlain ?? ""].filter(Boolean).join("\n\n")
          }
        ];
      });
      return { jobs, dropped: postings.length - jobs.length };
    }
  };
}
