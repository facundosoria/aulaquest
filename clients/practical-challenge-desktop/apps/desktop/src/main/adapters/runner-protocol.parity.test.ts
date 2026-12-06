import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { RUNNER_SOCKET_DIR } from './docker-ide-provider';
import { MAX_FRAME_BYTES, PROTOCOL_VERSION } from './runner-protocol';

/**
 * The bridge and `tpi-run` are plain ESM inside the IDE image: they cannot import the TypeScript
 * constants, so the values are duplicated. This test reads the `.mjs` files and fails when a
 * rename or a value change breaks the parity (the image would otherwise talk a dead protocol).
 */
const readImageFile = (name: string): string =>
  readFileSync(
    fileURLToPath(new URL(`../../../../../images/ide/runner/${name}`, import.meta.url)),
    'utf8',
  );

const constant = (source: string, name: string): string => {
  const match = new RegExp(`^const ${name} = (.+);$`, 'm').exec(source);
  if (match?.[1] === undefined) throw new Error(`missing ${name} in the image source`);
  return match[1];
};

/** Evaluates the simple `N * M` arithmetic the image constants use, without `eval`. */
const numeric = (expression: string): number => {
  const factors = expression.split('*').map((factor) => Number(factor.trim()));
  if (factors.some((factor) => !Number.isFinite(factor))) {
    throw new Error(`not a numeric expression: ${expression}`);
  }
  return factors.reduce((product, factor) => product * factor, 1);
};

const BRIDGE = readImageFile('tpi-bridge.mjs');
const RUN = readImageFile('tpi-run.mjs');
const SOCKET_DEFAULT = `process.env.TPI_RUNNER_SOCKET ?? '${RUNNER_SOCKET_DIR}/runner.sock'`;

describe('image/host protocol parity', () => {
  it('shares the protocol version and the frame limit with the bridge', () => {
    expect(constant(BRIDGE, 'PROTOCOL_VERSION')).toBe(String(PROTOCOL_VERSION));
    expect(numeric(constant(BRIDGE, 'MAX_FRAME_BYTES'))).toBe(MAX_FRAME_BYTES);
  });

  it('keeps the client-side frame limit below the host limit (the signed envelope adds bytes)', () => {
    // An oversized client frame would be wrapped and dropped by the host splitter, desyncing
    // the signed sequence forever; the bridge must refuse it before that can happen.
    expect(constant(BRIDGE, 'MAX_CLIENT_FRAME_BYTES')).toBe('MAX_FRAME_BYTES - 256');
  });

  it('uses the same socket path in both image tools and derives it from the provider constant', () => {
    expect(constant(BRIDGE, 'SOCKET')).toBe(SOCKET_DEFAULT);
    expect(constant(RUN, 'SOCKET')).toBe(SOCKET_DEFAULT);
  });
});
