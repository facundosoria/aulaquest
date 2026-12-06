/** Read-only runtime preflight. Scenario driving lives in check-integrated-preview-e2e.ts.
 * Opt-in exception: TPI_RUNTIME_TWO_BACKENDS=1 also runs the two-backend gateway scenario (M05-M07),
 * which creates and removes resources of a session of its own. */
import { randomUUID } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createIdeRuntime } from '../src/main/runtime';
import { acceptanceReport, record, withinDeadline } from './fixtures/integrated-preview/harness';
import { MULTI_BACKEND_IDS } from './fixtures/integrated-preview/multi-backend';
import { runTwoBackendGateways } from './fixtures/integrated-preview/multi-backend-gateways';

const sessionId = `tpi-probe-${randomUUID()}`;
const twoBackends = process.env['TPI_RUNTIME_TWO_BACKENDS'] === '1';
// The opt-in scenario starts containers and gateways, so it gets a longer bound.
const deadlineMs = twoBackends ? 150_000 : 20_000;
const report = acceptanceReport(sessionId, MULTI_BACKEND_IDS);
let emitted = false;
const emit = () => {
  if (!emitted) {
    emitted = true;
    console.log(JSON.stringify(report));
  }
};
const watchdog = setTimeout(() => {
  report.observations.push({ deadline: 'Total runtime preflight deadline exceeded.' });
  emit();
  process.exit(1);
}, deadlineMs + 3_000);
try {
  await withinDeadline(
    (async () => {
      // This source resolves no image and builds nothing. Runtime assembly performs no Docker mutation.
      const runtime = createIdeRuntime({
        image: {
          resolve: () => Promise.reject(new Error('Probe does not authorize image builds.')),
        },
      });
      const version = await runtime.engine.version();
      report.observations.push({
        docker: version,
        sessionId,
        ownershipLabel: `tpi.session=${sessionId}`,
        resourcesCreated: [],
        resourcesRemoved: [],
      });
      const electronPresent = existsSync(resolve('node_modules/electron/path.txt'));
      for (const id of Object.keys(report.acceptance)) {
        record(
          report,
          id,
          electronPresent ? 'not_run' : 'blocked',
          electronPresent
            ? 'Docker engine reachable; this read-only preflight drives no scenario (see check-integrated-preview-e2e.ts). No acceptance inferred from preflight.'
            : 'Electron native executable unresolved; integrated runtime scenario cannot execute.',
        );
      }
      record(
        report,
        'A01',
        'blocked',
        'Angular fixture/dependencies unavailable. Technical Node fixture is not an Angular substitute; npm terminal/Runner integration not executed.',
      );
      if (twoBackends) {
        // Opt-in and mutating: only resources of a session of its own, removed by that session's cleanup.
        const twoBackendSession = `tpi-probe-mb-${randomUUID().slice(0, 8)}`;
        const gatewayRuntime = createIdeRuntime({
          image: {
            resolve: () => Promise.reject(new Error('Probe does not authorize image builds.')),
          },
          previewGateway: { upstreamHost: 'unused', upstreamPort: 1 },
        });
        const gateway = gatewayRuntime.previewGateway;
        if (gateway === undefined) throw new Error('Runtime exposes no preview gateway.');
        const legs = await runTwoBackendGateways({
          sessionId: twoBackendSession,
          aliases: ['api', 'java-backend'],
          serverSource: readFileSync(
            resolve('apps/desktop/scripts/fixtures/integrated-preview/backend-server.cjs'),
            'utf8',
          ),
          upstreamImage: process.env['TPI_E2E_UPSTREAM_IMAGE'] ?? 'node:22-alpine',
          docker: (...args) => {
            try {
              return execFileSync('docker', args, { encoding: 'utf8', timeout: 60_000 }).trim();
            } catch {
              return undefined;
            }
          },
          gateway,
          get: (url) => fetch(url).then((response) => response.text()),
          cleanup: async () => {
            await gatewayRuntime.cleaner.cleanup(twoBackendSession);
          },
        });
        for (const item of legs) record(report, item.id, item.status, item.evidence);
        report.observations.push({ twoBackendSession, legs });
      }
      report.observations.push({
        runnerRuns: runtime.provider.runs(),
        limitation:
          'No session is started and no gateway exists; this preflight intentionally never invokes session-wide or daemon-wide cleanup.',
      });
    })(),
    deadlineMs,
  );
} catch (error) {
  for (const id of Object.keys(report.acceptance))
    record(report, id, 'blocked', `Runtime prerequisite unavailable: ${String(error)}`);
  process.exitCode = 2;
} finally {
  // There are no owned resources to clean; no historical gateway is inspected or removed.
  report.observations.push({ cleanup: 'No resources created; no cleanup mutation executed.' });
  emit();
  clearTimeout(watchdog);
}
