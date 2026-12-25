import { request } from "node:http";
import { CvUnreadableError, ExtractorUnavailableError } from "../core/cv.js";
import type { CvExtractor } from "../core/ports.js";

/** For the whole answer. Longer than the extractor's own limit for one file, so its answer normally arrives first. */
const TIMEOUT_MS = 8_000;
/** Above the extractor's own cap on its output. It reads hostile files, so its answer is bounded here too. */
const MAX_ANSWER_BYTES = 4 * 1024 * 1024;

/**
 * Talks to the extractor container over a Unix socket: that container has no network, so a socket file in a shared
 * volume is the only way in, and it has no way out.
 */
export function createSocketCvExtractor(socketPath: string, timeoutMs = TIMEOUT_MS): CvExtractor {
  return {
    extract: (pdf) =>
      new Promise<string>((resolve, reject) => {
        const call = request(
          { socketPath, method: "POST", path: "/extract", headers: { "content-type": "application/pdf", "content-length": pdf.length } },
          (answer) => {
            const chunks: Buffer[] = [];
            let bytes = 0;
            answer.on("data", (chunk: Buffer) => {
              bytes += chunk.length;
              if (bytes > MAX_ANSWER_BYTES) call.destroy(new ExtractorUnavailableError("ANSWER_TOO_LONG"));
              else chunks.push(chunk);
            });
            answer.on("end", () => {
              if (answer.statusCode === 200) resolve(Buffer.concat(chunks).toString("utf8"));
              else if (answer.statusCode === 422) reject(new CvUnreadableError());
              else reject(new ExtractorUnavailableError(answer.statusCode === 503 ? "BUSY" : `STATUS_${answer.statusCode}`));
            });
          }
        );
        // From the start, not since the last byte: an answer that trickles in is given no longer than a silent one.
        const deadline = setTimeout(() => call.destroy(new ExtractorUnavailableError("NO_ANSWER_IN_TIME")), timeoutMs);
        // Always the last event. After an answer or an error this changes nothing. Without one, the extractor died
        // in the middle of its answer, and nothing else would ever settle this.
        call.on("close", () => {
          clearTimeout(deadline);
          reject(new ExtractorUnavailableError("ANSWER_CUT_SHORT"));
        });
        // A missing socket, a refused connection or a reset: all mean "try again later". The code names which.
        call.on("error", (error: NodeJS.ErrnoException) =>
          reject(error instanceof ExtractorUnavailableError ? error : new ExtractorUnavailableError(error.code ?? "CONNECTION_FAILED"))
        );
        call.end(pdf);
      })
  };
}

/** For a server with no extractor configured: every import answers "try again later". */
export const missingCvExtractor: CvExtractor = {
  async extract() {
    throw new ExtractorUnavailableError("NOT_CONFIGURED");
  }
};
