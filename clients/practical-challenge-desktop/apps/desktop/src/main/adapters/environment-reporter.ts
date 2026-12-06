import { parseDigest, parsePinnedImage, type Stack } from '@tpi/contracts';
import { sha256Jcs } from '@tpi/core/assessment-telemetry';

import type { CaptureInput } from '@tpi/agent';

export interface EnvironmentReportInput {
  readonly appVersion: string;
  readonly os: string;
  readonly dockerVersion: string;
  readonly ideImageDigest: string;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
}

/** Builds the CON-101 client marker from the exact paired stack and running image identity. */
export function createEnvironmentReportedEvent(input: EnvironmentReportInput): CaptureInput {
  const ideImage = parseDigest(input.ideImageDigest);
  if (!ideImage.ok) throw new TypeError('The running IDE image must expose a SHA-256 digest.');

  const toolchainImageDigests = input.stack.toolchains.map((toolchain) => {
    const image = parsePinnedImage(toolchain.image);
    if (!image.ok) throw new TypeError(`Toolchain ${toolchain.alias} is not pinned by digest.`);
    return image.value.digest;
  });

  return {
    type: 'ENV_REPORTED',
    source: 'APP',
    payload: {
      appVersion: input.appVersion,
      os: input.os,
      dockerVersion: input.dockerVersion,
      ideImageDigest: ideImage.value,
      toolchainImageDigests,
      stackHash: sha256Jcs(input.reportedStack ?? input.stack),
    },
  };
}
