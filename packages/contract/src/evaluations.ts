import { z } from "zod";
import { OpaqueIdSchema, TimestampSchema, named, textSchema } from "./common.js";

export const EvaluationStageSchema = named(
  "EvaluationStage",
  z.enum(["queued", "fetching_job", "analyzing", "writing_report", "done", "failed"])
);

/** Why an evaluation failed, for the app to explain in its own language. */
export const EvaluationFailureCodeSchema = named(
  "EvaluationFailureCode",
  z.enum(["JOB_UNREACHABLE", "JOB_TOO_SHORT", "AI_UNAVAILABLE", "AI_INVALID_OUTPUT", "UNEXPECTED"])
);

const EvaluationResultSchema = z.strictObject({
  score: z.number().min(0).max(100),
  summary: textSchema(2000),
  reportMarkdown: textSchema(200_000),
  /** The app labels this as AI output. */
  aiGenerated: z.literal(true)
});

export const EvaluationDtoSchema = named(
  "EvaluationDto",
  z
    .strictObject({
      evaluationId: OpaqueIdSchema,
      jobId: OpaqueIdSchema,
      stage: EvaluationStageSchema,
      createdAt: TimestampSchema,
      updatedAt: TimestampSchema,
      result: EvaluationResultSchema.nullable(),
      /** English, for logs and older builds. The app shows `failureCode`. */
      failureMessage: textSchema(500).nullable(),
      failureCode: EvaluationFailureCodeSchema.nullable()
    })
    .refine(({ stage, result }) => (stage === "done") === (result !== null), {
      message: "result must be present exactly when the stage is done."
    })
    .refine(({ stage, failureMessage }) => (stage === "failed") === (failureMessage !== null), {
      message: "failureMessage must be present exactly when the stage is failed."
    })
    .refine(({ stage, failureCode }) => (stage === "failed") === (failureCode !== null), {
      message: "failureCode must be present exactly when the stage is failed."
    })
);

export type EvaluationStage = z.infer<typeof EvaluationStageSchema>;
export type EvaluationFailureCode = z.infer<typeof EvaluationFailureCodeSchema>;
export type EvaluationDto = z.infer<typeof EvaluationDtoSchema>;
