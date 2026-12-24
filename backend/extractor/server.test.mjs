// Run in the image, so the real pdftotext, user and file system are what is tested:
//   docker run --rm --network none --read-only --tmpfs /tmp -e IN_CONTAINER=1 \
//     -v "$PWD/backend/extractor:/src:ro" jobflow-extractor:dev node --test /src/server.test.mjs
// Outside it, `node --test backend/extractor/server.test.mjs` runs everything that needs no pdftotext.
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtemp, readdir, rm } from "node:fs/promises";
import { request } from "node:http";
import { connect } from "node:net";
import os from "node:os";
import path from "node:path";
import { after, before, describe, it } from "node:test";
import { createExtractor } from "./server.mjs";
import { SAMPLE_LINES, textPdf } from "./test-pdf.mjs";

const inContainer = process.env.IN_CONTAINER === "1";
const hasPdftotext = spawnSync("pdftotext", ["-v"]).error === undefined;
if (inContainer) assert.ok(hasPdftotext, "The image must hold pdftotext.");

/** A stand-in for pdftotext: Node running `script`, with the file's path as its first argument. */
const fake = (script) => [process.execPath, "-e", script];
const ECHO = fake('process.stdout.write(require("fs").readFileSync(process.argv[1]))');

let dir;
let servers = [];
before(async () => {
  dir = await mkdtemp(path.join(os.tmpdir(), "extractor-"));
});
after(async () => {
  for (const server of servers) server.close();
  await rm(dir, { recursive: true, force: true });
});

async function start(options = {}) {
  const socket = path.join(dir, `${servers.length}.sock`);
  const workDir = await mkdtemp(path.join(dir, "work-"));
  const logged = [];
  const server = createExtractor({ workDir, log: (entry) => logged.push(entry), ...options });
  servers.push(server);
  await new Promise((resolve) => server.listen(socket, resolve));
  return { socket, workDir, logged };
}

function post(socket, body, { url = "/extract", method = "POST" } = {}) {
  return new Promise((resolve, reject) => {
    const call = request({ socketPath: socket, method, path: url, headers: { "content-length": body.length } }, (answer) => {
      const chunks = [];
      answer.on("data", (chunk) => chunks.push(chunk));
      answer.on("end", () => resolve({ status: answer.statusCode, text: Buffer.concat(chunks).toString("utf8") }));
    });
    call.on("error", reject);
    call.end(body);
  });
}

describe("the extractor", () => {
  it("answers what the child wrote for the file it was sent, and leaves no file behind", async () => {
    const { socket, workDir, logged } = await start({ command: ECHO });
    const answer = await post(socket, Buffer.from("Zebra-Quartz-7731 synthetic"));
    assert.deepEqual(answer, { status: 200, text: "Zebra-Quartz-7731 synthetic" });
    assert.deepEqual(await readdir(workDir), []);
    assert.equal(logged.length, 1);
    assert.deepEqual({ ...logged[0], ms: 0 }, { outcome: "ok", fileBytes: 27, textBytes: 27, ms: 0 });
    assert.ok(!JSON.stringify(logged).includes("Zebra"));
  });

  it("answers 422 when the child fails, and for a command that does not exist", async () => {
    const failing = await start({ command: fake('console.log("partial text"); process.exit(3)') });
    assert.deepEqual(await post(failing.socket, Buffer.from("x")), { status: 422, text: "" });
    assert.equal(failing.logged[0].outcome, "crashed");
    assert.deepEqual(await readdir(failing.workDir), []);

    const missing = await start({ command: ["/nonexistent/pdftotext"] });
    assert.equal((await post(missing.socket, Buffer.from("x"))).status, 422);
  });

  it("kills a child that runs too long, answers 422 and leaves no file behind", async () => {
    const { socket, workDir, logged } = await start({ command: fake("setInterval(() => {}, 1000)"), timeoutMs: 200 });
    const started = Date.now();
    assert.deepEqual(await post(socket, Buffer.from("x")), { status: 422, text: "" });
    assert.ok(Date.now() - started < 5000);
    assert.equal(logged[0].outcome, "timeout");
    assert.deepEqual(await readdir(workDir), []);
  });

  it("stops a child that writes more than a CV could hold, and answers 422", async () => {
    const { socket, logged } = await start({ command: fake('for (;;) process.stdout.write("x".repeat(65536))'), maxTextBytes: 100_000 });
    assert.deepEqual(await post(socket, Buffer.from("x")), { status: 422, text: "" });
    assert.equal(logged[0].outcome, "too-long");
  });

  it("reads two files at once and refuses a third with 503, then takes one again", async () => {
    const { socket } = await start({ command: fake('setTimeout(() => process.stdout.write("done"), 600)') });
    const first = post(socket, Buffer.from("a"));
    const second = post(socket, Buffer.from("b"));
    await new Promise((resolve) => setTimeout(resolve, 200));
    assert.equal((await post(socket, Buffer.from("c"))).status, 503);
    assert.deepEqual((await Promise.all([first, second])).map(({ status }) => status), [200, 200]);
    assert.equal((await post(socket, Buffer.from("d"))).status, 200);
  });

  it("refuses a file over the limit without running a child, and keeps none of it", async () => {
    const { socket, workDir, logged } = await start({ command: ECHO, maxFileBytes: 1000 });
    const outcome = await post(socket, Buffer.alloc(200_000)).then(({ status }) => status, () => "connection closed");
    assert.notEqual(outcome, 200);
    await new Promise((resolve) => setTimeout(resolve, 100));
    assert.deepEqual(logged.map(({ outcome }) => outcome), ["refused"]);
    assert.deepEqual(await readdir(workDir), []);
    assert.equal((await post(socket, Buffer.from("small"))).status, 200);
  });

  it("gives its place back when the client leaves in the middle of a file", async () => {
    const { socket } = await start({ command: ECHO, atOnce: 1 });
    await new Promise((resolve) => {
      const call = request({ socketPath: socket, method: "POST", path: "/extract", headers: { "content-length": 1000 } });
      call.on("error", () => undefined);
      call.write("only the start", () => {
        call.destroy();
        resolve();
      });
    });
    await new Promise((resolve) => setTimeout(resolve, 200));
    assert.equal((await post(socket, Buffer.from("next"))).status, 200);
  });

  it("answers 404 for anything but POST /extract", async () => {
    const { socket } = await start({ command: ECHO });
    assert.equal((await post(socket, Buffer.from("x"), { url: "/" })).status, 404);
    assert.equal((await post(socket, Buffer.alloc(0), { method: "GET" })).status, 404);
  });

  it("gives the child none of its own environment", async () => {
    process.env.EXTRACTOR_TEST_SECRET = "not-for-the-child";
    const { socket } = await start({ command: fake("process.stdout.write(JSON.stringify(process.env))") });
    const { text } = await post(socket, Buffer.from("x"));
    delete process.env.EXTRACTOR_TEST_SECRET;
    assert.deepEqual(Object.keys(JSON.parse(text)).filter((name) => !name.startsWith("__")), ["PATH"]);
  });
});

describe("with the real pdftotext", { skip: hasPdftotext ? false : "pdftotext is not installed here: run these in the image" }, () => {
  it("reads the text of a PDF, in order", async () => {
    const { socket } = await start();
    const { status, text } = await post(socket, textPdf(SAMPLE_LINES));
    assert.equal(status, 200);
    assert.deepEqual(text.split("\n").filter(Boolean), SAMPLE_LINES);
    assert.ok(!text.includes("\f"));
  });

  it("answers no text for a page that holds none, as a scan does", async () => {
    const { socket } = await start();
    const { status, text } = await post(socket, textPdf([]));
    assert.equal(status, 200);
    assert.equal(text.trim(), "");
  });

  it("answers no text for a cut-off file and for bytes that only start like a PDF", async () => {
    const { socket, workDir } = await start();
    const whole = textPdf(SAMPLE_LINES);
    for (const damaged of [whole.subarray(0, 120), Buffer.from("%PDF-1.7\nnot a pdf at all"), Buffer.concat([Buffer.from("%PDF-1.4\n"), Buffer.alloc(4096, 0xff)])]) {
      const { status, text } = await post(socket, damaged);
      assert.ok(status === 422 || (status === 200 && text.trim() === ""), `got ${status}`);
    }
    assert.deepEqual(await readdir(workDir), []);
  });
});

describe("in the container", { skip: inContainer ? false : "only meaningful inside the image" }, () => {
  it("does not run as root", () => {
    assert.notEqual(process.getuid(), 0);
  });

  it("cannot reach the network", async () => {
    const outcome = await new Promise((resolve) => {
      const socket = connect({ host: "1.1.1.1", port: 443, timeout: 3000 });
      socket.on("connect", () => resolve("connected"));
      socket.on("timeout", () => resolve("no answer"));
      socket.on("error", (error) => resolve(error.code));
    });
    assert.equal(outcome, "ENETUNREACH");
  });
});
