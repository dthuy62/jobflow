import { describe, expect, it } from "vitest";
import { toStorableJob } from "../src/adapters/pg-job-index.js";
import { createAshbySource } from "../src/adapters/sources/ashby.js";
import { fetchJson, SOURCE_MAX_BYTES } from "../src/adapters/sources/fetch-json.js";
import { createGreenhouseSource } from "../src/adapters/sources/greenhouse.js";
import { createLeverSource } from "../src/adapters/sources/lever.js";
import { createJobSources } from "../src/adapters/sources/index.js";
import { DEV_ONLY_COMPANIES, SEED_COMPANIES } from "../src/adapters/sources/seed-companies.js";
import { createSmartRecruitersSource, SMARTRECRUITERS_PAGE_MAX_BYTES } from "../src/adapters/sources/smartrecruiters.js";
import { MAX_POSTINGS_PER_BOARD } from "../src/core/feed.js";
import { createVietnamWorksSource } from "../src/adapters/sources/vietnamworks.js";
import type { SourcedJob } from "../src/core/ports.js";

/** Records the request and answers with this body. */
function fakeFetch(body: unknown, init: ResponseInit = {}) {
  const calls: { url: string; init: RequestInit | undefined }[] = [];
  const fetchImpl = (async (url: string, requestInit?: RequestInit) => {
    calls.push({ url, init: requestInit });
    return new Response(typeof body === "string" ? body : JSON.stringify(body), init);
  }) as typeof fetch;
  return { fetchImpl, calls };
}

const signal = new AbortController().signal;

describe("job sources", () => {
  it("Greenhouse: reads the public board API, unescapes and strips the HTML, and skips malformed postings", async () => {
    const { fetchImpl, calls } = fakeFetch({
      jobs: [
        { id: 42, title: "Nurse", absolute_url: "https://boards.greenhouse.io/x/jobs/42", location: { name: "Remote - US" }, content: "&lt;p&gt;Care &amp;amp; heal&lt;/p&gt;" },
        { id: 43, title: null }
      ]
    });
    const { jobs, dropped } = await createGreenhouseSource(fetchImpl).fetchJobs("acme co", "Acme", signal);
    expect(dropped).toBe(1);
    expect(calls[0]?.url).toBe("https://boards-api.greenhouse.io/v1/boards/acme%20co/jobs?content=true");
    expect(calls[0]?.init?.redirect).toBe("error");
    expect(jobs).toEqual([
      expect.objectContaining({ source: "greenhouse", externalId: "42", company: "Acme", location: "Remote - US", remotePolicy: "remote", descriptionText: "Care & heal" })
    ]);
  });

  it("Lever: reads the work policy, pay and country", async () => {
    const { fetchImpl, calls } = fakeFetch([
      {
        id: "abc",
        text: "Barista",
        hostedUrl: "https://jobs.lever.co/x/abc",
        categories: { location: "Berlin" },
        workplaceType: "on-site",
        country: "de",
        descriptionPlain: "",
        description: "<p>Make coffee.</p>",
        lists: [{ text: "You", content: "<li>Love beans</li>" }],
        salaryRange: { min: 30000, max: 40000, currency: "eur", interval: "per-year-salary" }
      }
    ]);
    const [job] = (await createLeverSource(fetchImpl).fetchJobs("x", "X", signal)).jobs;
    expect(calls[0]?.url).toBe("https://api.lever.co/v0/postings/x?mode=json");
    expect(job).toMatchObject({
      remotePolicy: "onsite",
      acceptedCountries: ["DE"],
      salary: { min: 30000, max: 40000, currency: "EUR", period: "year" }
    });
    expect(job?.descriptionText).toContain("Make coffee.");
    expect(job?.descriptionText).toContain("Love beans");
  });

  it("Ashby: skips unlisted postings and reads the work policy", async () => {
    const { fetchImpl, calls } = fakeFetch({
      jobs: [
        { id: "1", title: "Designer", jobUrl: "https://jobs.ashbyhq.com/x/1", location: "Lisbon", workplaceType: "Hybrid", descriptionPlain: "Draw." },
        { id: "2", title: "Hidden", jobUrl: "https://jobs.ashbyhq.com/x/2", isListed: false }
      ]
    });
    const { jobs, dropped } = await createAshbySource(fetchImpl).fetchJobs("x", "X", signal);
    expect(calls[0]?.url).toBe("https://api.ashbyhq.com/posting-api/job-board/x");
    // An unlisted posting is not on the board, not unreadable: a board of only unlisted jobs must still close them.
    expect(dropped).toBe(0);
    expect(jobs.map(({ externalId, remotePolicy }) => [externalId, remotePolicy])).toEqual([["1", "hybrid"]]);
  });

  it("fails on an error status or an answer over the size cap, so a scan changes nothing", async () => {
    await expect(fetchJson("https://x.test", signal, fakeFetch({}, { status: 404 }).fetchImpl)).rejects.toMatchObject({ code: "HTTP_404" });
    const huge = fakeFetch("x", { headers: { "content-length": String(SOURCE_MAX_BYTES + 1) } });
    await expect(fetchJson("https://x.test", signal, huge.fetchImpl)).rejects.toMatchObject({ code: "TOO_LARGE" });
    const streamed = fakeFetch(`"${"x".repeat(SOURCE_MAX_BYTES)}"`);
    await expect(fetchJson("https://x.test", signal, streamed.fetchImpl)).rejects.toMatchObject({ code: "TOO_LARGE" });
  });

  it("SmartRecruiters: pages through one country's postings and reads the place and work policy", async () => {
    const posting = (id: string, location: object) => ({ id, name: `Kỹ sư ${id}`, location, experienceLevel: { label: "Mid-Senior Level" } });
    const pages = [
      { totalFound: 101, content: Array.from({ length: 100 }, (_, i) => posting(String(i), { fullLocation: "Ho Chi Minh City, , Vietnam", country: "vn" })) },
      { totalFound: 101, content: [posting("100", { city: "Hanoi", country: "vn", remote: true }), { id: "bad" }] }
    ];
    const calls: string[] = [];
    const fetchImpl = (async (url: string) => {
      calls.push(url);
      return new Response(JSON.stringify(pages[calls.length - 1]));
    }) as typeof fetch;
    const { jobs, dropped } = await createSmartRecruitersSource(fetchImpl).fetchJobs("BoschGroup:vn", "Bosch", signal);
    expect(calls).toEqual([
      "https://api.smartrecruiters.com/v1/companies/BoschGroup/postings?limit=100&offset=0&country=vn",
      "https://api.smartrecruiters.com/v1/companies/BoschGroup/postings?limit=100&offset=100&country=vn"
    ]);
    expect(dropped).toBe(1);
    expect(jobs).toHaveLength(101);
    expect(jobs[0]).toMatchObject({
      source: "smartrecruiters",
      location: "Ho Chi Minh City, Vietnam",
      remotePolicy: "onsite",
      acceptedCountries: ["VN"],
      url: "https://jobs.smartrecruiters.com/BoschGroup/0",
      descriptionText: "Mid-Senior Level"
    });
    expect(jobs[100]).toMatchObject({ location: "Hanoi", remotePolicy: "remote" });
  });

  it("SmartRecruiters: refuses a board over the cap from its first page, and bounds each page's size", async () => {
    const calls: string[] = [];
    const fetchImpl = (async (url: string) => {
      calls.push(url);
      return new Response(JSON.stringify({ totalFound: MAX_POSTINGS_PER_BOARD + 1, content: [] }));
    }) as typeof fetch;
    await expect(createSmartRecruitersSource(fetchImpl).fetchJobs("x", "X", signal)).rejects.toMatchObject({ code: "TOO_MANY_POSTINGS" });
    expect(calls).toHaveLength(1);
    const big = fakeFetch(JSON.stringify({ totalFound: 1, content: [{ id: "1", name: "x".repeat(SMARTRECRUITERS_PAGE_MAX_BYTES) }] }));
    await expect(createSmartRecruitersSource(big.fetchImpl).fetchJobs("x", "X", signal)).rejects.toMatchObject({ code: "TOO_LARGE" });
    // A posting with an overlong field is dropped, so 10,000 postings stay small.
    const long = fakeFetch(JSON.stringify({ totalFound: 2, content: [{ id: "1", name: "x".repeat(2000) }, { id: "2", name: "Dev" }] }));
    expect(await createSmartRecruitersSource(long.fetchImpl).fetchJobs("x", "X", signal)).toMatchObject({ dropped: 1, jobs: [{ title: "Dev" }] });
  });

  it("VietnamWorks: reads job links from the sitemap, the title from the link", async () => {
    const { fetchImpl, calls } = fakeFetch(`<?xml version="1.0"?><urlset>
      <url><loc>https://www.vietnamworks.com/truong-phong-ke-toan-thue-1794913515293688228-2132392-jv</loc></url>
      <url><loc>https://www.vietnamworks.com/-senior-treasury-accountant-8-months-2131997-jv</loc></url>
      <url><loc>https://www.vietnamworks.com/giam-djoc-django-team-2131000-jv</loc></url>
      <url><loc>https://www.vietnamworks.com/chuyen-vien-bdjs-tuyen-dj-quan-bar-2131001-jv</loc></url>
      <url><loc>https://www.vietnamworks.com/senior-claims-adjuster-2131002-jv</loc></url>
      <url><loc>https://www.vietnamworks.com/viec-lam-ke-toan</loc></url>
      <url><loc>https://evil.example/x-1-2-jv</loc></url>
    </urlset>`);
    const { jobs, dropped } = await createVietnamWorksSource(fetchImpl).fetchJobs("jobs", "VietnamWorks", signal);
    expect(calls[0]?.url).toBe("https://www.vietnamworks.com/sitemap/jobs.xml");
    expect(dropped).toBe(2);
    expect(jobs[1]).toMatchObject({ externalId: "2131997", title: "senior treasury accountant 8 months" });
    expect(jobs[2]?.title).toBe("giam doc django team");
    // "đ" inside a word too ("bđs"), but a "DJ" stays one.
    expect(jobs[3]?.title).toBe("chuyen vien bds tuyen dj quan bar");
    // English keeps its "dj": "đ" never follows a vowel in a Vietnamese syllable.
    expect(jobs[4]?.title).toBe("senior claims adjuster");
    expect(jobs.slice(0, 1)).toEqual([
      expect.objectContaining({
        source: "vietnamworks",
        externalId: "2132392",
        title: "truong phong ke toan thue",
        url: "https://www.vietnamworks.com/truong-phong-ke-toan-thue-1794913515293688228-2132392-jv",
        acceptedCountries: ["VN"]
      })
    ]);
  });

  it("seeds only providers with a source, with slugs safe in a path", () => {
    expect(SEED_COMPANIES.length).toBeGreaterThan(100);
    const sources = createJobSources({ devOnly: false });
    for (const { source, slug } of SEED_COMPANIES) {
      expect(sources[source]).toBeDefined();
      expect(slug).toMatch(/^[A-Za-z0-9._:-]+$/);
    }
  });

  it("scans the sources whose terms were not checked only outside production", () => {
    const dev = createJobSources({ devOnly: true });
    expect(createJobSources({ devOnly: false }).vietnamworks).toBeUndefined();
    for (const { source } of DEV_ONLY_COMPANIES) expect(dev[source]).toBeDefined();
  });
});

describe("before a job is stored", () => {
  const job: SourcedJob = {
    source: "greenhouse",
    externalId: "1",
    title: "Nurse",
    company: "Acme",
    location: null,
    remotePolicy: "unknown",
    salary: null,
    url: "https://jobs.example.com/1",
    acceptedCountries: [],
    acceptedTimezones: [],
    descriptionText: "Care."
  };

  it("clips long text and gives an empty description the title", () => {
    const stored = toStorableJob({ ...job, title: `${"T".repeat(300)}\u0000`, descriptionText: "  " });
    expect(stored?.title).toHaveLength(200);
    expect(stored?.descriptionText).toBe("T".repeat(200));
  });

  it.each([
    ["a link with user info", { url: "https://jobs.example.com@evil.example/1" }],
    ["a javascript link", { url: "javascript:alert(1)" }],
    ["a bad country", { acceptedCountries: ["Vietnam"] }],
    ["an empty title", { title: "   " }]
  ])("refuses %s", (_name, change) => {
    expect(toStorableJob({ ...job, ...change })).toBeUndefined();
  });
});
