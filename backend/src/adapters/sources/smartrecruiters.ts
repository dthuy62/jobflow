import { z } from "zod";
import { MAX_POSTINGS_PER_BOARD } from "../../core/feed.js";
import { SourceError, type JobSource, type SourcedJob } from "../../core/ports.js";
import { fetchJson } from "./fetch-json.js";

const PAGE_SIZE = 100;
/** A list page has no descriptions: 100 postings are about 200 KiB. Bounds what one board can make a scan hold. */
export const SMARTRECRUITERS_PAGE_MAX_BYTES = 4 * 1024 * 1024;

const PageSchema = z.object({ totalFound: z.number(), content: z.array(z.unknown()) });
/** Bounds what a kept posting can hold: a posting with a longer field is dropped. */
const Text = z.string().max(1000);
const Label = z.object({ label: Text.nullish() }).nullish();
const PostingSchema = z.object({
  id: z.string().max(200),
  name: Text,
  location: z
    .object({ fullLocation: Text.nullish(), city: Text.nullish(), country: Text.nullish(), remote: z.boolean().nullish(), hybrid: z.boolean().nullish() })
    .nullish(),
  industry: Label,
  function: Label,
  experienceLevel: Label,
  typeOfEmployment: Label
});

/**
 * SmartRecruiters' public Posting API: https://developers.smartrecruiters.com/docs/posting-api
 * The slug is the company identifier, with an optional country after a colon ("BoschGroup:vn"), so a global employer
 * is read for one country only.
 */
export function createSmartRecruitersSource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(slug, companyName, signal) {
      const [identifier = "", country] = slug.split(":");
      const postings: (z.infer<typeof PostingSchema> | null)[] = [];
      for (let offset = 0; offset < MAX_POSTINGS_PER_BOARD; offset += PAGE_SIZE) {
        const query = new URLSearchParams({ limit: String(PAGE_SIZE), offset: String(offset), ...(country ? { country } : {}) });
        const url = `https://api.smartrecruiters.com/v1/companies/${encodeURIComponent(identifier)}/postings?${query}`;
        const page = PageSchema.parse(await fetchJson(url, signal, fetchImpl, SMARTRECRUITERS_PAGE_MAX_BYTES));
        // Refused before paging through it, as a board over the cap is refused whole.
        if (page.totalFound > MAX_POSTINGS_PER_BOARD) {
          throw new SourceError("TOO_MANY_POSTINGS", `The board lists ${page.totalFound} postings, over ${MAX_POSTINGS_PER_BOARD}.`);
        }
        // Only the fields read are kept, not the raw page.
        postings.push(...page.content.map((raw) => PostingSchema.safeParse(raw).data ?? null));
        if (page.content.length < PAGE_SIZE || postings.length >= page.totalFound) break;
      }
      const jobs = postings.flatMap((job): SourcedJob[] => {
        if (job === null) return [];
        const place = job.location?.fullLocation?.replace(/(?:,\s*)+/g, ", ").trim() || job.location?.city?.trim() || null;
        const code = job.location?.country?.toUpperCase();
        return [
          {
            source: "smartrecruiters",
            externalId: job.id,
            title: job.name,
            company: companyName,
            location: place,
            remotePolicy: job.location?.remote ? "remote" : job.location?.hybrid ? "hybrid" : job.location ? "onsite" : "unknown",
            salary: null,
            url: `https://jobs.smartrecruiters.com/${encodeURIComponent(identifier)}/${encodeURIComponent(job.id)}`,
            acceptedCountries: code && /^[A-Z]{2}$/.test(code) ? [code] : [],
            acceptedTimezones: [],
            // shortcut: the list has no description, only these labels; fetch /postings/{id} for new jobs when keywords need the text.
            descriptionText: [job.industry?.label, job.function?.label, job.experienceLevel?.label, job.typeOfEmployment?.label].filter(Boolean).join("\n")
          }
        ];
      });
      return { jobs, dropped: postings.length - jobs.length };
    }
  };
}
