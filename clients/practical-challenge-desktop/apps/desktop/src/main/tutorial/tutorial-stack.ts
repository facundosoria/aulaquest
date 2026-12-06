import { parseStack, type Stack } from '@tpi/contracts';

/**
 * The stack the tutorial runs its hello-world with: one Maven toolchain, the same shape as the
 * example stack of the assessment but kept here, so a change to the example never changes what the
 * tutorial asks the student to download. Egress is the platform baseline only (`hosts: []`).
 */
const TUTORIAL_TOOLCHAIN = {
  alias: 'maven',
  workdir: '/workspace',
  kinds: ['BUILD', 'RUN', 'TEST'],
  limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
} as const;

/**
 * Builds the tutorial stack with the Java image the catalog resolved. Throws when the image is not
 * pinned by digest (CON-400): the tutorial never runs a tag.
 */
export function buildTutorialStack(javaImageRef: string): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [{ ...TUTORIAL_TOOLCHAIN, image: javaImageRef }],
    network: { egress: 'ALLOWLIST', hosts: [] },
  });
  if (!parsed.ok) {
    throw new Error(
      `The tutorial stack is invalid: ${parsed.error.issues.map((issue) => `${issue.path}: ${issue.message}`).join('; ')}`,
    );
  }
  return parsed.value;
}
