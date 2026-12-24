import { CV_MARKDOWN_MAX_CHARS, CV_UPLOAD_MAX_BYTES, CvDtoSchema, CvImportDtoSchema, CvUpdateRequestSchema } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { cleanCvText, CvUnreadableError, openCv, sealCv } from "../../core/cv.js";
import type { CvExtractor, CvStore, KeyManager } from "../../core/ports.js";
import { describeJobFailure } from "../../logging.js";
import { ApiError, parseRequest, stored } from "../errors.js";

const PDF_START = Buffer.from("%PDF-");
/** Less text than this is a scan, or not a CV. */
const MIN_TEXT_CHARS = 200;
/** Files being received or read at once. Each is held in memory, so this bounds what uploads can use: 8 x 5 MiB. */
export const IMPORTS_AT_ONCE = 8;

const unreadable = () => new ApiError(422, "CV_UNREADABLE", "No text could be read. Use a text PDF.");
const busy = () => new ApiError(503, "UNAVAILABLE", "The service is temporarily unavailable.");

export interface CvRouteDeps {
  readonly keys: KeyManager;
  readonly store: CvStore;
  readonly extractor: CvExtractor;
}

/**
 * Nothing here logs or returns in an error any part of a CV: only outcomes and sizes. A failure to open a stored CV
 * is logged and answered like a storage failure, without saying which.
 */
export function registerCvRoutes(scope: FastifyInstance, { keys, store, extractor }: CvRouteDeps): void {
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
    const { markdown } = parseRequest(CvUpdateRequestSchema, request.body);
    const updatedAt = await stored(request, "cv", async () => store.replace(userId, await sealCv(keys, userId, markdown)));
    return CvDtoSchema.parse({ markdown, updatedAt: updatedAt.toISOString() });
  });

  // Its own scope, so only this route takes a PDF body: every other route still answers 415 to one.
  void scope.register(async (upload) => {
    upload.addContentTypeParser("application/pdf", { parseAs: "buffer" }, (_request, body, done) => done(null, body));

    let importing = 0;
    // After auth, before a byte of the body is read.
    upload.addHook("preParsing", async (_request, reply) => {
      if (importing >= IMPORTS_AT_ONCE) throw busy();
      importing += 1;
      // The socket closing ends every request, also one whose client left mid-upload.
      reply.raw.once("close", () => {
        importing -= 1;
      });
    });

    // The limit counts bytes as they arrive, so a false Content-Length gets no further than a true one.
    upload.post("/me/cv/import", { bodyLimit: CV_UPLOAD_MAX_BYTES }, async (request) => {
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
    });
  });
}
