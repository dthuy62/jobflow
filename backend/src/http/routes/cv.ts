import { CV_MARKDOWN_MAX_CHARS, CV_UPLOAD_MAX_BYTES, CvDtoSchema, CvImportDtoSchema, CvUpdateRequestSchema } from "@jobflow/contract";
import type { FastifyInstance, FastifyRequest } from "fastify";
import { cleanCvText, CvUnreadableError, openCv, sealCv } from "../../core/cv.js";
import type { CvExtractor, CvStore, KeyManager } from "../../core/ports.js";
import { describeJobFailure } from "../../logging.js";
import { ApiError, parseRequest, stored } from "../errors.js";
import { limitReached } from "../rate-limits.js";

const PDF_START = Buffer.from("%PDF-");
/** Less text than this is a scan, or not a CV. */
const MIN_TEXT_CHARS = 200;
/** Users with a file being received or read. Each file is held in memory, so this bounds what uploads can use: 8 x 5 MiB. */
export const IMPORTS_AT_ONCE = 8;

const unreadable = () => new ApiError(422, "CV_UNREADABLE", "No text could be read. Use a text PDF.");
const busy = () => new ApiError(503, "UNAVAILABLE", "The service is temporarily unavailable.");

export interface CvRouteDeps {
  readonly keys: KeyManager;
  readonly store: CvStore;
  readonly extractor: CvExtractor;
  /** Throws when the request's address has sent too many imports. */
  readonly importLimit: (request: FastifyRequest) => Promise<void>;
}

/**
 * Nothing here logs or returns in an error any part of a CV: only outcomes and sizes. A failure to open a stored CV
 * is logged and answered like a storage failure, without saying which.
 */
export function registerCvRoutes(scope: FastifyInstance, { keys, store, extractor, importLimit }: CvRouteDeps): void {
  scope.get("/me/cv", async (request) => {
    const { userId } = request.auth;
    const cv = await stored(request, "cv", async () => {
      const sealed = await store.find(userId);
      return sealed && { markdown: await openCv(keys, userId, sealed), updatedAt: sealed.updatedAt.toISOString() };
    });
    if (!cv) throw new ApiError(404, "NOT_FOUND", "Not found.");
    return CvDtoSchema.parse(cv);
  });

  scope.put("/me/cv", async (request) => {
    const { userId } = request.auth;
    // Half of a character (a lone surrogate) cannot be stored as UTF-8. The answer carries the text as it was stored.
    const markdown = Buffer.from(parseRequest(CvUpdateRequestSchema, request.body).markdown).toString();
    const updatedAt = await stored(request, "cv", async () => store.replace(userId, await sealCv(keys, userId, markdown)));
    return CvDtoSchema.parse({ markdown, updatedAt: updatedAt.toISOString() });
  });

  // Its own scope, so only this route takes a PDF body: every other route still answers 415 to one.
  void scope.register(async (upload) => {
    upload.addContentTypeParser("application/pdf", { parseAs: "buffer" }, (_request, body, done) => done(null, body));

    // One file at a time from a user: a slow file then takes one of the extractor's places, not all of them.
    // Each user's place is held by one request.
    const importing = new Map<string, FastifyRequest>();
    const reading = new WeakSet<FastifyRequest>();
    const giveBack = (request: FastifyRequest) => {
      if (importing.get(request.auth.userId) === request) importing.delete(request.auth.userId);
    };
    // After auth, before a byte of the body is read.
    upload.addHook("preParsing", async (request, reply) => {
      await importLimit(request);
      const { userId } = request.auth;
      // A client that left while its token was checked has already closed: nothing would give its place back.
      if (reply.raw.destroyed || importing.size >= IMPORTS_AT_ONCE) throw busy();
      if (importing.has(userId)) throw limitReached(request, { ttl: 1000 });
      importing.set(userId, request);
      // For a request that never reaches the handler, such as one whose client left mid-upload. Once the handler has
      // the file, the place is the handler's to give back: hanging up does not free it while the file is being read.
      reply.raw.once("close", () => {
        if (!reading.has(request)) giveBack(request);
      });
    });

    // The limit counts bytes as they arrive, so a false Content-Length gets no further than a true one.
    upload.post("/me/cv/import", { bodyLimit: CV_UPLOAD_MAX_BYTES }, async (request) => {
      reading.add(request);
      try {
        return await textOf(request);
      } finally {
        giveBack(request);
      }
    });

    async function textOf(request: FastifyRequest) {
      const pdf = request.body;
      // By content: the declared type and the file's name are the client's claim.
      if (!Buffer.isBuffer(pdf) || !pdf.subarray(0, PDF_START.length).equals(PDF_START)) {
        throw new ApiError(415, "UNSUPPORTED_MEDIA_TYPE", "Use a PDF file.");
      }
      let extracted: string;
      try {
        extracted = await extractor.extract(pdf);
      } catch (error) {
        if (error instanceof CvUnreadableError) throw unreadable();
        // Its type and code, never its text: an error from something that read the file could quote the file.
        request.log.warn({ failure: describeJobFailure(error) }, "cv extractor unavailable");
        throw busy();
      }
      const markdown = cleanCvText(extracted);
      if (markdown.replace(/\s/g, "").length < MIN_TEXT_CHARS) throw unreadable();
      if (markdown.length > CV_MARKDOWN_MAX_CHARS) throw new ApiError(413, "PAYLOAD_TOO_LARGE", "The text of this file is too long for a CV.");
      request.log.info({ fileBytes: pdf.length, textChars: markdown.length }, "cv imported");
      // Nothing was written: the text is the user's to review, and only PUT /me/cv keeps it.
      return CvImportDtoSchema.parse({ markdown });
    }
  });
}
