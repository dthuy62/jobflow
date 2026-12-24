// Reads the text of a PDF. It runs in a container with no network and no secrets, because a PDF parser is the part
// of the product most likely to be exploited by a file. Plain JavaScript with no npm packages, on purpose: the image
// holds Node, poppler and these two files, and nothing to install or audit.
import { spawn } from "node:child_process";
import { createServer } from "node:http";

export const DEFAULTS = {
  // The file arrives on stdin and the text leaves on stdout (the two "-"), so no file is ever on disk where another
  // file's parser could open it. Reading order, not -layout: columns kept side by side make a CV unreadable as text.
  // No page breaks in the output.
  command: ["pdftotext", "-enc", "UTF-8", "-nopgbrk", "-", "-"],
  maxFileBytes: 5 * 1024 * 1024,
  maxTextBytes: 2_000_000,
  // A CV's text takes well under a second. More time would only let a file built to be slow hold a place for longer.
  timeoutMs: 3_000,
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

const ENV = { PATH: "/usr/bin:/bin" };
/** How long the guard gets to end a file's processes. It needs milliseconds. */
const GUARD_MS = 1000;
/**
 * A file's user is `firstUser` plus a number below this, so ids are reused after this many files. That is safe: by
 * then every process of the earlier file was seen to end, or the server stopped. The ids stay under 65536, which is
 * all that a host with a user namespace maps into a container.
 */
const USERS = 40_000;

/**
 * The guard: a process of the file's user that waits, and ends every process of that user when its input closes.
 * The signal has to come from that user, because this server has no right to signal one: it keeps only the two
 * capabilities that let it start a child as someone else. The guard is started before the parser, while nothing else
 * runs as that user. Started afterwards, a parser taken over by its file could stop it half way through starting,
 * and Node waits for a start to finish: the whole server would hang.
 * `end()` answers whether the guard ran to its end. A parser can still kill or stop a running guard, so "no" means
 * something of that user may be left.
 */
function startGuard(user) {
  let guard;
  try {
    guard = spawn("/bin/sh", ["-c", "read line; kill -9 -1"], { stdio: ["pipe", "ignore", "ignore"], env: ENV, uid: user, gid: user });
  } catch {
    return undefined;
  }
  guard.stdin?.on("error", () => undefined);
  const ended = new Promise((resolve) => {
    guard.on("error", () => resolve(false));
    // An exit status means it ran to its end. A signal means a process of that user killed it first.
    guard.on("close", (code) => resolve(code !== null));
  });
  // No process id: it did not start.
  if (guard.pid === undefined) return undefined;
  return {
    async end() {
      guard.stdin?.end();
      let timer;
      const late = new Promise((resolve) => {
        timer = setTimeout(() => resolve(false), GUARD_MS);
      });
      const done = await Promise.race([ended, late]);
      clearTimeout(timer);
      return done;
    }
  };
}

/**
 * One child per file, and this server never parses a file itself. With `user`, the child runs as that user, which
 * owns nothing: it cannot touch this process, the socket or another file's child, and the guard ends all it started.
 * So an exploited parser sees one file, its own. stderr is dropped: it can quote the file.
 */
async function run(command, pdf, { maxTextBytes, timeoutMs, user }) {
  const guard = user === undefined ? undefined : startGuard(user);
  if (user !== undefined && !guard) return { outcome: "not-started" };
  let child;
  let timer;
  const result = await new Promise((resolve) => {
    try {
      child = spawn(command[0], command.slice(1), { stdio: ["pipe", "pipe", "ignore"], env: ENV, ...(user === undefined ? {} : { uid: user, gid: user }) });
    } catch {
      return resolve({ outcome: "not-started" });
    }
    const chunks = [];
    let bytes = 0;
    timer = setTimeout(() => resolve({ outcome: "timeout" }), timeoutMs);
    child.stdout?.on("data", (chunk) => {
      bytes += chunk.length;
      if (bytes > maxTextBytes) resolve({ outcome: "too-long" });
      else chunks.push(chunk);
    });
    // The command could not start. "close" may not follow.
    child.on("error", () => resolve({ outcome: "not-started" }));
    child.on("close", (code) => resolve(code === 0 ? { outcome: "ok", text: Buffer.concat(chunks) } : { outcome: "crashed" }));
    // A child may end without reading all of the file.
    child.stdin?.on("error", () => undefined);
    child.stdin?.end(pdf);
  });
  clearTimeout(timer);
  child?.stdout?.destroy();
  // Whatever the outcome: a child that is still running, and anything it left behind, ends here.
  if (!guard) child?.kill("SIGKILL");
  else if (!(await guard.end())) return { ...result, leftover: true };
  return result;
}

/**
 * `POST /extract` with the file as the body. 200 with the text; 422 when no text could be read (the child failed, ran
 * too long or wrote too much); 503 when `atOnce` files are already being read or the child could not start.
 * `firstUser` is a user id: each file's child runs as the next one from it, and without it as this process's user,
 * which is for tests outside the container. `log` gets outcomes and sizes only. `onLeftover` is called after the
 * answer when a file's processes could not be ended: only stopping the container ends them, which is the caller's to do.
 */
export function createExtractor({ firstUser, log = () => undefined, onLeftover = () => undefined, ...options } = {}) {
  const { command, maxFileBytes, maxTextBytes, timeoutMs, atOnce } = { ...DEFAULTS, ...options };
  let reading = 0;
  let files = 0;

  async function extract(request) {
    const body = await readBody(request, maxFileBytes);
    const user = firstUser === undefined ? undefined : firstUser + (files++ % USERS);
    return { fileBytes: body.length, ...(await run(command, body, { maxTextBytes, timeoutMs, user })) };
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
        ({ outcome, fileBytes, text, leftover }) => {
          // `leftover`: a process of that file's user could not be ended. It sees no other file, but it uses the
          // container's time, memory and process limit until the container stops.
          log({ outcome, fileBytes, textBytes: text?.length ?? 0, ms: Date.now() - started, ...(leftover ? { leftover } : {}) });
          answer(outcome === "ok" ? 200 : outcome === "not-started" ? 503 : 422, text);
          if (leftover) onLeftover();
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
