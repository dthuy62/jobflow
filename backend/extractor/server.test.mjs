// Run in the image with Compose's limits, so the real pdftotext, users and file system are what is tested:
//   docker run --rm --init --network none --ipc none --read-only --tmpfs /tmp:mode=0711 --cap-drop ALL --cap-add SETUID --cap-add SETGID \
//     --security-opt no-new-privileges:true --pids-limit 64 --ulimit msgqueue=0 \
//     --sysctl kernel.shmmni=0 --sysctl kernel.msgmni=0 --sysctl "kernel.sem=0 0 0 0" -e IN_CONTAINER=1 \
//     -v "$PWD/backend/extractor:/src:ro" jobflow-extractor:dev node --test --test-force-exit /src/server.test.mjs
// `--test-force-exit`: two tests leave a parser running that nothing in the container can end, as they mean to.
// Outside it, `node --test backend/extractor/server.test.mjs` runs everything that needs no pdftotext.
import assert from "node:assert/strict";
import { spawn, spawnSync } from "node:child_process";
import { once } from "node:events";
import { chmod, mkdtemp, readdir, readFile, rm, stat } from "node:fs/promises";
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

/** In the container every test runs as the service does: each file's child as a user of its own, from this one up. */
const FIRST_USER = inContainer ? 20_000 : undefined;
/** A stand-in for pdftotext: Node running `script`, with the file on its stdin. */
const fake = (script) => [process.execPath, "-e", script];
const ECHO = fake("process.stdin.pipe(process.stdout)");

let dir;
let servers = [];
before(async () => {
  dir = await mkdtemp(path.join(os.tmpdir(), "extractor-"));
});
after(async () => {
  for (const server of servers) server.close();
  await rm(dir, { recursive: true, force: true });
});

const nextSocket = () => path.join(dir, `${servers.length}.sock`);
async function start(options = {}) {
  const socket = nextSocket();
  const logged = [];
  const server = createExtractor({ firstUser: FIRST_USER, log: (entry) => logged.push(entry), ...options });
  servers.push(server);
  await new Promise((resolve) => server.listen(socket, resolve));
  return { socket, logged };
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
  it("answers what the child wrote for the file it was sent, and writes the file nowhere", async () => {
    const { socket, logged } = await start({ command: ECHO });
    const answer = await post(socket, Buffer.from("Zebra-Quartz-7731 synthetic"));
    assert.deepEqual(answer, { status: 200, text: "Zebra-Quartz-7731 synthetic" });
    assert.deepEqual((await readdir(dir)).filter((name) => !name.endsWith(".sock")), []);
    assert.equal(logged.length, 1);
    assert.deepEqual({ ...logged[0], ms: 0 }, { outcome: "ok", fileBytes: 27, textBytes: 27, ms: 0 });
    assert.ok(!JSON.stringify(logged).includes("Zebra"));
  });

  it("answers 422 when the child fails, and 503 when it cannot start: that is not the file's fault", async () => {
    const failing = await start({ command: fake('console.log("partial text"); process.exit(3)') });
    assert.deepEqual(await post(failing.socket, Buffer.from("x")), { status: 422, text: "" });
    assert.equal(failing.logged[0].outcome, "crashed");

    const missing = await start({ command: ["/nonexistent/pdftotext"] });
    assert.equal((await post(missing.socket, Buffer.from("x"))).status, 503);
    assert.equal(missing.logged[0].outcome, "not-started");
  });

  it("takes a file its child does not read to the end", async () => {
    const { socket } = await start({ command: fake('process.stdout.write("done")') });
    assert.deepEqual(await post(socket, Buffer.alloc(4 * 1024 * 1024, 0x61)), { status: 200, text: "done" });
  });

  it("stops waiting for a child that runs too long, and answers 422", async () => {
    const { socket, logged } = await start({ command: fake("setInterval(() => {}, 1000)"), timeoutMs: 200 });
    const started = Date.now();
    assert.deepEqual(await post(socket, Buffer.from("x")), { status: 422, text: "" });
    assert.ok(Date.now() - started < 5000);
    assert.deepEqual({ ...logged[0], ms: 0 }, { outcome: "timeout", fileBytes: 1, textBytes: 0, ms: 0 });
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

  it("refuses a file over the limit without running a child", async () => {
    const { socket, logged } = await start({ command: ECHO, maxFileBytes: 1000 });
    const outcome = await post(socket, Buffer.alloc(200_000)).then(({ status }) => status, () => "connection closed");
    assert.notEqual(outcome, 200);
    await new Promise((resolve) => setTimeout(resolve, 100));
    assert.deepEqual(logged.map(({ outcome }) => outcome), ["refused"]);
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
    const { socket } = await start();
    const whole = textPdf(SAMPLE_LINES);
    for (const damaged of [whole.subarray(0, 120), Buffer.from("%PDF-1.7\nnot a pdf at all"), Buffer.concat([Buffer.from("%PDF-1.4\n"), Buffer.alloc(4096, 0xff)])]) {
      const { status, text } = await post(socket, damaged);
      assert.ok(status === 422 || (status === 200 && text.trim() === ""), `got ${status}`);
    }
  });
});

describe("in the container", { skip: inContainer ? false : "only meaningful inside the image" }, () => {
  const sh = (script, ...rest) => ["/bin/sh", "-c", `cat > /dev/null; ${script}`, ...rest];
  /** Processes of any file's user that are still running. A dead one not yet collected does not count. */
  const stillRunning = async () => {
    let count = 0;
    for (const pid of (await readdir("/proc")).filter((name) => /^\d+$/.test(name))) {
      const status = await readFile(`/proc/${pid}/status`, "utf8").catch(() => "");
      if (Number(/^Uid:\s+(\d+)/m.exec(status)?.[1]) >= FIRST_USER && !/^State:\s+Z/m.test(status)) count += 1;
    }
    return count;
  };
  const until = async (check) => {
    for (let tries = 0; tries < 40 && !(await check()); tries += 1) await new Promise((resolve) => setTimeout(resolve, 50));
    return check();
  };

  it("is root with only the right to run a child as another user", async () => {
    assert.equal(process.getuid(), 0);
    // Bits 6 and 7: CAP_SETGID and CAP_SETUID.
    assert.match(await readFile("/proc/self/status", "utf8"), /^CapEff:\s+00000000000000c0$/m);
  });

  it("runs each file's parser as a user of its own, with no capability", async () => {
    const { socket } = await start({ command: sh("id -u; grep CapEff /proc/self/status") });
    const answers = [await post(socket, Buffer.from("a")), await post(socket, Buffer.from("b"))].map(({ text }) => text.split("\n"));
    const users = answers.map(([user]) => Number(user));
    assert.ok(users.every((user) => user >= FIRST_USER), `users ${users}`);
    assert.notEqual(users[0], users[1]);
    for (const [, capabilities] of answers) assert.match(capabilities, /^CapEff:\s+0000000000000000$/);
  });

  it("gives a parser no way to remove or replace the socket, or to signal the server", async () => {
    // Open to all, as /run/extractor is: what stops the child must be that it does not own the directory.
    await chmod(dir, 0o755);
    const socket = nextSocket();
    await start({ command: sh('rm -f "$0"; mv "$0" "$0.moved"; touch "$0.new"; kill -9 "$1"; echo tried', socket, String(process.pid)) });
    assert.deepEqual(await post(socket, Buffer.from("x")), { status: 200, text: "tried\n" });
    assert.equal((await post(socket, Buffer.from("x"))).status, 200);
    assert.deepEqual((await readdir(dir)).filter((name) => !name.endsWith(".sock")), []);
  });

  it("ends what a parser left running, and a parser that ran too long", async () => {
    const leaving = await start({ command: sh("(sleep 30 > /dev/null 2>&1 &); echo left") });
    assert.deepEqual(await post(leaving.socket, Buffer.from("x")), { status: 200, text: "left\n" });
    const slow = await start({ command: sh("sleep 30"), timeoutMs: 200 });
    assert.equal((await post(slow.socket, Buffer.from("x"))).status, 422);
    assert.equal(await until(async () => (await stillRunning()) === 0), true);
    assert.deepEqual([...leaving.logged, ...slow.logged].map(({ leftover }) => leftover), [undefined, undefined]);
  });

  it("has nowhere to leave anything for the next file: no shared memory, no message queue", async () => {
    const { socket } = await start({ command: sh("touch /dev/shm/kept /dev/mqueue/kept /tmp/kept /run/extractor/kept 2> /dev/null; ls -A /dev/shm /dev/mqueue /tmp /run/extractor 2> /dev/null | grep -c kept; true") });
    assert.equal((await post(socket, Buffer.from("x"))).text.trim(), "0");
    // System V shared memory, queues and semaphores live in the kernel, not in a file.
    const sysv = await start({ command: sh("ipcmk -M 4096; ipcmk -Q; ipcmk -S 1; ipcs | grep -c '^0x'; true") });
    assert.equal((await post(sysv.socket, Buffer.from("x"))).text.trim().split("\n").at(-1), "0");
  });

  it("ends a parser that started as many processes as the container may hold, and reads the next file", async () => {
    const spawner = 'setInterval(() => { try { require("child_process").spawn("/bin/sleep", ["1000"], { stdio: "ignore" }).on("error", () => undefined); } catch {} }, 2)';
    const bomb = await start({ command: [process.execPath, "-e", spawner], timeoutMs: 1000 });
    assert.equal((await post(bomb.socket, Buffer.from("x"))).status, 422);
    assert.equal(bomb.logged[0].leftover, undefined);
    assert.equal((await post(bomb.socket, textPdf(SAMPLE_LINES))).status, 422, "the fake is not pdftotext; what counts is that it started");
    assert.notEqual(bomb.logged[1].outcome, "not-started");
  });

  describe("started as the service is", () => {
    const main = new URL("./main.mjs", import.meta.url).pathname;
    /** What a client running as `user` gets when it connects to `socket`. */
    const connectAs = (user, socket) =>
      spawnSync(process.execPath, ["-e", 'require("net").connect(process.argv[1]).on("connect", () => { console.log("connected"); process.exit(); }).on("error", (error) => { console.log(error.code); process.exit(); })', socket], { uid: user, gid: user }).stdout.toString().trim();

    it("lets the API's group connect to its socket, and no parser", async () => {
      await chmod(dir, 0o755);
      const socket = path.join(dir, "main.sock");
      const service = spawn(process.execPath, [main], { env: { EXTRACTOR_SOCKET: socket }, stdio: ["ignore", "pipe", "inherit"] });
      try {
        const [line] = await once(service.stdout, "data");
        assert.match(line.toString(), /"msg":"listening"/);
        const { mode, uid, gid } = await stat(socket);
        assert.deepEqual([(mode & 0o777).toString(8), uid, gid], ["660", 0, 1000]);
        assert.equal(connectAs(1000, socket), "connected");
        assert.equal(connectAs(FIRST_USER + 7, socket), "EACCES");
        assert.equal((await post(socket, textPdf(SAMPLE_LINES))).status, 200);
      } finally {
        service.kill("SIGKILL");
      }
    });

    it("does not start as anyone but root", () => {
      const service = spawnSync(process.execPath, [main], { env: { EXTRACTOR_SOCKET: path.join(dir, "refused.sock") }, uid: 1000, gid: 1000 });
      assert.equal(service.status, 1);
      assert.match(service.stdout.toString(), /not started/);
    });
  });

  // Last among the tests that start a parser: what these leave running stays until the container stops, which is the point.
  it("does not take the guard's word for it: a process still running after a guard that ended well is a leftover", async () => {
    let leftovers = 0;
    // A guard that ends as if all went well and killed nothing, as one whose memory the parser rewrote would.
    const lied = await start({ firstUser: FIRST_USER + 2000, guard: sh("read line"), command: sh("sleep 1000 > /dev/null 2>&1 & echo done"), onLeftover: () => (leftovers += 1) });
    assert.equal((await post(lied.socket, Buffer.from("x"))).status, 200);
    assert.deepEqual([lied.logged[0].leftover, leftovers], [true, 1]);
    // And a guard that was killed after its work was done is not one: nothing of that user is left.
    const honest = await start({ firstUser: FIRST_USER + 2001, guard: sh("read line; kill -9 -1; kill -9 $$"), command: sh("sleep 1000 > /dev/null 2>&1 & echo done") });
    assert.equal((await post(honest.socket, Buffer.from("x"))).status, 200);
    assert.equal(honest.logged[0].leftover, undefined);
  });

  for (const [index, [how, signal, outcome]] of [["stops", "STOP", "timeout"], ["kills", "KILL", "crashed"]].entries()) {
    it(`answers, says so and goes on when a parser ${how} the guard that should end it`, async () => {
      let leftovers = 0;
      // A user of its own: what it leaves running would stop anything started later as the same user.
      const hostile = await start({ firstUser: FIRST_USER + 1000 + index, command: sh(`(while :; do kill -${signal} -1; done) > /dev/null 2>&1 & sleep 30`), timeoutMs: 200, onLeftover: () => (leftovers += 1) });
      const started = Date.now();
      assert.equal((await post(hostile.socket, Buffer.from("x"))).status, 422);
      assert.ok(Date.now() - started < 5000, "the server must not wait on a process the parser can stop");
      assert.deepEqual([hostile.logged[0].outcome, hostile.logged[0].leftover, leftovers], [outcome, true, 1]);
      // The server itself is unharmed: the next file, as another user, is read as usual.
      const next = await start();
      assert.equal((await post(next.socket, textPdf(SAMPLE_LINES))).status, 200);
    });
  }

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
