import { chmodSync, rmSync } from "node:fs";
import { createExtractor } from "./server.mjs";

const socket = process.env.EXTRACTOR_SOCKET ?? "/run/extractor/extractor.sock";
/** Far above any user in the image. Each file's parser runs as the next one from here. */
const FIRST_PARSER_USER = 100_000;
const print = (entry) => console.log(JSON.stringify({ time: new Date().toISOString(), ...entry }));

// Root, so that each file's parser can run as a user of its own, with no right over this process, the socket or
// another file's parser. Compose leaves root the two capabilities that takes (SETUID, SETGID) and no other.
if (process.getuid() !== 0) {
  print({ msg: "not started: this must run as root, to run each parser as another user" });
  process.exit(1);
}
// The socket's volume outlives the container, and a socket left by the last run would refuse this one.
rmSync(socket, { force: true });
const server = createExtractor({ firstUser: FIRST_PARSER_USER, log: (entry) => print({ msg: "extract", ...entry }) });
server.listen(socket, () => {
  // The API runs as another user, so anyone may connect. What keeps a parser from replacing the socket is its
  // directory, which only root can write.
  chmodSync(socket, 0o666);
  print({ msg: "listening" });
});

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.once(signal, () => {
    server.close(() => process.exit(0));
    server.closeAllConnections();
  });
}
