/**
 * Integration test of the IDE hardening (IDE-009, IDE-016, RUN-005, CON-110) against a REAL daemon
 * and the REAL images: the IDE container on two `--internal` networks (one shared with the
 * toolchains, one dedicated to its proxy and gateway), the editor published only by the editor
 * gateway, and the allowlist proxy as the single way out, toward the backend.
 *
 * The checks live in `scripts/support/ide-egress-checks.ts`, shared with `npm run demo:ide-egress`:
 * everything that must FAIL is attempted from INSIDE the IDE container (`docker exec` as the student
 * user). The backend is a throwaway HTTP server on the host's loopback, reached through the
 * development exception (`host.docker.internal`, allowed only because the app decided so); decoy
 * containers (another network, the default bridge) prove the IDE cannot reach its neighbours.
 *
 * It skips cleanly when no daemon answers, an image is not built, or `host.docker.internal` does not
 * resolve (Docker on Linux without the alias). Run it with `npm run test:integration`.
 * Safety: the session id and the decoys are unique per run and carry a test prefix; teardown removes
 * only what carries it.
 */
import { randomBytes } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import type { RunEvent } from '@tpi/contracts';
import type { IdeHandle } from '@tpi/core';
import { createIdeRuntime, type IdeRuntime } from '../runtime';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerProbe } from './docker-probe';
import { ideResourceNames } from './docker-ide-provider';
import { egressProxyDevImage, editorGatewayDevImage } from './integration-dev-images';
import { runCommand } from './exec';
import {
  decoyPrefix,
  leftoversOf,
  runIdeEgressChecks,
  startDecoys,
  startHostBackend,
  type CheckResult,
  type Decoys,
  type HostBackend,
} from '../../../scripts/support/ide-egress-checks';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const image = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/ide',
  buildIfMissing: false,
});
const imageReady = reachable
  ? await image.resolve().then(
      () => true,
      () => false,
    )
  : false;

async function hostAliasResolves(): Promise<boolean> {
  try {
    await docker('run', '--rm', '--network', 'none', 'busybox:1.37-musl', 'true');
  } catch {
    return false;
  }
  const probe = `tpiit-alias-${randomBytes(2).toString('hex')}`;
  try {
    await docker('network', 'create', probe);
    await docker(
      'run',
      '--rm',
      '--network',
      probe,
      'busybox:1.37-musl',
      'nslookup',
      'host.docker.internal',
    );
    return true;
  } catch {
    return false;
  } finally {
    await docker('network', 'rm', probe).catch(() => undefined);
  }
}
const ready = imageReady && (await hostAliasResolves());
if (!ready) {
  console.warn(
    '[integration] No Docker daemon, no dev images or no host.docker.internal: skipping the IDE egress tests.',
  );
}

const sessionId = `tpiie${randomBytes(3).toString('hex')}`;
const names = ideResourceNames(sessionId);
const events: RunEvent[] = [];

describe.skipIf(!ready)('IDE egress and editor gateway (real daemon, from inside the IDE)', () => {
  let runtime: IdeRuntime;
  let ide: IdeHandle;
  let backend: HostBackend;
  let decoys: Decoys;
  let results: CheckResult[] = [];
  const prefix = decoyPrefix();

  beforeAll(async () => {
    backend = await startHostBackend();
    decoys = await startDecoys(prefix);
    runtime = createIdeRuntime({
      image,
      egressImage: egressProxyDevImage,
      editorGatewayImage: editorGatewayDevImage,
      // The backend of this run lives on the host loopback: reachable only through the development
      // exception, which the app (not a stack) switches on because it is unpackaged.
      apiGatewayUrl: `http://localhost:${String(backend.port)}`,
      developmentEgressException: true,
      egressWindowMs: 1_000,
      onRunEvent: (event) => events.push(event),
    });
    ide = await runtime.provider.start({ sessionId });
    results = await runIdeEgressChecks({
      sessionId,
      ide,
      backend,
      decoys,
      events,
      toolchainEgress: runtime.egress,
    });
  }, 600_000);

  afterAll(async () => {
    const attempt = async (action: () => Promise<unknown>) => {
      try {
        await action();
      } catch {
        // best effort: each step is independent
      }
    };
    await attempt(() => runtime.provider.shutdown(sessionId));
    await attempt(() => runtime.engine.removeVolume(names.workspace));
    await attempt(() => runtime.engine.removeVolume(names.backing));
    await attempt(() => decoys.remove());
    await attempt(() => backend.close());
  }, 120_000);

  const expectPassed = (...ids: string[]): void => {
    for (const id of ids) {
      const result = results.find((r) => r.id === id);
      expect(result, `${id} did not run`).toBeDefined();
      expect(result?.ok, `${id} ${result?.title ?? ''}: ${result?.detail ?? ''}`).toBe(true);
    }
  };

  it('keeps the IDE off the internet, the LAN, the Docker host and other sessions (IDE-009)', () => {
    expectPassed('NET-1', 'NET-2', 'NET-3', 'NET-4', 'NET-5', 'NET-6');
  });

  it('leaves the allowlist proxy to the backend as the only exit, reporting what it blocks (IDE-009, CON-110)', () => {
    expectPassed('EXIT-1', 'EXIT-2', 'EXIT-3', 'EXIT-4', 'EXIT-5', 'EXIT-6');
    // The same run-event path as the Runner: every blocked attempt of the IDE says origin IDE.
    const blocked = events.filter((e) => e.type === 'EGRESS_BLOCKED');
    expect(blocked.length).toBeGreaterThan(0);
    for (const event of blocked) {
      expect(event.payload).toMatchObject({ origin: 'IDE' });
      expect(event.payload).not.toHaveProperty('runId');
    }
  });

  it('still runs toolchains from the IDE, whose wider proxy the IDE cannot use (RUN-005, RUN-015)', () => {
    expectPassed('RUN-1', 'RUN-2');
  });

  it('keeps the IDE proxy and the editor gateway out of every toolchain, under NONE and ALLOWLIST (RUN-015)', () => {
    expectPassed('ISO-1', 'ISO-2');
  });

  it('serves the editor only through the gateway, with Host and Origin enforced (IDE-016)', () => {
    expectPassed('EDIT-1', 'EDIT-2', 'EDIT-3', 'EDIT-4', 'EDIT-5');
  });

  it('ships without the built-in chat, agent and Copilot features (IDE-009, IDE-011)', () => {
    expectPassed('EDIT-6');
  });

  it('hardens the IDE, the gateway and the proxy (IDE-002, DSK-011)', () => {
    expectPassed('HARD-1', 'HARD-2', 'HARD-3');
  });

  it('leaves nothing of the session behind except its workspace volumes (DSK-012)', async () => {
    const report = await runtime.provider.shutdown(sessionId);
    expect(report.failures).toEqual([]);
    const left = await leftoversOf(sessionId);
    expect(left.containers).toEqual([]);
    expect(left.networks).toEqual([]);
    expect(left.volumes.sort()).toEqual([names.backing, names.workspace].sort());
  });
});
