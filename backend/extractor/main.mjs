import { rmSync } from "node:fs";
import { createExtractor } from "./server.mjs";

const socket = process.env.EXTRACTOR_SOCKET ?? "/run/extractor/extractor.sock";
const print = (entry) => console.log(JSON.stringify({ time: new Date().toISOString(), ...entry }));

// The socket's volume outlives the container, and a socket left by the last run would refuse this one.
rmSync(socket, { force: true });
const server = createExtractor({ workDir: process.env.EXTRACTOR_WORK_DIR ?? "/tmp", log: (entry) => print({ msg: "extract", ...entry }) });
server.listen(socket, () => print({ msg: "listening" }));

for (const signal of ["SIGINT", "SIGTERM"]) {
  process.once(signal, () => {
    server.close(() => process.exit(0));
    server.closeAllConnections();
  });
}
