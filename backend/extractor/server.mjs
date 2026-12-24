// Reads the text of a PDF. It runs in a container with no network and no secrets, because a PDF parser is the part
// of the product most likely to be exploited by a file. Plain JavaScript with no npm packages, on purpose: the image
// holds Node, poppler and these two files, and nothing to install or audit.
import { spawn } from "node:child_process";
import { randomBytes } from "node:crypto";
import { rm, writeFile } from "node:fs/promises";
import { createServer } from "node:http";
import path from "node:path";

export const DEFAULTS = {
  // Reading order, not -layout: columns kept side by side make a CV unreadable as text. No page breaks in the output.
  command: ["pdftotext", "-enc", "UTF-8", "-nopgbrk"],
  maxFileBytes: 5 * 1024 * 1024,
  maxTextBytes: 2_000_000,
  timeoutMs: 10_000,
  atOnce: 2
};

/** The request's bytes, or a rejection when they pass the limit or the client leaves. */
function readBody(request, limit) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let bytes = 0;
    request.on("data", (chunk) => {
      bytes += chunk.length;
      if (bytes > limit) {
        reject(new Error("too large"));
        request.destroy();
      } else chunks.push(chunk);
    });
    request.on("end", () => resolve(Buffer.concat(chunks)));
    request.on("error", reject);
    // After "end" this does nothing. Without it, a client that left mid-upload would hold its place for ever.
    request.on("close", () => reject(new Error("closed")));
  });
}

/**
 * One child per file. This server never parses a file itself, so an exploited parser dies with its child and is not
 * a process that sees the next user's file. stderr is dropped: it can quote the file.
 */
function run(command, file, { maxTextBytes, timeoutMs }) {
  return new Promise((resolve) => {
    const child = spawn(command[0], [...command.slice(1), file, "-"], { stdio: ["ignore", "pipe", "ignore"], env: { PATH: "/usr/bin:/bin" } });
    const chunks = [];
    let bytes = 0;
    let stopped;
    const stop = (why) => {
      stopped ??= why;
      child.kill("SIGKILL");
    };
    const timer = setTimeout(() => stop("timeout"), timeoutMs);
    const done = (result) => {
      clearTimeout(timer);
      resolve(result);
    };
    child.stdout.on("data", (chunk) => {
      bytes += chunk.length;
      if (bytes > maxTextBytes) stop("too-long");
      else chunks.push(chunk);
    });
    // The command could not start. "close" may not follow.
    child.on("error", () => done({ outcome: "crashed" }));
    child.on("close", (code) => done(stopped ? { outcome: stopped } : code === 0 ? { outcome: "ok", text: Buffer.concat(chunks) } : { outcome: "crashed" }));
  });
}

/**
 * `POST /extract` with the file as the body. 200 with the text; 422 when no text could be read (the child failed, ran
 * too long or wrote too much); 503 when `atOnce` files are already being read. `log` gets outcomes and sizes only.
 */
export function createExtractor({ workDir, log = () => undefined, ...options }) {
  const { command, maxFileBytes, maxTextBytes, timeoutMs, atOnce } = { ...DEFAULTS, ...options };
  let reading = 0;

  async function extract(request) {
    const file = path.join(workDir, randomBytes(16).toString("hex"));
    try {
      const body = await readBody(request, maxFileBytes);
      await writeFile(file, body, { mode: 0o600 });
      return { fileBytes: body.length, ...(await run(command, file, { maxTextBytes, timeoutMs })) };
    } finally {
      await rm(file, { force: true });
    }
  }

  return createServer((request, response) => {
    const answer = (status, body = "") => {
      if (response.destroyed) return;
      response.writeHead(status, { "content-type": "text/plain; charset=utf-8", "content-length": body.length, connection: "close" });
      response.end(body);
    };
    if (request.method !== "POST" || request.url !== "/extract") return answer(404);
    // Refused at once, not queued: the caller tells the user to try again.
    if (reading >= atOnce) return answer(503);
    reading += 1;
    const started = Date.now();
    extract(request)
      .then(
        ({ outcome, fileBytes, text }) => {
          log({ outcome, fileBytes, textBytes: text?.length ?? 0, ms: Date.now() - started });
          answer(outcome === "ok" ? 200 : 422, text);
        },
        (error) => {
          log({ outcome: "refused", reason: error.message });
          answer(400);
        }
      )
      .finally(() => {
        reading -= 1;
      });
  });
}
