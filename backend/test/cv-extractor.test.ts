import { mkdtemp, rm } from "node:fs/promises";
import type { Server } from "node:http";
import os from "node:os";
import path from "node:path";
import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { createSocketCvExtractor, missingCvExtractor } from "../src/adapters/socket-cv-extractor.js";
import { CvUnreadableError, ExtractorUnavailableError } from "../src/core/cv.js";
// @ts-expect-error Plain JavaScript with no types, so the extractor's image needs no build step.
import { createExtractor } from "../extractor/server.mjs";

/** The real extractor server, with Node standing in for pdftotext: `script` gets the file's path as its first argument. */
const fake = (script: string) => [process.execPath, "-e", script];
const ECHO = fake('process.stdout.write(require("fs").readFileSync(process.argv[1]))');

describe("the API's side of the extractor's socket", () => {
  let dir: string;
  const servers: Server[] = [];

  beforeAll(async () => {
    dir = await mkdtemp(path.join(os.tmpdir(), "cv-extractor-"));
  });
  afterAll(async () => {
    for (const server of servers) server.close();
    await rm(dir, { recursive: true, force: true });
  });

  const start = async (options: Record<string, unknown>) => {
    const socket = path.join(dir, `${servers.length}.sock`);
    const server: Server = createExtractor({ workDir: dir, ...options });
    servers.push(server);
    await new Promise<void>((resolve) => server.listen(socket, resolve));
    return socket;
  };

  it("sends the file and gets its text back, bytes and Vietnamese intact", async () => {
    const extractor = createSocketCvExtractor(await start({ command: ECHO }));
    const text = "Y tá, Bệnh viện Mẫu, 2020 đến nay.\n".repeat(2000);
    await expect(extractor.extract(Buffer.from(text))).resolves.toBe(text);
  });

  it("says the file is unreadable when the child fails", async () => {
    const extractor = createSocketCvExtractor(await start({ command: fake("process.exit(1)") }));
    await expect(extractor.extract(Buffer.from("x"))).rejects.toBeInstanceOf(CvUnreadableError);
  });

  it("says try again later when the extractor is busy", async () => {
    const extractor = createSocketCvExtractor(await start({ command: fake('setTimeout(() => process.stdout.write("done"), 500)'), atOnce: 1 }));
    const first = extractor.extract(Buffer.from("a"));
    await new Promise((resolve) => setTimeout(resolve, 150));
    await expect(extractor.extract(Buffer.from("b"))).rejects.toMatchObject({ name: "ExtractorUnavailableError", code: "BUSY" });
    await expect(first).resolves.toBe("done");
  });

  it("says try again later when there is no socket, or none is configured", async () => {
    await expect(createSocketCvExtractor(path.join(dir, "absent.sock")).extract(Buffer.from("x"))).rejects.toMatchObject({ code: "ENOENT" });
    await expect(missingCvExtractor.extract(Buffer.from("x"))).rejects.toBeInstanceOf(ExtractorUnavailableError);
  });

  it("does not wait for ever for an answer", async () => {
    const socket = await start({ command: fake("setInterval(() => {}, 1000)"), timeoutMs: 3000 });
    const started = Date.now();
    await expect(createSocketCvExtractor(socket, 200).extract(Buffer.from("x"))).rejects.toThrow(/NO_ANSWER_IN_TIME/);
    expect(Date.now() - started).toBeLessThan(2000);
  });

  it("refuses an answer far longer than a CV, which only a broken or taken-over extractor would send", async () => {
    const socket = await start({ command: fake('for (let sent = 0; sent < 80; sent += 1) process.stdout.write("x".repeat(65536))'), maxTextBytes: 64 * 1024 * 1024 });
    await expect(createSocketCvExtractor(socket).extract(Buffer.from("x"))).rejects.toThrow(/ANSWER_TOO_LONG/);
  });
});
