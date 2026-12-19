import { z } from "zod";
import { MAX_POSTINGS_PER_BOARD } from "../../core/feed.js";
import type { JobSource, SourcedJob } from "../../core/ports.js";
import { remotePolicyFromText } from "./greenhouse.js";
import { fetchJson } from "./fetch-json.js";

/** Workday answers at most 20 postings a page. */
const PAGE_SIZE = 20;
/** "nvidia:5:NVIDIAExternalCareerSite:Vietnam": tenant, wd host number, career site, and the search that keeps one country. */
const SLUG = /^([a-z0-9-]+):(\d{1,2}):([A-Za-z0-9_-]+):([A-Za-z ]{1,40})$/;

const PageSchema = z.object({ total: z.number().optional(), jobPostings: z.array(z.unknown()) });
const PostingSchema = z.object({
  title: z.string(),
  externalPath: z.string().regex(/^\/job\/[^?#\s]+$/),
  locationsText: z.string().nullish(),
  remoteType: z.string().nullish()
});

/**
 * The JSON a Workday career site's own page reads. Not a documented API; development only (owner, 2026-12-19).
 * The list has no description and names a place only when there is one ("2 Locations" otherwise).
 */
export function createWorkdaySource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(slug, companyName, signal) {
      const [, tenant, host, site, search] = SLUG.exec(slug) ?? [];
      if (!tenant || !host || !site || !search) throw new Error(`Bad Workday slug: ${slug}`);
      const origin = `https://${tenant}.wd${host}.myworkdayjobs.com`;
      const postings: unknown[] = [];
      let total = Infinity;
      for (let offset = 0; offset < Math.min(total, MAX_POSTINGS_PER_BOARD); offset += PAGE_SIZE) {
        const page = PageSchema.parse(
          await fetchJson(`${origin}/wday/cxs/${tenant}/${site}/jobs`, signal, fetchImpl, { appliedFacets: {}, limit: PAGE_SIZE, offset, searchText: search })
        );
        // Workday states the total on the first page only.
        if (offset === 0) total = page.total ?? 0;
        postings.push(...page.jobPostings);
        if (page.jobPostings.length < PAGE_SIZE) break;
      }
      const jobs = postings.flatMap((raw): SourcedJob[] => {
        const posting = PostingSchema.safeParse(raw);
        if (!posting.success) return [];
        const { title, externalPath, locationsText, remoteType } = posting.data;
        const place = locationsText && !/^\d+ locations?$/i.test(locationsText) ? locationsText : null;
        return [
          {
            source: "workday",
            // The path holds the requisition id and stays the same while the posting is up.
            externalId: externalPath,
            title,
            company: companyName,
            location: place,
            remotePolicy: remotePolicyFromText(remoteType ?? place),
            salary: null,
            url: `${origin}/${site}${externalPath}`,
            acceptedCountries: [],
            acceptedTimezones: [],
            descriptionText: ""
          }
        ];
      });
      return { jobs, dropped: postings.length - jobs.length };
    }
  };
}
