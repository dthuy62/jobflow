import { htmlToText } from "@jobflow/safety";
import { z } from "zod";
import { MAX_POSTINGS_PER_BOARD } from "../../core/feed.js";
import { SourceError, type JobSource, type SourcedJob } from "../../core/ports.js";
import { postJson } from "./fetch-json.js";

const SEARCH_URL = "https://ms.vietnamworks.com/job-search/v1.0/search";
/** The most the search returns per page. */
const PAGE_SIZE = 100;
/** A page of 100 with descriptions is about 900 KiB. Bounds what one page can make a scan hold. */
export const VIETNAMWORKS_PAGE_MAX_BYTES = 8 * 1024 * 1024;
const JOB_URL = /^https:\/\/www\.vietnamworks\.com\/[a-z0-9-]+-jv$/;

const PageSchema = z.object({ meta: z.object({ nbHits: z.number() }), data: z.array(z.unknown()) });
const Text = z.string().max(1000);
/**
 * Only what the feed shows and matching reads. The hit also carries the recruiter's name and email: never kept.
 * A hit with a longer field is dropped.
 */
const HitSchema = z.object({
  jobId: z.number().int().positive(),
  jobTitle: Text,
  jobUrl: Text,
  companyName: Text,
  workingLocations: z.array(z.object({ cityNameVI: Text.nullish() })).nullish(),
  jobDescription: z.string().max(20_000).nullish(),
  jobRequirement: z.string().max(20_000).nullish(),
  isSalaryVisible: z.boolean().nullish(),
  salaryMin: z.number().nullish(),
  salaryMax: z.number().nullish(),
  salaryCurrency: Text.nullish(),
  salaryPeriodId: z.number().nullish()
});
type Hit = z.infer<typeof HitSchema>;

/**
 * VietnamWorks' job search, the undocumented API its own site calls: employer, cities, salary and description, which the
 * sitemap does not carry. Development only (owner, 2026-12-20): an internal API whose terms were not checked; it may
 * change without notice. The client is Node's own, not posing as a browser.
 */
export function createVietnamWorksSource(fetchImpl?: typeof fetch, pageSize = PAGE_SIZE): JobSource {
  return {
    async fetchJobs(_slug, _companyName, signal) {
      const hits: (Hit | null)[] = [];
      for (let page = 0; page * pageSize < MAX_POSTINGS_PER_BOARD; page++) {
        const answer = PageSchema.parse(await postJson(SEARCH_URL, { query: "", page, hitsPerPage: pageSize }, signal, fetchImpl, VIETNAMWORKS_PAGE_MAX_BYTES));
        // Refused before paging through it, as a board over the cap is refused whole.
        if (answer.meta.nbHits > MAX_POSTINGS_PER_BOARD) {
          throw new SourceError("TOO_MANY_POSTINGS", `The board lists ${answer.meta.nbHits} postings, over ${MAX_POSTINGS_PER_BOARD}.`);
        }
        // Only the fields read are kept, not the raw page.
        hits.push(...answer.data.map((raw) => HitSchema.safeParse(raw).data ?? null));
        if (answer.data.length < pageSize || hits.length >= answer.meta.nbHits) break;
      }
      const jobs = hits.flatMap((hit): SourcedJob[] => (hit && JOB_URL.test(hit.jobUrl) ? [toJob(hit)] : []));
      return { jobs, dropped: hits.length - jobs.length };
    }
  };
}

function toJob(hit: Hit): SourcedJob {
  const cities = [...new Set((hit.workingLocations ?? []).map(({ cityNameVI }) => cityNameVI?.trim()).filter(Boolean))];
  const shown = hit.isSalaryVisible === true;
  const min = shown && hit.salaryMin ? hit.salaryMin : null;
  const max = shown && hit.salaryMax ? hit.salaryMax : null;
  return {
    source: "vietnamworks",
    externalId: String(hit.jobId),
    title: hit.jobTitle,
    company: hit.companyName,
    location: cities.length ? cities.join(", ") : null,
    remotePolicy: "unknown",
    // The search only says "/tháng" for period 1; other periods are left unknown rather than guessed.
    salary: min || max ? { min, max, currency: hit.salaryCurrency ?? null, period: hit.salaryPeriodId === 1 ? "month" : null } : null,
    url: hit.jobUrl,
    acceptedCountries: ["VN"],
    acceptedTimezones: [],
    descriptionText: [hit.jobDescription, hit.jobRequirement].filter((html): html is string => !!html).map((html) => htmlToText(html)).join("\n\n")
  };
}
