/**
 * Headless demo of pairing, consent and token renewal (DSK-001, DSK-003, DSK-004, DSK-006, DSK-009):
 * `npm run demo:pairing` (no Docker, no Electron, no internet).
 *
 * It starts the Session API mock in this process and drives the REAL client code against it: the
 * core use cases (PairingFlow, SessionTokenKeeper, Logout), the fetch adapter, the Ed25519 device
 * key of the app and the real consent text. Only the OS keychain is replaced by memory storage.
 * Secrets are never printed: tokens appear as a short fingerprint.
 */
import { createHash, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { resolve } from 'node:path';
import { createAssessmentSession, type SessionState } from '@tpi/core';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  pairingCodeResponseFromWire,
  pairingCodeResponseSchema,
} from '@tpi/contracts';
import { createMemoryStorage } from '../../../packages/core/src/testing/fakes';
import { createMockServer, DEFAULT_ATTEMPT_ID } from '../../../mock-server/src/server';
import { createHttpSessionApi } from '../src/main/adapters/session-api-http';
import { createNodeDeviceCrypto, keyIdOf } from '../src/main/adapters/node-device-crypto';
import { createConsentText } from '../src/main/consent-text';

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};
const fingerprint = (secret: string | undefined): string =>
  secret === undefined
    ? '(none)'
    : `${createHash('sha256').update(secret).digest('hex').slice(0, 8)}... (${secret.length} chars, redacted)`;
const describeState = (state: SessionState): string => {
  switch (state.kind) {
    case 'active':
      return `active  session=${state.sessionId.slice(0, 8)}  expiresAt=${state.expiresAt}  renewal=${state.renewal}`;
    case 'lost':
      return `lost(${state.reason})`;
    case 'pairing':
      return `pairing(${state.phase})`;
    case 'blocked':
      return `blocked(${state.appVersion})`;
    case 'unpaired':
      return state.failure === undefined ? 'unpaired' : `unpaired  failure=${state.failure.type}`;
  }
};

async function main(): Promise<void> {
  const mock = createMockServer({ port: 0 });
  await mock.listen();
  try {
    const base = mock.baseUrl();
    const control = async (path: string, body?: unknown): Promise<unknown> => {
      const response = await fetch(`${base}${path}`, {
        method: body === undefined ? 'GET' : 'POST',
        ...(body === undefined ? {} : { body: JSON.stringify(body) }),
      });
      return response.json();
    };

    // The client: real adapters, memory storage, and a scheduler that records instead of waiting 22 min.
    const storage = createMemoryStorage();
    let nextRenewalInMs: number | undefined;
    // Run from the repository root (`npm run demo:pairing`).
    const consentPath = resolve('apps', 'desktop', 'src', 'main', 'consent', 'consent-2026-1.md');
    const consentText = readFileSync(consentPath, 'utf8');
    const session = createAssessmentSession({
      api: createHttpSessionApi({ baseUrl: base }),
      storage,
      crypto: createNodeDeviceCrypto(),
      consentText: createConsentText({ version: '2026-1', text: consentText }),
      clock: { nowMs: () => Date.now(), monotonicMs: () => performance.now() },
      schedule: (_callback, delayMs) => {
        nextRenewalInMs = delayMs;
        return () => {
          nextRenewalInMs = undefined;
        };
      },
      random: () => 0.5,
      newInstallId: () => randomUUID(),
      appVersion: '1.0.0',
      os: 'Demo OS',
      onWarning: (message) => {
        line(`   [warning] ${message}`);
      },
    });
    session.state.subscribe((state) => {
      line(`   state -> ${describeState(state)}`);
    });

    const webSideCode = async (): Promise<string> => {
      const response = await fetch(
        `${base}/api/practical-challenge/assessment/attempts/${DEFAULT_ATTEMPT_ID}/pairing-codes`,
        { method: 'POST' },
      );
      // The route answers snake_case: read it through the app's own wire mapper, never raw fields.
      const body = pairingCodeResponseSchema.parse(
        pairingCodeResponseFromWire(await response.json()),
      );
      line(
        `   web side: POST .../attempts/${DEFAULT_ATTEMPT_ID}/pairing-codes -> ${response.status}`,
      );
      line(`   launchUri ${body.launchUri}  (expires ${body.expiresAt})`);
      return body.launchUri;
    };

    title('1. The web page issues a pairing code and the browser opens the link');
    const link = await webSideCode();

    title('2. The app parses the link and shows the consent (nothing is sent yet)');
    const requestsBefore = mock.requests().length;
    const begun = session.flow.begin(link);
    line(`   begin(link) ok=${begun.ok}`);
    const consent = await session.flow.consent();
    line(`   consent version=${consent.version}  textHash=${consent.textHash.slice(0, 16)}...`);
    line(
      `   requests to the server since the link arrived: ${mock.requests().length - requestsBefore}`,
    );

    title('3. The student accepts: exchange, device key, token stored');
    const outcome = await session.flow.accept();
    if (!outcome.ok) {
      throw new Error(`pairing failed: ${outcome.failure.type}`);
    }
    const stored = storage.snapshot();
    line(`   sessionId   ${outcome.session.sessionId}`);
    line(`   expiresAt   ${outcome.session.expiresAt}`);
    line(
      `   keyId       ${outcome.session.keyId.slice(0, 16)}...  (matches the local key: ${outcome.session.keyId === keyIdOf(stored.deviceKey?.publicKey ?? '')})`,
    );
    line(`   installId   ${stored.installId}`);
    line(`   token       ${fingerprint(stored.token)}`);
    line(`   stack       ${JSON.stringify(outcome.session.stack).slice(0, 70)}...`);
    line(`   next renewal scheduled in ${((nextRenewalInMs ?? 0) / 60_000).toFixed(1)} min`);
    const serverView = (await control('/__mock/state')) as {
      sessions: { state: string; keyId: string; installId: string }[];
      events: { type: string; payload: Record<string, string> }[];
    };
    line(
      `   server sees: ${JSON.stringify(serverView.sessions[0]?.state)} session, installId ${serverView.sessions[0]?.installId}`,
    );
    line(`   server events: ${serverView.events.map((e) => e.type).join(', ')}`);

    title('4. Forced renewal: real Ed25519 signature, new token, new expiry');
    const before = stored.token;
    const renewed = await session.keeper.refreshNow();
    line(`   outcome     ${JSON.stringify(renewed)}`);
    line(`   old token   ${fingerprint(before)}`);
    line(`   new token   ${fingerprint(storage.snapshot().token)}`);
    line(`   skew estimate (server - PC): ${session.serverClock.skewMs()} ms`);
    const ping = async (token: string | undefined): Promise<number> =>
      (
        await fetch(
          `${base}/api/practical-challenge/assessment/sessions/${outcome.session.sessionId}/dev/ping`,
          {
            headers: {
              Authorization: `Bearer ${token ?? ''}`,
              [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
            },
          },
        )
      ).status;
    line(`   old token still works during the 60 s overlap: HTTP ${await ping(before)}`);

    title('5. Backend under pressure: rate limit with Retry-After, then assessment-disabled');
    await control('/__mock/mode', { mode: 'rate-limited', retryAfterSec: 7, times: 1 });
    const limited = await session.keeper.refreshNow();
    line(
      `   rate-limited (Retry-After 7): ${JSON.stringify(limited)}  state=${session.state.get().kind}`,
    );
    await control('/__mock/mode', { mode: 'assessment-disabled' });
    const disabled = await session.keeper.refreshNow();
    line(`   assessment-disabled:          ${JSON.stringify(disabled)}`);
    line(
      `   token kept: ${storage.snapshot().token !== undefined}  state=${session.state.get().kind}`,
    );
    await control('/__mock/mode', { mode: 'normal' });
    const recovered = await session.keeper.refreshNow();
    line(`   back to normal:               ${JSON.stringify(recovered)}`);

    title('5b. The API gateway fails by itself: 503 then recovery, 429 with Retry-After, 404');
    const tokenBeforeGateway = storage.snapshot().token;
    const nextRetry = (): string => `${((nextRenewalInMs ?? 0) / 1000).toFixed(1)} s`;
    const sessionView = (): string => {
      const state = session.state.get();
      return state.kind === 'active' ? `active renewal=${state.renewal}` : state.kind;
    };
    const tokenKept = (): boolean => storage.snapshot().token !== undefined;

    line('   gateway 503 service-unavailable (Retry-After 3) for the next 2 requests:');
    await control('/__mock/mode', { mode: 'gateway-503', retryAfterSec: 3, times: 2 });
    for (const attempt of [1, 2]) {
      const failed = await session.keeper.refreshNow();
      line(
        `     renewal ${attempt}: ${JSON.stringify(failed)}  next try in ${nextRetry()}  token kept: ${tokenKept()}  ${sessionView()}`,
      );
    }
    const afterGateway = await session.keeper.refreshNow();
    line(`     renewal 3: ${JSON.stringify(afterGateway)}  ${sessionView()}`);
    line(
      `     token changed only on the success: ${storage.snapshot().token !== tokenBeforeGateway}`,
    );

    line('   gateway 429 too-many-attempts (Retry-After 12), once:');
    await control('/__mock/mode', { mode: 'gateway-429', retryAfterSec: 12, times: 1 });
    const throttled = await session.keeper.refreshNow();
    line(
      `     renewal: ${JSON.stringify(throttled)}  (>= 12000 ms: Retry-After plus jitter)  token kept: ${tokenKept()}`,
    );
    const afterThrottle = await session.keeper.refreshNow();
    line(`     next renewal, once that wait is over: ${JSON.stringify(afterThrottle)}`);

    line('   gateway 404 route-not-found (the backend route is not deployed):');
    await control('/__mock/mode', { mode: 'gateway-404' });
    const missing = await session.keeper.refreshNow();
    line(
      `     renewal: ${JSON.stringify(missing)}  token kept: ${tokenKept()}  ${sessionView()}  (not a lost session)`,
    );
    await control('/__mock/mode', { mode: 'normal' });
    const routeBack = await session.keeper.refreshNow();
    line(`     route back: ${JSON.stringify(routeBack)}  ${sessionView()}`);

    title(
      '6. The session is revoked on the server: state lost, token and key wiped, installId kept',
    );
    const installId = storage.snapshot().installId;
    await control('/__mock/mode', { mode: 'session-revoked' });
    const lost = await session.keeper.refreshNow();
    line(`   outcome     ${JSON.stringify(lost)}`);
    const after = storage.snapshot();
    line(
      `   token ${fingerprint(after.token)}  deviceKey ${after.deviceKey === undefined ? '(wiped)' : 'STILL THERE'}  installId kept: ${after.installId === installId}`,
    );
    line('   no automatic reconnection (decision B): the student opens the web page again');

    title('7. Second pairing: same installId, a NEW device key; then logout');
    const secondLink = await webSideCode();
    session.flow.begin(secondLink);
    const second = await session.flow.accept();
    if (!second.ok) {
      throw new Error(`second pairing failed: ${second.failure.type}`);
    }
    const serverSessions = (
      (await control('/__mock/state')) as { sessions: { keyId: string; installId: string }[] }
    ).sessions;
    line(
      `   server: installId equal across sessions = ${serverSessions[0]?.installId === serverSessions[1]?.installId}, keyId equal = ${serverSessions[0]?.keyId === serverSessions[1]?.keyId}`,
    );
    const result = await session.logout.run();
    const wiped = storage.snapshot();
    line(`   logout      ${JSON.stringify(result)}`);
    line(
      `   token ${fingerprint(wiped.token)}  deviceKey ${wiped.deviceKey === undefined ? '(wiped)' : 'STILL THERE'}  installId kept: ${wiped.installId === installId}`,
    );
    const finalState = (await control('/__mock/state')) as { sessions: { state: string }[] };
    line(`   server session states: ${finalState.sessions.map((s) => s.state).join(', ')}`);

    title('8. Decline: nothing is sent');
    const link3 = await webSideCode();
    const requests = mock.requests().length;
    session.flow.begin(link3);
    session.flow.decline();
    line(`   requests to the server after decline: ${mock.requests().length - requests}`);

    title('9. Expired code: the student is told to request a new one');
    const link4 = await webSideCode();
    await control('/__mock/clock', { offsetMs: 6 * 60_000 });
    session.flow.begin(link4);
    const expired = await session.flow.accept();
    line(`   ${expired.ok ? 'unexpected success' : expired.failure.message}`);

    line();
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
