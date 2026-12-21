import { DEVICE_MAX_PER_USER, DeviceUpdateRequestSchema, OpaqueIdSchema } from "@jobflow/contract";
import type { FastifyInstance } from "fastify";
import { z } from "zod";
import type { DeviceRepository } from "../../core/ports.js";
import { parseRequest, stored } from "../errors.js";

const DeviceParamsSchema = z.strictObject({ installationId: OpaqueIdSchema });

export function registerDeviceRoutes(scope: FastifyInstance, devices: DeviceRepository): void {
  scope.put("/me/devices/:installationId", async (request, reply) => {
    const { installationId } = parseRequest(DeviceParamsSchema, request.params);
    const { fcmToken } = parseRequest(DeviceUpdateRequestSchema, request.body);
    await stored(request, "devices", () => devices.upsert(request.auth.userId, installationId, fcmToken, DEVICE_MAX_PER_USER));
    return reply.status(204).send();
  });

  scope.delete("/me/devices/:installationId", async (request, reply) => {
    const { installationId } = parseRequest(DeviceParamsSchema, request.params);
    await stored(request, "devices", () => devices.remove(request.auth.userId, installationId));
    return reply.status(204).send();
  });
}
