/**
 * Headless demo of the desktop Submit (CON-208, HU-25): `npm run demo:submit` (no Docker, no
 * Electron, no internet).
 *
 * It starts the Session API mock in this process, pairs with the REAL client code and then runs the
 * REAL `createSubmit` use case through the fetch adapter, with the token the keeper holds. Only the
 * OS keychain is replaced by memory storage; the Git provider and the Sandbox are not part of the
 * mock (the freeze head is a stable fake sha). Secrets are never printed.
 */
import { randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { resolve } from 'node:path';
import { createAssessmentSession, createSubmit, type SubmitOutcome } from '@tpi/core';
import { pairingCodeResponseFromWire, pairingCodeResponseSchema } from '@tpi/contracts';
import { createMemoryStorage } from '../../../packages/core/src/testing/fakes';
import { createMockServer, DEFAULT_ATTEMPT_ID } from '../../../mock-server/src/server';
import { createHttpSessionApi } from '../src/main/adapters/session-api-http';
import { createHttpSubmitApi } from '../src/main/adapters/submit-api-http';
import { createNodeDeviceCrypto } from '../src/main/adapters/node-device-crypto';
import { createConsentText } from '../src/main/consent-text';

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};
const describeOutcome = (outcome: SubmitOutcome): string =>
  outcome.kind === 'submitted'
    ? `submitted  alreadyFrozen=${outcome.submission.alreadyFrozen}  mode=${outcome.submission.mode}  sha=${outcome.submission.submittedSha?.slice(0, 7) ?? '(none)'}  dispatch=${outcome.submission.dispatchStatus ?? '(none)'}`
    : `failed(${outcome.reason})  "${outcome.message}"`;

async function main(): Promise<void> {
  const mock = createMockServer({ port: 0, deliverAttemptId: true });
  await mock.listen();
  try {
    const base = mock.baseUrl();
    const control = async (path: string, body: unknown): Promise<void> => {
      await fetch(`${base}${path}`, { method: 'POST', body: JSON.stringify(body) });
    };

    const storage = createMemoryStorage();
    // Run from the repository root (`npm run demo:submit`).
    const consentPath = resolve('apps', 'desktop', 'src', 'main', 'consent', 'consent-2026-1.md');
    const session = createAssessmentSession({
      api: createHttpSessionApi({ baseUrl: base }),
      storage,
      crypto: createNodeDeviceCrypto(),
      consentText: createConsentText({
        version: '2026-1',
        text: readFileSync(consentPath, 'utf8'),
      }),
      clock: { nowMs: () => Date.now(), monotonicMs: () => performance.now() },
      schedule: () => () => undefined,
      random: () => 0.5,
      newInstallId: () => randomUUID(),
      appVersion: '1.0.0',
      os: 'Demo OS',
    });
    const submit = createSubmit({
      api: createHttpSubmitApi({ baseUrl: base }),
      tokens: { token: (minValidityMs) => session.keeper.token(minValidityMs) },
      attemptId: async () => (await storage.getSession())?.attemptId,
      sessionId: async () => (await storage.getSession())?.sessionId,
      branch: async () => (await storage.getSession())?.repo.branch,
      flushTelemetry: () => Promise.resolve(true),
      commitWorkingTree: () => Promise.resolve({ kind: 'clean' }),
      pushAttempt: () => Promise.resolve(true),
      proof: (sessionId) => session.signSubmit(sessionId),
      observeServerTime: (serverDateMs) => session.serverClock.observe(serverDateMs),
    });

    title('1. Pair the attempt (the exchange delivers attempt_id)');
    const codeResponse = await fetch(
      `${base}/api/practical-challenge/assessment/attempts/${DEFAULT_ATTEMPT_ID}/pairing-codes`,
      { method: 'POST' },
    );
    const { launchUri } = pairingCodeResponseSchema.parse(
      pairingCodeResponseFromWire(await codeResponse.json()),
    );
    session.flow.begin(launchUri);
    await session.flow.consent();
    const paired = await session.flow.accept();
    if (!paired.ok) throw new Error(`pairing failed: ${paired.failure.type}`);
    line(`   session ${paired.session.sessionId.slice(0, 8)}  attempt ${paired.session.attemptId}`);

    title('2. Submit with nothing on the delivery branch: refused, nothing is frozen');
    await control('/__mock/attempt', { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: false });
    line(`   ${describeOutcome(await submit.run())}`);

    title('3. The backend is disabled (503 assessment-disabled): unavailable, nothing is frozen');
    await control('/__mock/attempt', { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: true });
    await control('/__mock/mode', { mode: 'assessment-disabled' });
    line(`   ${describeOutcome(await submit.run())}`);
    await control('/__mock/mode', { mode: 'normal' });

    title('3b. The gateway fallback (503 service-unavailable): unconfirmed, it may have frozen');
    await control('/__mock/mode', { mode: 'gateway-503', times: 1 });
    line(`   ${describeOutcome(await submit.run())}`);

    title('4. Submit: the server freezes its own head (no sha is sent)');
    line(`   ${describeOutcome(await submit.run())}`);

    title('5. Submit again: idempotent, the existing freeze comes back');
    line(`   ${describeOutcome(await submit.run())}`);

    const events = mock.events().filter((event) => event.type === 'ATTEMPT_FROZEN');
    line();
    line(`Server recorded ${events.length} ATTEMPT_FROZEN event(s).`);
    line('Demo finished.');
  } finally {
    await mock.close();
  }
}

main().catch((error: unknown) => {
  process.stderr.write(
    `${error instanceof Error ? (error.stack ?? error.message) : String(error)}\n`,
  );
  process.exitCode = 1;
});
