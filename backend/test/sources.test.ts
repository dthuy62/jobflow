import { describe, expect, it } from "vitest";
import { toStorableJob } from "../src/adapters/pg-job-index.js";
import { createAshbySource } from "../src/adapters/sources/ashby.js";
import { fetchJson, SOURCE_MAX_BYTES } from "../src/adapters/sources/fetch-json.js";
import { createGreenhouseSource } from "../src/adapters/sources/greenhouse.js";
import { createLeverSource } from "../src/adapters/sources/lever.js";
import { SEED_COMPANIES } from "../src/adapters/sources/seed-companies.js";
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

  it("seeds only providers with a source, with slugs safe in a path", () => {
    expect(SEED_COMPANIES.length).toBeGreaterThan(90);
    for (const { source, slug } of SEED_COMPANIES) {
      expect(["greenhouse", "lever", "ashby"]).toContain(source);
      expect(slug).toMatch(/^[A-Za-z0-9._-]+$/);
    }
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
