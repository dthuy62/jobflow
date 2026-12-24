import { CV_MARKDOWN_MAX_CHARS, CV_UPLOAD_MAX_BYTES, CvDtoSchema, CvImportDtoSchema, GuestResponseDtoSchema, SsoResponseDtoSchema } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { request as httpRequest } from "node:http";
import { connect, type AddressInfo } from "node:net";
import pg from "pg";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createLocalKeyManager, missingKeyManager } from "../src/adapters/local-key-manager.js";
import { createPgTrackerRepository } from "../src/adapters/pg-tracker-repository.js";
import { createPgDeviceRepository } from "../src/adapters/pg-device-repository.js";
import { createPgFeedReader } from "../src/adapters/pg-feed-reader.js";
import { createPgPreferencesRepository } from "../src/adapters/pg-preferences-repository.js";
import { cleanCvText, CvUnreadableError, ExtractorUnavailableError, gcmOpen, gcmSeal, openCv, sealCv } from "../src/core/cv.js";
import type { UserId } from "../src/core/identity.js";
import type { CvExtractor, CvStore } from "../src/core/ports.js";
import { migrateUp } from "../src/db/migrate.js";
import { createPool } from "../src/db/pool.js";
import { IMPORT_LIMIT_PER_MINUTE } from "../src/http/rate-limits.js";
import { IMPORTS_AT_ONCE } from "../src/http/routes/cv.js";
import { createServer, type ServerDeps } from "../src/server.js";
import { withTestDatabase, type TestDatabase } from "./support/database.js";
import { asUser, createRealAuth, createTestServer, testConfig, testCv, testKeys } from "./support/server.js";

const CV = "/api/v1/me/cv";
const IMPORT = "/api/v1/me/cv/import";
/** In every synthetic CV here. It must never reach a log line, an error body or the database's bytes. */
const MARKER = "Zebra-Quartz-7731";
const CV_TEXT = `# Sample Person\n\n${MARKER}\n\n${"Staff nurse, Example Hospital, 2020 to now.\n".repeat(8)}`.trim();
const PDF = Buffer.from("%PDF-1.7\nsynthetic");

const extracting = (answer: string | Error, seen: Buffer[] = []): CvExtractor => ({
  async extract(pdf) {
    seen.push(pdf);
    if (answer instanceof Error) throw answer;
    return answer;
  }
});
const noStore: CvStore = {
  find: async () => undefined,
  replace: async () => {
    throw new Error("An import must not store anything.");
  }
};
const cvWith = (parts: Partial<ServerDeps["cv"]>): ServerDeps["cv"] => ({ keys: testKeys, store: noStore, extractor: extracting(CV_TEXT), ...parts });
const importing = (server: FastifyInstance, body: Buffer | string | object = PDF, headers: Record<string, string> = {}) =>
  server.inject({ method: "POST", url: IMPORT, headers: { ...asUser(), "content-type": "application/pdf", ...headers }, payload: body });
const codeOf = (response: { json(): { error: { code: string } } }) => response.json().error.code;

describe("the CV's encryption", () => {
  const key = Buffer.alloc(32, 7);
  const user = "11111111-1111-4111-8111-111111111111" as UserId;
  const other = "22222222-2222-4222-8222-222222222222" as UserId;

  it("opens what it sealed, and never seals the same text to the same bytes", () => {
    const first = gcmSeal(key, user, Buffer.from(CV_TEXT));
    const second = gcmSeal(key, user, Buffer.from(CV_TEXT));
    expect(gcmOpen(key, user, first.nonce, first.ciphertext).toString()).toBe(CV_TEXT);
    expect(first.nonce.equals(second.nonce)).toBe(false);
    expect(first.ciphertext.equals(second.ciphertext)).toBe(false);
    expect(first.ciphertext.includes(Buffer.from(MARKER))).toBe(false);
  });

  it("refuses another user, a changed byte anywhere, a shortened tag and an empty value", () => {
    const { nonce, ciphertext } = gcmSeal(key, user, Buffer.from(CV_TEXT));
    const flipped = (bytes: Buffer, at: number) => {
      const copy = Buffer.from(bytes);
      copy[at] = (copy[at] as number) ^ 1;
      return copy;
    };
    expect(() => gcmOpen(key, other, nonce, ciphertext)).toThrow();
    expect(() => gcmOpen(flipped(key, 0), user, nonce, ciphertext)).toThrow();
    expect(() => gcmOpen(key, user, flipped(nonce, 0), ciphertext)).toThrow();
    expect(() => gcmOpen(key, user, nonce, flipped(ciphertext, 0))).toThrow();
    expect(() => gcmOpen(key, user, nonce, flipped(ciphertext, ciphertext.length - 1))).toThrow();
    expect(() => gcmOpen(key, user, nonce, ciphertext.subarray(0, ciphertext.length - 4))).toThrow();
    expect(() => gcmOpen(key, user, nonce, Buffer.alloc(0))).toThrow();
  });

  it("wraps each CV's own key for one user: a new key every time, and the wrapped key opens for no one else", async () => {
    const first = await sealCv(testKeys, user, CV_TEXT);
    const second = await sealCv(testKeys, user, CV_TEXT);
    expect(await openCv(testKeys, user, first)).toBe(CV_TEXT);
    expect(first.wrappedKey.equals(second.wrappedKey)).toBe(false);
    expect((await testKeys.unwrap(first.wrappedKey, user)).equals(await testKeys.unwrap(second.wrappedKey, user))).toBe(false);
    await expect(openCv(testKeys, other, first)).rejects.toThrow();
    await expect(testKeys.unwrap(first.wrappedKey, other)).rejects.toThrow();
    await expect(openCv(createLocalKeyManager("dev-only-another-cv-key-0123456789abc"), user, first)).rejects.toThrow();
    // The data key is not readable in what is stored.
    expect(first.wrappedKey.includes(await testKeys.unwrap(first.wrappedKey, user))).toBe(false);
  });

  it("stores and reads nothing when there is no key service", async () => {
    await expect(sealCv(missingKeyManager, user, CV_TEXT)).rejects.toThrow(/key service/);
    await expect(openCv(missingKeyManager, user, await sealCv(testKeys, user, CV_TEXT))).rejects.toThrow(/key service/);
  });
});

describe("cleanCvText", () => {
  it.each([
    ["page breaks and other control characters", "Name\fNext page\u0000\u0007\u001b[31m\u0085", "NameNext page[31m"],
    ["Windows and old Mac line ends", "a\r\nb\rc", "a\nb\nc"],
    ["runs of blank lines and trailing spaces", "a  \t\n\n\n\n\nb   ", "a\n\nb"],
    ["tabs and Vietnamese", "Kỹ năng:\tTiếng Việt", "Kỹ năng:\tTiếng Việt"]
  ])("handles %s", (_name, text, cleaned) => {
    expect(cleanCvText(text)).toBe(cleaned);
  });

  // A PDF can make pdftotext print such a run, and a pass that retries from each space would stop the whole API.
  it("takes a long run of spaces that does not end its line without slowing down", () => {
    const started = performance.now();
    expect(cleanCvText(`${" ".repeat(100_000)}x\na \t`)).toBe("x\na");
    expect(performance.now() - started).toBeLessThan(1000);
  });
});

describe("the CV routes without a database", () => {
  it.each([
    ["GET", CV],
    ["PUT", CV],
    ["POST", IMPORT]
  ] as const)("%s %s answers 401 without a token, before reading a body", async (method, url) => {
    const seen: Buffer[] = [];
    const { server } = await createTestServer({ cv: cvWith({ extractor: extracting(CV_TEXT, seen) }) });
    const response = await server.inject({ method, url, ...(method === "GET" ? {} : { headers: { "content-type": "application/pdf" }, payload: PDF }) });
    expect(response.statusCode).toBe(401);
    expect(seen).toEqual([]);
    await server.close();
  });

  it.each([
    ["no text", {}],
    ["empty text", { markdown: "  " }],
    ["a field the contract dropped", { markdown: CV_TEXT, importId: "import_01" }],
    ["text over the limit", { markdown: "x".repeat(CV_MARKDOWN_MAX_CHARS + 1) }],
    ["a NUL", { markdown: "a\u0000b" }]
  ])("PUT answers 400 for %s, and stores nothing", async (_name, payload) => {
    const { server, logs } = await createTestServer({ cv: cvWith({}) });
    const response = await server.inject({ method: "PUT", url: CV, headers: asUser(), payload });
    expect(response.statusCode).toBe(400);
    expect(codeOf(response)).toBe("VALIDATION_ERROR");
    expect(logs()).not.toContain(MARKER);
    await server.close();
  });

  it("answers 503 when storage fails, and logs that without the CV", async () => {
    const failing = async () => {
      throw new Error("connection refused");
    };
    const { server, logs } = await createTestServer({ cv: cvWith({ store: { find: failing, replace: failing } }) });
    for (const method of ["GET", "PUT"] as const) {
      const response = await server.inject({ method, url: CV, headers: asUser(), ...(method === "PUT" ? { payload: { markdown: CV_TEXT } } : {}) });
      expect(response.statusCode).toBe(503);
      expect(codeOf(response)).toBe("UNAVAILABLE");
      expect(response.body).not.toContain(MARKER);
    }
    expect(logs()).toContain("cv storage failed");
    expect(logs()).not.toContain(MARKER);
    await server.close();
  });

  it("stores nothing, readable or not, when there is no key service", async () => {
    const { server, logs } = await createTestServer({ cv: cvWith({ keys: missingKeyManager }) });
    const response = await server.inject({ method: "PUT", url: CV, headers: asUser(), payload: { markdown: CV_TEXT } });
    expect(response.statusCode).toBe(503);
    // noStore throws a different message when it is reached.
    expect(logs()).toContain("No key service is configured");
    await server.close();
  });

  it("does not take a PDF body on any other route", async () => {
    const { server } = await createTestServer({ cv: cvWith({}) });
    const response = await server.inject({ method: "PUT", url: CV, headers: { ...asUser(), "content-type": "application/pdf" }, payload: PDF });
    expect(response.statusCode).toBe(415);
    await server.close();
  });
});

describe("POST /me/cv/import", () => {
  it("answers the cleaned text of the file it was sent, stores nothing and logs only sizes", async () => {
    const seen: Buffer[] = [];
    const { server, logs, logLines } = await createTestServer({ cv: cvWith({ extractor: extracting(`\f${CV_TEXT}\r\n\n\n\n\u0007`, seen) }) });
    const response = await importing(server);
    expect(response.statusCode, response.body).toBe(200);
    expect(CvImportDtoSchema.parse(response.json())).toEqual({ markdown: CV_TEXT });
    expect(seen).toEqual([PDF]);
    expect(logs()).not.toContain(MARKER);
    expect(logLines().find((line) => line.msg === "cv imported")).toMatchObject({ fileBytes: PDF.length, textChars: CV_TEXT.length });
    // noStore fails the request if anything is written.
    await server.close();
  });

  it.each([
    ["a DOCX, which is a zip", Buffer.from("PK\u0003\u0004word/document.xml")],
    ["plain text", Buffer.from(CV_TEXT)],
    ["a page that mentions PDF", Buffer.from("<html>%PDF-1.7</html>")],
    ["a cut-off start", Buffer.from("%PDF")],
    ["nothing", Buffer.alloc(0)]
  ])("answers 415 for %s that claims to be a PDF, without reading it", async (_name, body) => {
    const seen: Buffer[] = [];
    const { server } = await createTestServer({ cv: cvWith({ extractor: extracting(CV_TEXT, seen) }) });
    const response = await importing(server, body);
    expect(response.statusCode).toBe(415);
    expect(codeOf(response)).toBe("UNSUPPORTED_MEDIA_TYPE");
    expect(seen).toEqual([]);
    await server.close();
  });

  it.each(["application/octet-stream", "text/plain", "multipart/form-data; boundary=x", "application/msword"])(
    "answers 415 for a real PDF sent as %s",
    async (contentType) => {
      const seen: Buffer[] = [];
      const { server } = await createTestServer({ cv: cvWith({ extractor: extracting(CV_TEXT, seen) }) });
      const response = await importing(server, PDF, { "content-type": contentType });
      expect(response.statusCode).toBe(415);
      expect(seen).toEqual([]);
      await server.close();
    }
  );

  it("answers 415 for JSON, which every other route takes", async () => {
    const { server } = await createTestServer({ cv: cvWith({}) });
    const response = await server.inject({ method: "POST", url: IMPORT, headers: asUser(), payload: { markdown: CV_TEXT } });
    expect(response.statusCode).toBe(415);
    await server.close();
  });

  it("takes a file of exactly 5 MiB and answers 413 for one byte more", async () => {
    const seen: Buffer[] = [];
    const { server } = await createTestServer({ cv: cvWith({ extractor: extracting(CV_TEXT, seen) }) });
    const atLimit = Buffer.concat([PDF, Buffer.alloc(CV_UPLOAD_MAX_BYTES - PDF.length, 0x20)]);
    expect((await importing(server, atLimit)).statusCode).toBe(200);
    const over = await importing(server, Buffer.concat([atLimit, Buffer.from(" ")]));
    expect(over.statusCode).toBe(413);
    expect(codeOf(over)).toBe("PAYLOAD_TOO_LARGE");
    expect(seen.map((pdf) => pdf.length)).toEqual([CV_UPLOAD_MAX_BYTES]);
    await server.close();
  });

  it("counts the bytes itself: a body that declares no length stops at the limit too", async () => {
    const seen: Buffer[] = [];
    const { server } = await createTestServer({ cv: cvWith({ extractor: extracting(CV_TEXT, seen) }) });
    await server.listen({ host: "127.0.0.1", port: 0 });
    const { port } = server.server.address() as AddressInfo;
    const status = await new Promise<number | undefined>((resolve, reject) => {
      // No Content-Length, so Node sends it chunked.
      const call = httpRequest({ host: "127.0.0.1", port, path: IMPORT, method: "POST", headers: { ...asUser(), "content-type": "application/pdf" } }, (answer) => {
        answer.resume();
        resolve(answer.statusCode);
      });
      call.on("error", reject);
      call.write(PDF);
      const chunk = Buffer.alloc(64 * 1024, 0x20);
      for (let sent = PDF.length; sent <= CV_UPLOAD_MAX_BYTES; sent += chunk.length) call.write(chunk);
      call.end();
    });
    expect(status).toBe(413);
    expect(seen).toEqual([]);
    await server.close();
  });

  it.each([
    ["a file with no text", new CvUnreadableError(), 422, "CV_UNREADABLE"],
    ["a busy extractor", new ExtractorUnavailableError("BUSY"), 503, "UNAVAILABLE"],
    ["an extractor that fails in a way no one planned", new Error(`parser said: ${MARKER}`), 503, "UNAVAILABLE"]
  ] as const)("answers for %s", async (_name, failure, status, code) => {
    const { server, logs } = await createTestServer({ cv: cvWith({ extractor: extracting(failure) }) });
    const response = await importing(server);
    expect(response.statusCode).toBe(status);
    expect(codeOf(response)).toBe(code);
    expect(response.body).not.toContain(MARKER);
    // An error from whatever read the file can quote the file, so its text is not logged.
    expect(logs()).not.toContain(MARKER);
    if (status === 503) expect(logs()).toContain("cv extractor unavailable");
    await server.close();
  });

  it("answers 422 for text too short to be a CV, counting no spaces, and takes the first length that is not", async () => {
    const letters = (count: number) => `${"ab ".repeat(count / 2)}\n\n   `;
    const short = await createTestServer({ cv: cvWith({ extractor: extracting(letters(198)) }) });
    const response = await importing(short.server);
    expect(response.statusCode).toBe(422);
    expect(codeOf(response)).toBe("CV_UNREADABLE");
    await short.server.close();

    const enough = await createTestServer({ cv: cvWith({ extractor: extracting(letters(200)) }) });
    expect((await importing(enough.server)).statusCode).toBe(200);
    await enough.server.close();
  });

  it("answers 413 when the text is longer than a CV may be, and takes the longest that fits", async () => {
    const long = await createTestServer({ cv: cvWith({ extractor: extracting("x".repeat(CV_MARKDOWN_MAX_CHARS + 1)) }) });
    const response = await importing(long.server);
    expect(response.statusCode).toBe(413);
    expect(codeOf(response)).toBe("PAYLOAD_TOO_LARGE");
    await long.server.close();

    const fits = await createTestServer({ cv: cvWith({ extractor: extracting("x".repeat(CV_MARKDOWN_MAX_CHARS)) }) });
    expect((await importing(fits.server)).statusCode).toBe(200);
    await fits.server.close();
  });

  it("takes one file at a time from a user, and another user's meanwhile", async () => {
    let release: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      release = resolve;
    });
    let reading = 0;
    const slow: CvExtractor = {
      async extract() {
        reading += 1;
        await held;
        return CV_TEXT;
      }
    };
    const { server } = await createTestServer({ cv: cvWith({ extractor: slow }) });
    const first = importing(server, PDF, asUser("one"));
    await expect.poll(() => reading).toBe(1);

    const second = await importing(server, PDF, asUser("one"));
    expect(second.statusCode).toBe(429);
    expect(codeOf(second)).toBe("RATE_LIMITED");
    const other = importing(server, PDF, asUser("two"));
    await expect.poll(() => reading).toBe(2);

    release();
    expect([(await first).statusCode, (await other).statusCode]).toEqual([200, 200]);
    expect((await importing(server, PDF, asUser("one"))).statusCode).toBe(200);
    await server.close();
  });

  it("keeps a user's place until the extractor is done with the file, also when the client hangs up", async () => {
    let release: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      release = resolve;
    });
    let reading = 0;
    const slow: CvExtractor = {
      async extract() {
        reading += 1;
        await held;
        return CV_TEXT;
      }
    };
    const { server } = await createTestServer({ cv: cvWith({ extractor: slow }) });
    await server.listen({ host: "127.0.0.1", port: 0 });
    const { port } = server.server.address() as AddressInfo;
    const send = () => {
      const socket = connect(port, "127.0.0.1");
      const status = new Promise<string>((resolve) => socket.once("data", (data) => resolve(data.toString().split("\r\n")[0] ?? "")));
      socket.write(`POST ${IMPORT} HTTP/1.1\r\nHost: x\r\nAuthorization: ${asUser("one").authorization}\r\nContent-Type: application/pdf\r\nContent-Length: ${PDF.length}\r\n\r\n`);
      socket.write(PDF);
      return { socket, status };
    };
    const first = send();
    await expect.poll(() => reading).toBe(1);
    await new Promise<void>((resolve) => first.socket.once("close", () => resolve()).destroy());
    await new Promise((resolve) => setTimeout(resolve, 100));

    const second = send();
    expect(await second.status).toBe("HTTP/1.1 429 Too Many Requests");
    expect(reading).toBe(1);
    second.socket.destroy();

    release();
    // Done with the file: the place is free again.
    await expect.poll(async () => (await importing(server, PDF, asUser("one"))).statusCode, { interval: 100 }).toBe(200);
    await server.close();
  });

  it("takes only so many imports a minute from one address, whoever sends them", async () => {
    const { server } = await createTestServer({ cv: cvWith({}) });
    const from = (user: number, remoteAddress: string) =>
      server.inject({ method: "POST", url: IMPORT, headers: { ...asUser(`sender-${user}`), "content-type": "application/pdf" }, payload: PDF, remoteAddress });
    for (let sent = 0; sent < IMPORT_LIMIT_PER_MINUTE; sent += 1) expect((await from(sent, "10.9.0.1")).statusCode).toBe(200);

    const refused = await from(99, "10.9.0.1");
    expect(refused.statusCode).toBe(429);
    expect(codeOf(refused)).toBe("RATE_LIMITED");
    expect(refused.json().error.details.retryAfterSeconds).toBeGreaterThan(0);
    // Another address, and another route from the same address, are not held back.
    expect((await from(100, "10.9.0.2")).statusCode).toBe(200);
    expect((await server.inject({ url: CV, headers: asUser("sender-1"), remoteAddress: "10.9.0.1" })).statusCode).toBe(404);
    await server.close();
  });

  it("holds only so many files at once, and gives each place back however its request ends", async () => {
    let release: () => void = () => undefined;
    const held = new Promise<void>((resolve) => {
      release = resolve;
    });
    let reading = 0;
    const slow: CvExtractor = {
      async extract() {
        reading += 1;
        await held;
        return CV_TEXT;
      }
    };
    const { server } = await createTestServer({ cv: cvWith({ extractor: slow }) });
    // Each from its own user and address, so neither of those limits is what answers.
    const from = (user: number, body: Buffer = PDF) =>
      server.inject({ method: "POST", url: IMPORT, headers: { ...asUser(`importer-${user}`), "content-type": "application/pdf" }, payload: body, remoteAddress: `10.7.${user >> 8}.${user & 255}` });
    const waiting = Array.from({ length: IMPORTS_AT_ONCE }, (_, index) => from(index));
    await expect.poll(() => reading).toBe(IMPORTS_AT_ONCE);

    const refused = await from(100);
    expect(refused.statusCode).toBe(503);
    expect(codeOf(refused)).toBe("UNAVAILABLE");
    expect(reading).toBe(IMPORTS_AT_ONCE);

    release();
    expect((await Promise.all(waiting)).map((response) => response.statusCode)).toEqual(Array(IMPORTS_AT_ONCE).fill(200));
    // Refused, failed and successful requests all gave their place back.
    for (let round = 0; round < IMPORTS_AT_ONCE + 1; round += 1) {
      expect((await from(200 + round, Buffer.from("not a pdf"))).statusCode).toBe(415);
      expect((await from(300 + round)).statusCode).toBe(200);
    }
    await server.close();
  });
});

describe("the CV routes, with real PostgreSQL and the app role", () => {
  let database: TestDatabase;
  let pool: pg.Pool;
  let server: FastifyInstance;

  const serverWith = (cv: ServerDeps["cv"]) =>
    createServer({ config: testConfig, pool, auth: createRealAuth(pool), preferences: createPgPreferencesRepository(pool), feed: createPgFeedReader(pool), devices: createPgDeviceRepository(pool), tracker: createPgTrackerRepository(pool), cv, matchSoon: async () => undefined });

  beforeAll(async () => {
    database = await withTestDatabase();
    await migrateUp(database.ownerUrl);
    pool = createPool(database.appUrl, () => undefined);
    server = await serverWith(testCv(pool));
  });
  afterAll(async () => {
    await server.close();
    await pool.end();
    await database.drop();
  });

  const bearer = (accessToken: string) => ({ authorization: `Bearer ${accessToken}` });
  let guests = 0;
  // Each guest from its own address, under the per-IP guest limit.
  const newGuest = async () =>
    GuestResponseDtoSchema.parse((await server.inject({ method: "POST", url: "/api/v1/auth/guest", remoteAddress: `10.0.${++guests >> 8}.${guests & 255}` })).json());
  const sso = (subject: string, guestRefreshToken?: string) =>
    server.inject({ method: "POST", url: "/api/v1/auth/sso", payload: { idToken: `id-${subject}`, ...(guestRefreshToken ? { guestRefreshToken } : {}) } });
  const signIn = async (subject: string, guestRefreshToken?: string) => SsoResponseDtoSchema.parse((await sso(subject, guestRefreshToken)).json());
  const get = (accessToken: string, target = server) => target.inject({ url: CV, headers: bearer(accessToken) });
  const put = (accessToken: string, markdown: string) => server.inject({ method: "PUT", url: CV, headers: bearer(accessToken), payload: { markdown } });
  const saved = async (accessToken: string, markdown: string) => {
    const response = await put(accessToken, markdown);
    expect(response.statusCode, response.body).toBe(200);
    return CvDtoSchema.parse(response.json());
  };
  const rowOf = async (userId: string) =>
    (await pool.query<{ wrapped_key: Buffer; nonce: Buffer; ciphertext: Buffer }>("select wrapped_key, nonce, ciphertext from cvs where user_id = $1", [userId])).rows[0];

  it("answers 404 before the first save, then what was saved, and a later save replaces it", async () => {
    const { tokens } = await newGuest();
    const before = await get(tokens.accessToken);
    expect(before.statusCode).toBe(404);
    expect(codeOf(before)).toBe("NOT_FOUND");

    const first = await saved(tokens.accessToken, `  ${CV_TEXT}\n\n`);
    expect(first.markdown).toBe(CV_TEXT);
    expect(CvDtoSchema.parse((await get(tokens.accessToken)).json())).toEqual(first);

    const second = await saved(tokens.accessToken, "# Sample Person\n\nNow a ward manager.");
    // Not "later": two saves can share a millisecond. The line after proves the replacement.
    expect(Date.parse(second.updatedAt)).toBeGreaterThanOrEqual(Date.parse(first.updatedAt));
    expect(CvDtoSchema.parse((await get(tokens.accessToken)).json())).toEqual(second);
    expect((await pool.query("select count(*)::int as n from cvs")).rows[0].n).toBeGreaterThanOrEqual(1);
  });

  it("answers the text as it was stored, also when the client sent half of a character", async () => {
    const { tokens } = await newGuest();
    // A lone surrogate, which UTF-8 cannot hold.
    const response = await server.inject({ method: "PUT", url: CV, headers: { ...bearer(tokens.accessToken), "content-type": "application/json" }, payload: '{"markdown":"a\\ud83d"}' });
    expect(response.statusCode).toBe(200);
    expect((await get(tokens.accessToken)).json().markdown).toBe(response.json().markdown);
  });

  it("gives an import's place back when the client leaves while its token is being checked", async () => {
    const listening = await serverWith({ keys: testKeys, store: noStore, extractor: extracting(CV_TEXT) });
    await listening.listen({ host: "127.0.0.1", port: 0 });
    const { port } = listening.server.address() as AddressInfo;
    const { tokens } = await newGuest();
    // As many as there are places: were they kept, the next import would find none, whoever sent it.
    for (let left = 0; left < IMPORTS_AT_ONCE; left += 1) {
      await new Promise<void>((done) => {
        const socket = connect(port, "127.0.0.1", () => {
          // The head only, then gone at once: the token check, a database query, is still running.
          socket.write(`POST ${IMPORT} HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer ${tokens.accessToken}\r\nContent-Type: application/pdf\r\nContent-Length: 1000\r\n\r\n`, () => socket.destroy());
        });
        socket.on("close", () => done());
      });
    }
    await new Promise((resolve) => setTimeout(resolve, 500));
    const after = await fetch(`http://127.0.0.1:${port}${IMPORT}`, { method: "POST", headers: { ...bearer(tokens.accessToken), "content-type": "application/pdf" }, body: PDF });
    await listening.close();
    expect(after.status).toBe(200);
  });

  it("keeps each user's CV to that user: another user reads and changes only their own", async () => {
    const [a, b] = [await signIn("cv-user-a"), await signIn("cv-user-b")];
    await saved(a.tokens.accessToken, `${CV_TEXT}\n\nUser A`);
    expect((await get(b.tokens.accessToken)).statusCode).toBe(404);

    await saved(b.tokens.accessToken, "# Another Person\n\nUser B");
    expect(CvDtoSchema.parse((await get(a.tokens.accessToken)).json()).markdown).toBe(`${CV_TEXT}\n\nUser A`);
    expect(CvDtoSchema.parse((await get(b.tokens.accessToken)).json()).markdown).toBe("# Another Person\n\nUser B");
  });

  it("stores no readable part of the CV, and different bytes each time the same text is saved", async () => {
    const { account, tokens } = await newGuest();
    await saved(tokens.accessToken, CV_TEXT);
    const first = await rowOf(account.userId);
    await saved(tokens.accessToken, CV_TEXT);
    const second = await rowOf(account.userId);

    for (const row of [first, second]) {
      expect(Buffer.concat([row!.wrapped_key, row!.nonce, row!.ciphertext]).includes(Buffer.from(MARKER))).toBe(false);
      expect(row!.ciphertext.length).toBe(Buffer.byteLength(CV_TEXT) + 16);
    }
    expect(first!.wrapped_key.equals(second!.wrapped_key)).toBe(false);
    expect(first!.nonce.equals(second!.nonce)).toBe(false);
    expect(first!.ciphertext.equals(second!.ciphertext)).toBe(false);
    // Nowhere else either: no table took a readable copy.
    const { rows: tables } = await pool.query<{ name: string }>("select table_name as name from information_schema.tables where table_schema = 'public' and table_type = 'BASE TABLE'");
    expect(tables.map(({ name }) => name)).toContain("cvs");
    for (const { name } of tables) {
      expect((await pool.query(`select count(*)::int as n from ${name} t where t::text like $1`, [`%${MARKER}%`])).rows[0].n, name).toBe(0);
    }
  });

  it("does not open a row copied to another user, and says nothing about why", async () => {
    const [victim, thief] = [await newGuest(), await newGuest()];
    await saved(victim.tokens.accessToken, CV_TEXT);
    await saved(thief.tokens.accessToken, "# Thief");
    await pool.query(
      "update cvs set (wrapped_key, nonce, ciphertext) = (select wrapped_key, nonce, ciphertext from cvs where user_id = $1) where user_id = $2",
      [victim.account.userId, thief.account.userId]
    );
    const logged = await createTestServer({ auth: createRealAuth(pool), cv: testCv(pool) });
    const response = await get(thief.tokens.accessToken, logged.server);
    expect(response.statusCode).toBe(503);
    expect(response.body).not.toContain(MARKER);
    expect(logged.logs()).toContain("cv storage failed");
    expect(logged.logs()).not.toContain(MARKER);
    await logged.server.close();
    expect((await get(victim.tokens.accessToken)).statusCode).toBe(200);
  });

  it.each(["wrapped_key", "nonce", "ciphertext"])("does not open a row whose %s was changed by one bit", async (column) => {
    const { account, tokens } = await newGuest();
    await saved(tokens.accessToken, CV_TEXT);
    await pool.query(`update cvs set ${column} = set_bit(${column}, 0, 1 - get_bit(${column}, 0)) where user_id = $1`, [account.userId]);
    const response = await get(tokens.accessToken);
    expect(response.statusCode).toBe(503);
    expect(response.body).not.toContain(MARKER);
    // Saving again makes a whole new row, so the user is not stuck.
    await saved(tokens.accessToken, CV_TEXT);
    expect((await get(tokens.accessToken)).statusCode).toBe(200);
  });

  it("does not open a CV with another key service's key", async () => {
    const { tokens } = await newGuest();
    await saved(tokens.accessToken, CV_TEXT);
    const other = await serverWith({ ...testCv(pool), keys: createLocalKeyManager("dev-only-another-cv-key-0123456789abc") });
    expect((await get(tokens.accessToken, other)).statusCode).toBe(503);
    await other.close();
  });

  describe("when a guest signs in", () => {
    it("moves the guest's CV to a member who has none, readable as the member, and leaves no row behind", async () => {
      const guest = await newGuest();
      const kept = await saved(guest.tokens.accessToken, CV_TEXT);
      const member = await signIn("cv-member-without", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect(CvDtoSchema.parse((await get(member.tokens.accessToken)).json())).toEqual(kept);
      expect(await rowOf(guest.account.userId)).toBeUndefined();
      // Sealed again for the member: the guest's bytes would not open for them.
      expect(await rowOf(member.account.userId)).toBeDefined();
    });

    it("keeps the member's own CV, and still removes the guest's", async () => {
      const first = await signIn("cv-member-with");
      const own = await saved(first.tokens.accessToken, "# Member\n\nThe member's own CV.");
      const guest = await newGuest();
      await saved(guest.tokens.accessToken, CV_TEXT);
      const member = await signIn("cv-member-with", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect(CvDtoSchema.parse((await get(member.tokens.accessToken)).json())).toEqual(own);
      expect(await rowOf(guest.account.userId)).toBeUndefined();
    });

    it("merges a guest with no CV as before", async () => {
      const guest = await newGuest();
      const member = await signIn("cv-member-no-cv", guest.tokens.refreshToken);
      expect(member.guestMerged).toBe(true);
      expect((await get(member.tokens.accessToken)).statusCode).toBe(404);
    });

    it("changes nothing when the guest's CV cannot be opened: the sign-in answers 503 and the guest keeps everything", async () => {
      const guest = await newGuest();
      await saved(guest.tokens.accessToken, CV_TEXT);
      await pool.query("update cvs set nonce = set_bit(nonce, 0, 1 - get_bit(nonce, 0)) where user_id = $1", [guest.account.userId]);
      const response = await sso("cv-member-damaged", guest.tokens.refreshToken);
      expect(response.statusCode).toBe(503);
      expect(await rowOf(guest.account.userId)).toBeDefined();
      expect((await server.inject({ url: "/api/v1/me", headers: bearer(guest.tokens.accessToken) })).statusCode).toBe(200);
    });
  });
});
