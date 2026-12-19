import type { JobSource, SourcedJob } from "../../core/ports.js";
import { fetchText } from "./fetch-json.js";

const SITEMAP_URL = "https://www.vietnamworks.com/sitemap/jobs.xml";
/** A job page: the title as a slug, sometimes a long number, the job id, then "-jv". */
const JOB_URL = /^https:\/\/www\.vietnamworks\.com\/-?([a-z0-9-]+?)(?:-\d{10,})?-(\d+)-jv$/;

/**
 * VietnamWorks' public job sitemap, which its robots.txt offers to crawlers. Development only (owner, 2026-12-19): its
 * terms were not checked for reuse. The job pages are rendered in the browser, so the sitemap is all this reads: the
 * title from the link, without marks, and the country.
 */
export function createVietnamWorksSource(fetchImpl?: typeof fetch): JobSource {
  return {
    async fetchJobs(_slug, companyName, signal) {
      const xml = await fetchText(SITEMAP_URL, signal, fetchImpl, "application/xml");
      const links = [...xml.matchAll(/<loc>\s*([^<\s]+)\s*<\/loc>/g)].map(([, link]) => link ?? "");
      const jobs = links.flatMap((url): SourcedJob[] => {
        const [, slug, id] = JOB_URL.exec(url) ?? [];
        if (!slug || !id) return [];
        return [
          {
            source: "vietnamworks",
            externalId: id,
            // The links write "đ" as "dj": "giam-djoc" is "giám đốc", "bdjs" is "bđs". "đ" never follows a vowel,
            // so "adjuster" keeps its "dj"; Django and a lone "DJ" keep theirs too.
            title: slug.replace(/-/g, " ").replace(/(?<![aeiouy])dj(?=[a-z])(?!ango)/g, "d"),
            // shortcut: the sitemap names no employer, so every job shows the board's name; read the job page when it is server-rendered or licensed.
            company: companyName,
            location: null,
            remotePolicy: "unknown",
            salary: null,
            url,
            acceptedCountries: ["VN"],
            acceptedTimezones: [],
            descriptionText: ""
          }
        ];
      });
      return { jobs, dropped: links.length - jobs.length };
    }
  };
}
