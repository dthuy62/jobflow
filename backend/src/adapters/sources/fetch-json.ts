import { SourceError } from "../../core/ports.js";

/** Job boards are untrusted: each answer is bounded in time and size, and never followed elsewhere. */
export const SOURCE_TIMEOUT_MS = 15_000;
/** Large boards with descriptions run to about 11 MiB. */
export const SOURCE_MAX_BYTES = 32 * 1024 * 1024;

export async function fetchJson(url: string, signal: AbortSignal, fetchImpl: typeof fetch = fetch, maxBytes = SOURCE_MAX_BYTES): Promise<unknown> {
  return JSON.parse(await fetchText(url, signal, fetchImpl, "application/json", maxBytes));
}

export async function fetchText(
  url: string,
  signal: AbortSignal,
  fetchImpl: typeof fetch = fetch,
  accept = "*/*",
  maxBytes = SOURCE_MAX_BYTES
): Promise<string> {
  const response = await fetchImpl(url, {
    signal: AbortSignal.any([signal, AbortSignal.timeout(SOURCE_TIMEOUT_MS)]),
    // The hosts are fixed; a redirect could only lead somewhere this code did not choose.
    redirect: "error",
    headers: { accept }
  });
  if (!response.ok) {
    await response.body?.cancel();
    throw new SourceError(`HTTP_${response.status}`, `The job board answered ${response.status}.`);
  }
  if (Number(response.headers.get("content-length") ?? 0) > maxBytes) {
    await response.body?.cancel();
    throw new SourceError("TOO_LARGE", "The job board's answer is too large.");
  }
  const chunks: Uint8Array[] = [];
  let size = 0;
  for await (const chunk of response.body ?? []) {
    size += chunk.byteLength;
    if (size > maxBytes) throw new SourceError("TOO_LARGE", "The job board's answer is too large.");
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString("utf8");
}
