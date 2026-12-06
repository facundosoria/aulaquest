/**
 * The telemetry path of the practical challenge, end to end against the mock over localhost: the
 * REAL client code (pairing, the Ed25519 device key, the CON-202 event chain, the JCS batch hash and
 * signature and the fetch transport) drives the mock's ingestion of `POST .../{id}/batches`. No
 * Docker, no Electron: only the OS keychain and the timers are replaced (memory storage).
 *
 * The queue/sequencer live in the telemetry agent (which needs a container); this e2e covers the
 * wire/signing layer the agent uses, which is what the mock ingests.
 */
import { randomUUID } from 'node:crypto';
import { afterEach, describe, expect, it } from 'vitest';
import {
  ASSESSMENT_CONTRACT_VERSION,
  type AssessmentBatch,
  type ClientEventEnvelope,
} from '@tpi/contracts';
import {
  ASSESSMENT_GENESIS_HASH,
  createAssessmentEvent,
  createSignedAssessmentBatch,
} from '@tpi/core/assessment-telemetry';
import { AssessmentTelemetryTransport } from '../../apps/desktop/src/main/adapters/assessment-telemetry-transport';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import { http, startWorld, stopAllMocks } from './support';

afterEach(stopAllMocks);

async function setup() {
  const world = await startWorld();
  const client = world.client();
  const link = () => world.mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
  const pair = async () => {
    expect(client.session.flow.begin(link()).ok).toBe(true);
    return client.session.flow.accept();
  };
  return { world, mock: world.mock, ...client, pair };
}

type Harness = Awaited<ReturnType<typeof setup>>;

async function sessionIdOf(t: Harness): Promise<string> {
  const session = await t.storage.getSession();
  if (session === undefined) throw new Error('the pairing stored no session');
  return session.sessionId;
}

/** The real transport pointed at the mock, with the token the session keeper holds. */
function transportFor(t: Harness): AssessmentTelemetryTransport {
  return new AssessmentTelemetryTransport({
    apiGatewayUrl: t.mock.baseUrl(),
    getSessionToken: () => t.storage.getSessionToken(),
    contractVersion: ASSESSMENT_CONTRACT_VERSION,
  });
}

/** A signed CON-202 batch for `sessionId`, built with the real event chain and device key. */
function buildBatch(
  t: Harness,
  sessionId: string,
  options: { readonly first?: number; readonly count?: number; readonly prevReceiptHash: string },
): AssessmentBatch {
  const snapshot = t.storage.snapshot();
  const session = snapshot.session;
  const deviceKey = snapshot.deviceKey;
  if (session === undefined || deviceKey === undefined) {
    throw new Error('the pairing stored no session or device key');
  }
  const events: ClientEventEnvelope[] = [];
  let prevHash = ASSESSMENT_GENESIS_HASH;
  const first = options.first ?? 1;
  const count = options.count ?? 1;
  for (let index = 0; index < count; index += 1) {
    const event = createAssessmentEvent(
      {
        eventId: randomUUID(),
        sessionId,
        clientTs: new Date().toISOString(),
        type: 'RUN_TEST',
        typeVersion: 1,
        payload: { index },
        source: 'RUNNER',
      },
      first + index,
      prevHash,
    );
    events.push(event);
    prevHash = event.hash;
  }
  return createSignedAssessmentBatch({
    sessionId,
    events,
    prevReceiptHash: options.prevReceiptHash,
    clientSentAt: new Date().toISOString(),
    key: { keyId: session.keyId, privateKeyPkcs8Base64: deviceKey.privateKey },
  });
}

const ingestions = (t: Harness): number =>
  t.mock.events().filter((event) => event.type === 'TELEMETRY_BATCH_ACCEPTED').length;

describe('telemetry ingestion against the mock (CON-202, CON-203)', () => {
  it('ingests a signed batch and answers the receipt of the sequence window', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const body = buildBatch(t, sessionId, { prevReceiptHash: ASSESSMENT_GENESIS_HASH });

    const ack = await transportFor(t).sendBatch({ body });

    expect(ack.accepted).toBe(true);
    if (!ack.accepted) throw new Error('expected an accepted batch');
    expect(ack.batchId).toBe(body.batchId);
    expect(ack.acceptedFirstSeq).toBe(body.firstSeq);
    expect(ack.acceptedLastSeq).toBe(body.lastSeq);
    expect(ack.nextExpectedSeq).toBe(body.lastSeq + 1);
    expect(ack.sessionState).toBe('ACTIVE');
    expect(ack.heartbeatIntervalSec).toBe(20);
    expect(ack.verdicts).toEqual([]);
    expect(ack.serverHash).toMatch(/^[0-9a-f]{64}$/);
    expect(ingestions(t)).toBe(1);
  });

  it('accepts the next window and chains the receipt hash', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const transport = transportFor(t);

    const first = await transport.sendBatch({
      body: buildBatch(t, sessionId, {
        first: 1,
        count: 2,
        prevReceiptHash: ASSESSMENT_GENESIS_HASH,
      }),
    });
    if (!first.accepted) throw new Error('the first batch was refused');
    const second = await transport.sendBatch({
      body: buildBatch(t, sessionId, { first: 3, count: 2, prevReceiptHash: first.serverHash }),
    });

    expect(second.accepted).toBe(true);
    if (!second.accepted) throw new Error('the second batch was refused');
    expect(second.acceptedFirstSeq).toBe(3);
    expect(second.acceptedLastSeq).toBe(4);
    expect(second.nextExpectedSeq).toBe(5);
    expect(second.serverHash).not.toBe(first.serverHash);
    expect(ingestions(t)).toBe(2);
  });

  it('refuses a replay and echoes the resume anchors of the session', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const transport = transportFor(t);
    const body = buildBatch(t, sessionId, { prevReceiptHash: ASSESSMENT_GENESIS_HASH });

    const first = await transport.sendBatch({ body });
    if (!first.accepted) throw new Error('the first batch was refused');
    const replayed = await transport.sendBatch({ body });

    expect(replayed.accepted).toBe(false);
    if (replayed.accepted) throw new Error('the replay was accepted');
    expect(replayed.status).toBe(400);
    expect(replayed.problemType.endsWith('/malformed')).toBe(true);
    expect(replayed.lastAcceptedSeq).toBe(body.lastSeq);
    expect(replayed.lastAcceptedHash).toBe(body.events.at(-1)?.hash);
    expect(replayed.lastReceiptHash).toBe(first.serverHash);
    expect(ingestions(t)).toBe(1);
  });

  it('does not reach the network without a token', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: t.mock.baseUrl(),
      getSessionToken: () => Promise.resolve(undefined),
      contractVersion: ASSESSMENT_CONTRACT_VERSION,
    });

    const ack = await transport.sendBatch({
      body: buildBatch(t, sessionId, { prevReceiptHash: ASSESSMENT_GENESIS_HASH }),
    });

    expect(ack).toMatchObject({
      accepted: false,
      problemType: 'https://tpi.utn.frc/errors/session-revoked',
    });
    expect(t.mock.requests().some((request) => request.path.endsWith('/batches'))).toBe(false);
  });

  it('refuses a batch from a revoked session', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const body = buildBatch(t, sessionId, { prevReceiptHash: ASSESSMENT_GENESIS_HASH });
    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'session-revoked' } });

    const ack = await transportFor(t).sendBatch({ body });

    expect(ack.accepted).toBe(false);
    if (ack.accepted) throw new Error('a revoked session ingested a batch');
    expect(ack.status).toBe(401);
    expect(ack.problemType.endsWith('/session-revoked')).toBe(true);
    expect(ingestions(t)).toBe(0);
  });

  it('reports a gateway failure as retryable', async () => {
    const t = await setup();
    await t.pair();
    const sessionId = await sessionIdOf(t);
    const body = buildBatch(t, sessionId, { prevReceiptHash: ASSESSMENT_GENESIS_HASH });
    await http(t.mock, 'POST', '/__mock/mode', {
      body: { mode: 'gateway-503', retryAfterSec: 3, times: 1 },
    });

    const ack = await transportFor(t).sendBatch({ body });

    expect(ack.accepted).toBe(false);
    if (ack.accepted) throw new Error('a gateway failure ingested a batch');
    expect(ack.status).toBe(503);
    expect(ack.retryAfterSec).toBe(3);
    expect(ack.problemType.endsWith('/service-unavailable')).toBe(true);
    expect(ingestions(t)).toBe(0);
  });

  it('probes reachability through the public ping', async () => {
    const t = await setup();
    expect(await transportFor(t).isReachable()).toBe(true);
  });
});
