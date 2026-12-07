import { z } from 'zod';
import { parsePinnedImage } from './digest';

/**
 * The public practical environment (`GET /public/assessment/environment`, el equipo del módulo's
 * `AssessmentEnvironmentResponse`). Every key the endpoint returns is declared and every object is
 * strict, so a key nobody agreed on is a rejection, not something the app quietly ignores.
 */

/** An image the app may pull: `<repository>@sha256:<64 hex>`, checked by the one pin validator. */
const pinnedImageRef = z.string().superRefine((image, ctx) => {
  const parsed = parsePinnedImage(image);
  if (!parsed.ok) ctx.addIssue({ code: 'custom', message: parsed.error });
});

/** A short setting name the backend reports for a toolchain it cannot offer. */
const missingProperty = z.string().regex(/^[A-Za-z0-9._-]{1,64}$/);

const readyToolchain = z.object({ status: z.literal('ready'), image_ref: pinnedImageRef }).strict();

const notConfiguredToolchain = z
  .object({ status: z.literal('not-configured'), missing_property: missingProperty.optional() })
  .strict();

const toolchain = z.discriminatedUnion('status', [readyToolchain, notConfiguredToolchain]);

const machine = z
  .object({
    ram_gb: z.number().int(),
    disk_gb: z.number().int(),
    cpu_cores: z.number().int(),
  })
  .strict();

const requirements = z
  .object({
    minimum: machine,
    recommended: machine,
    docker_version: z.string(),
    windows_build: z.number().int(),
  })
  .strict();

const commands = z
  .object({ windows: z.string().nullable(), linux: z.string().nullable() })
  .strict();

export const publicEnvironmentSchema = z
  .object({
    image_ref: pinnedImageRef.nullish(),
    requirements,
    install_commands: commands.nullish(),
    open_commands: commands.nullish(),
    toolchains: z.object({ java: toolchain, node: toolchain, csharp: toolchain }).strict(),
  })
  .strict();

export type PublicEnvironment = z.infer<typeof publicEnvironmentSchema>;
