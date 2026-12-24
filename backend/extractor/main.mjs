import { chmodSync, readFileSync, rmSync } from "node:fs";
import { createExtractor } from "./server.mjs";

const socket = process.env.EXTRACTOR_SOCKET ?? "/run/extractor/extractor.sock";
/** Each file's parser runs as a user of its own, from this id up. No user in the image is near it. */
const FIRST_PARSER_USER = 20_000;
/** The group the API runs as: `node` in backend/Dockerfile. Only it may connect. */
const API_GROUP = 1000;
/** CAP_SETGID and CAP_SETUID, and no other. */
const CAPABILITIES = "00000000000000c0";
const print = (entry) => console.log(JSON.stringify({ time: new Date().toISOString(), ...entry }));

// Root, so that each file's parser can run as a user of its own, with no right over this process, the socket or
// another file's parser. Root with exactly the two capabilities that takes: started with more, as a container is
// by default, this would be a root server that can do far more than it needs, so it does not start.
const capabilities = /^CapEff:\s+(\w+)$/m.exec(readFileSync("/proc/self/status", "utf8"))?.[1];
if (process.getuid() !== 0 || capabilities !== CAPABILITIES) {
  print({ msg: "not started: this must run as root with the capabilities SETUID and SETGID only, as compose.yaml sets them", user: process.getuid(), capabilities });
  process.exit(1);
}
// The socket's volume outlives the container, and a socket left by the last run would refuse this one.
rmSync(socket, { force: true });
const server = createExtractor({
  firstUser: FIRST_PARSER_USER,
  log: (entry) => print({ msg: "extract", ...entry }),
  onLeftover: () => {
    // The answer is on its way. A new container starts with no processes, which nothing in here can arrange.
    print({ msg: "stopping: a parser's processes could not be ended" });
    setTimeout(() => process.exit(1), 250);
  }
});
// The socket gets the group this process has when it is made. A parser has no group, so it cannot connect and send
// the server a file of its own.
process.setegid(API_GROUP);
server.listen(socket, () => {
  process.setegid(0);
  chmodSync(socket, 0o660);
  print({ msg: "listening" });
});

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.once(signal, () => {
    server.close(() => process.exit(0));
    server.closeAllConnections();
  });
}
