/**
 * Integration test of the image provisioning and the environment report against a REAL Docker daemon
 * (DSK-005, DSK-016, DSK-019): pull by digest, verification, a manifest that does not exist, the disk
 * pre-check with the real disk, and an `ENV_REPORTED` built from the digests the real engine reports.
 * It skips cleanly when no daemon answers; it runs on demand with `npm run test:integration`.
 *
 * Small images only: `hello-world` (a few KB, pulled for real when it is not there) and the `alpine`
 * digest the other integration tests already use. Safety (prefix `tpiw8c`): this file creates no
 * container, network or volume, and it removes the one image it pulled itself (and only that one) when
 * it finishes. Nothing of the machine's own images is touched.
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import {
  createCancellationToken,
  createImageProvisioner,
  createReportStep,
  PortError,
  type ImageProgress,
  type ImageToEnsure,
} from '@tpi/core';
import { parseStack } from '@tpi/contracts';
import { createRecordingAppEventSink } from '../../../../../packages/core/src/testing/app-event-fakes';
import { createDockerEngine } from './docker-engine';
import { dockerRegistryReachable } from './registry-readiness';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { createHostSystem } from './host-system';

/** `hello-world:latest` index digest: a registry image of a few KB (resolved with `buildx imagetools`). */
const HELLO_DIGEST = 'sha256:5e23090353324d887c48ad5e5c56d294eab81588df9605b07d1afe895f9cc8f8';
const HELLO = `hello-world@${HELLO_DIGEST}` as const;
/** `alpine:3.20` index digest, the one the engine integration tests use. */
const ALPINE_DIGEST = 'sha256:d9e853e87e55526f6b2917df91a2115c36dd7c696a35be12163d44e6e2a4b6bc';
const ALPINE = `alpine@${ALPINE_DIGEST}` as const;
/** A manifest that does not exist: what the backend mock's placeholder digests look like. */
const MISSING = `hello-world@sha256:${'0123456789abcdef'.repeat(4)}` as const;

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const ready = reachable && (await dockerRegistryReachable());
if (reachable && !ready)
  console.warn('[integration] Docker registry unavailable: skipping registry-dependent tests.');
if (!reachable) {
  console.warn('[integration] No Docker daemon reachable: skipping the image provisioning tests.');
}

const engine = createDockerEngine(deps);
const host = createHostSystem(deps);

const provisioner = createImageProvisioner({ engine, host });
const toolchain = (reference: string): ImageToEnsure => ({
  reference,
  role: 'toolchain',
  origin: 'registry',
});

let helloWasPresent = false;

describe.skipIf(!ready)('image provisioning and the environment report (real daemon)', () => {
  beforeAll(async () => {
    helloWasPresent = await engine.hasImage(HELLO);
    // Start from "not downloaded" only when this test is the one that would put it there.
    if (helloWasPresent) {
      console.warn('[integration] hello-world was already present: the pull below is a no-op.');
    }
  });

  afterAll(async () => {
    // Remove only what this file pulled; an image that was already there is left alone.
    if (!helloWasPresent) {
      await runCommand('docker', ['image', 'rm', HELLO]);
    }
  });

  it('pulls an image by digest, verifies it, and reads the digest back from the engine', async () => {
    const progress: ImageProgress[] = [];
    const outcome = await provisioner.ensure([toolchain(HELLO)], {
      signal: createCancellationToken(),
      onProgress: (p) => progress.push(p),
    });
    expect(outcome.kind).toBe('ensured');
    if (outcome.kind !== 'ensured') return;
    expect(outcome.images[0]).toMatchObject({
      reference: HELLO,
      digest: HELLO_DIGEST,
      role: 'toolchain',
      origin: 'registry',
      pulled: !helloWasPresent,
    });
    expect(progress.at(-1)).toEqual({ done: 1, total: 1 });
    expect(await engine.hasImage(HELLO)).toBe(true);

    // The digest is the engine's own: it is in the RepoDigests the engine recorded.
    const info = await engine.inspectImage(HELLO);
    expect(info?.repoDigests.some((d) => d.endsWith(`@${HELLO_DIGEST}`))).toBe(true);
    expect(info?.id).toMatch(/^sha256:[0-9a-f]{64}$/);
  });

  it('skips an image that is already there (a repeated run downloads nothing)', async () => {
    const outcome = await provisioner.ensure([toolchain(HELLO), toolchain(ALPINE)], {
      signal: createCancellationToken(),
      onProgress: () => undefined,
    });
    expect(outcome.kind).toBe('ensured');
    const again = await provisioner.ensure([toolchain(HELLO)], {
      signal: createCancellationToken(),
      onProgress: () => undefined,
    });
    expect(again.kind === 'ensured' && again.images[0]?.pulled).toBe(false);
  });

  it('refuses a digest that does not match what was asked for, before pulling anything', async () => {
    // The engine adapter checks the reference against the digest it was asked to verify.
    await expect(engine.pullByDigest(HELLO, `sha256:${'0'.repeat(64)}`)).rejects.toMatchObject({
      code: 'integrity',
    });
  });

  it('classifies a manifest that does not exist as image-not-found, and keeps what was pulled', async () => {
    const outcome = await provisioner.ensure([toolchain(HELLO), toolchain(MISSING)], {
      signal: createCancellationToken(),
      onProgress: () => undefined,
    });
    // A registry that cannot be reached would be `network` instead: both are real answers, but only
    // "manifest unknown" is the placeholder-digest case this test is about.
    expect(outcome).toMatchObject({
      kind: 'failed',
      failure: { reason: 'image-not-found', role: 'toolchain' },
    });
    if (outcome.kind === 'failed') {
      expect(outcome.ensured.map((i) => i.reference)).toContain(HELLO);
    }
    expect(await engine.hasImage(HELLO)).toBe(true);
  });

  it('checks the real disk before the first download', async () => {
    const outcome = await provisioner.ensure(
      // Missing on purpose and "enormous": the refusal comes before any pull is attempted.
      [{ ...toolchain(MISSING), sizeBytes: 1_000_000 * 1024 ** 3 }],
      { signal: createCancellationToken(), onProgress: () => undefined },
    );
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'disk-full' } });
  });

  it('stops at once when it is cancelled, without touching the engine', async () => {
    const signal = createCancellationToken();
    signal.abort();
    const outcome = await provisioner.ensure([toolchain(HELLO)], {
      signal,
      onProgress: () => undefined,
    });
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
  });

  it('builds ENV_REPORTED from the digests the real engine reports', async () => {
    const ensured = await provisioner.ensure(
      [
        // Stand-ins: the alpine image plays the IDE, hello-world the toolchain.
        { reference: ALPINE, role: 'ide', origin: 'registry' },
        toolchain(HELLO),
      ],
      { signal: createCancellationToken(), onProgress: () => undefined },
    );
    expect(ensured.kind).toBe('ensured');
    if (ensured.kind !== 'ensured') return;

    const parsed = parseStack({ schemaVersion: 1 });
    if (!parsed.ok) throw new Error('the empty stack must be valid');
    const sink = createRecordingAppEventSink();
    const version = await engine.version();
    const step = createReportStep({
      events: sink,
      appVersion: '0.0.0-test',
      os: 'integration test host',
      dockerVersion: async () => (await engine.version()).engineVersion,
      hashText: () => 'a'.repeat(64),
      now: () => Date.now(),
      processStartedAtMs: Date.now(),
      schedule: (callback, delayMs) => {
        const timer = setTimeout(callback, delayMs);
        return () => {
          clearTimeout(timer);
        };
      },
    });
    const outcome = await step.run(
      {
        sessionId: 'tpiw8c-session',
        attempt: {
          key: 's-tpiw8c',
          source: 'session-fallback',
          workspaceVolume: 'tpi-ws-s-tpiw8c',
        },
        repo: { url: 'https://example.invalid/repo.git', branch: 'main' },
        stack: parsed.value,
        deliveredStack: parsed.value,
        stackWire: { schema_version: 1 },
        stackHash: 'b'.repeat(64),
        images: ensured.images,
      },
      { signal: createCancellationToken(), onDetail: () => undefined },
    );
    expect(outcome.kind).toBe('done');

    const [event] = sink.ofType('ENV_REPORTED');
    expect(event?.payload).toEqual({
      appVersion: '0.0.0-test',
      os: 'integration test host',
      dockerVersion: version.engineVersion,
      ideImageDigest: ALPINE_DIGEST,
      toolchainImageDigests: [HELLO_DIGEST],
      stackHash: 'b'.repeat(64),
    });
    // Every digest is what the contract asks for, and the engine confirms it holds them.
    for (const digest of [
      event?.payload.ideImageDigest,
      ...(event?.payload.toolchainImageDigests ?? []),
    ]) {
      expect(digest).toMatch(/^sha256:[0-9a-f]{64}$/);
    }
    expect((await engine.inspectImage(ALPINE))?.repoDigests.join(' ')).toContain(ALPINE_DIGEST);
  });

  it('fails soft: an engine that went away is reported as a daemon problem, not as a bad image', async () => {
    const broken = createImageProvisioner({
      engine: {
        ...engine,
        hasImage: () => Promise.reject(new PortError('unavailable', 'Cannot connect')),
      },
      host,
    });
    const outcome = await broken.ensure([toolchain(HELLO)], {
      signal: createCancellationToken(),
      onProgress: () => undefined,
    });
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'daemon-unavailable' } });
  });
});
