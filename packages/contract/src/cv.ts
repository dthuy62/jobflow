import { z } from "zod";
import { TimestampSchema, named, textSchema } from "./common.js";

export const CV_UPLOAD_MAX_BYTES = 5 * 1024 * 1024;
export const CV_MARKDOWN_MAX_CHARS = 200_000;

const CvMarkdownSchema = textSchema(CV_MARKDOWN_MAX_CHARS);

/** The extracted text, for the user to review and edit. The server keeps nothing of it: it becomes the CV only by `PUT /me/cv`. */
export const CvImportDtoSchema = named(
  "CvImportDto",
  z.strictObject({
    markdown: CvMarkdownSchema
  })
);

export const CvDtoSchema = named(
  "CvDto",
  z.strictObject({
    markdown: CvMarkdownSchema,
    updatedAt: TimestampSchema
  })
);

export const CvUpdateRequestSchema = named(
  "CvUpdateRequest",
  z.strictObject({
    markdown: CvMarkdownSchema
  })
);

export type CvImportDto = z.infer<typeof CvImportDtoSchema>;
export type CvDto = z.infer<typeof CvDtoSchema>;
export type CvUpdateRequest = z.infer<typeof CvUpdateRequestSchema>;
