/**
 * L1 integration test for microVM runtime flow (DSK-035..DSK-042).
 *
 * Exercises the end-to-end VM flow without Docker:
 * 1. Pairing & Consent against mock-server over localhost
 * 2. Setup orchestration in VM mode using FakeGuest and VM adapters
 * 3. Workbench file operations & run execution over the guest multiplexed channel
 * 4. Signed assessment telemetry batch generation and ingestion
 * 5. Attempt submission and freeze against mock-server
 */
import { randomUUID } from 'node:crypto';
import { afterEach, describe, expect, it } from 'vitest';
import {
  ASSESSMENT_CONTRACT_VERSION,
  parseStack,
  submitPath,
  type AssessmentBatch,
  type ClientEventEnvelope,
  type Digest,
  type Stack,
} from '@tpi/contracts';
import {
  ASSESSMENT_GENESIS_HASH,
  createAssessmentEvent,
  createSignedAssessmentBatch,
} from '@tpi/core/assessment-telemetry';
import {
  createAssessmentSession,
  createCancellationToken,
  createFakeGuestVm,
  createSetupOrchestrator,
  createSubmit,
  type FakeGuestVm,
  type FakeGuestVmChannel,
  type GuestVmFrame,
  type StepOutcome,
} from '@tpi/core';
import { createMemoryStorage } from '../../../../packages/core/src/testing/fakes';
import { createMemorySetupStore } from '../../../../packages/core/src/testing/setup-fakes';
import { createNodeDeviceCrypto } from './adapters/node-device-crypto';
import { createHttpSessionApi } from './adapters/session-api-http';
import { createHttpSubmitApi } from './adapters/submit-api-http';
import { AssessmentTelemetryTransport } from './adapters/assessment-telemetry-transport';
import { createConsentText } from './consent-text';
import { createVmWorkspaceProvider } from './adapters/vm-workspace-provider';
import { createVmRepositoryProvisioner } from './adapters/vm-repository-provisioner';
import { createVmToolchainExecutor } from './adapters/vm-toolchain-executor';
import { FakeGuest } from '../../../../tools/fake-guest/src/fake-guest';
import {
  DEFAULT_ATTEMPT_ID,
  createMockServer,
  type MockServer,
} from '../../../../mock-server/src/server';

const GUEST_DIGEST: Digest =
  'sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5';

interface VmTestHarness {
  readonly mock: MockServer;
  readonly guestVm: FakeGuestVm;
  readonly fakeGuest: FakeGuest;
  readonly storage: ReturnType<typeof createMemoryStorage>;
  readonly session: ReturnType<typeof createAssessmentSession>;
  readonly pairAndConsent: () => Promise<void>;
}

function attachFakeGuestToChannel(channel: FakeGuestVmChannel, guest: FakeGuest): void {
  const originalSend = channel.send.bind(channel);
  channel.send = (frame) => {
    void originalSend(frame);
    const line = typeof frame === 'string' ? frame : JSON.stringify(frame);
    const responses = guest.processLine(line);
    if (responses) {
      for (const resp of responses) {
        const parsed = JSON.parse(resp) as GuestVmFrame;
        channel.receiveFrame(parsed);
      }
    }
  };
}

async function createVmHarness(): Promise<VmTestHarness> {
  const mock = createMockServer({ port: 0, deliverAttemptId: true });
  await mock.listen();

  const fakeGuest = new FakeGuest({
    initialFiles: {
      'src/App.java': 'public class App { public static void main(String[] args) {} }',
      'pom.xml': '<project></project>',
    },
  });

  const guestVm = createFakeGuestVm('healthy');

  // Intercept any channel requested on guestVm to attach fakeGuest
  const originalChannel = guestVm.channel.bind(guestVm);
  guestVm.channel = (vmId: string) => {
    const chan = originalChannel(vmId) as FakeGuestVmChannel;
    attachFakeGuestToChannel(chan, fakeGuest);
    return chan;
  };

  const storage = createMemoryStorage();
  const crypto = createNodeDeviceCrypto();
  const session = createAssessmentSession({
    api: createHttpSessionApi({ baseUrl: mock.baseUrl() }),
    storage,
    crypto,
    consentText: createConsentText({ version: '2026-1', text: 'TPI MicroVM Assessment Consent' }),
    clock: { nowMs: () => Date.now(), monotonicMs: () => performance.now() },
    schedule: (fn, delay) => {
      const t = setTimeout(fn, delay);
      return () => {
        clearTimeout(t);
      };
    },
    random: () => 0.5,
    newInstallId: () => randomUUID(),
    appVersion: '1.0.0-vm',
    os: 'Linux x86_64 microVM',
    onWarning: () => undefined,
  });

  const pairAndConsent = async (): Promise<void> => {
    const { launchUri } = mock.issuePairingCode(DEFAULT_ATTEMPT_ID);
    const beginRes = session.flow.begin(launchUri);
    expect(beginRes.ok).toBe(true);
    await session.flow.accept();
  };

  return {
    mock,
    guestVm,
    fakeGuest,
    storage,
    session,
    pairAndConsent,
  };
}

describe('L1 microVM integration flow (DSK-035..DSK-042)', () => {
  let harness: VmTestHarness | undefined;

  afterEach(async () => {
    if (harness) {
      await harness.mock.close();
      harness = undefined;
    }
  });

  it('runs complete L1 flow: pairing -> consent -> setup -> workbench -> telemetry -> submit', async () => {
    harness = await createVmHarness();
    const { mock, guestVm, fakeGuest, storage, session, pairAndConsent } = harness;

    // -------------------------------------------------------------------------
    // Phase 1: Pairing & Consent against mock-server
    // -------------------------------------------------------------------------
    await pairAndConsent();

    const stored = await storage.getSession();
    expect(stored).toBeDefined();
    if (stored === undefined) throw new Error('Stored session missing');
    expect(stored.attemptId).toBe(DEFAULT_ATTEMPT_ID);
    expect(stored.sessionId).toBeDefined();
    const sessionId = stored.sessionId;
    const vmId = `vm-${sessionId}`;

    // -------------------------------------------------------------------------
    // Phase 2: Setup orchestration using VM adapters
    // -------------------------------------------------------------------------
    const workspaceProvider = createVmWorkspaceProvider({
      guestVm,
      generateSecret: () => 'vm-test-secret',
    });
    const repositoryProvisioner = createVmRepositoryProvisioner({
      guestVm,
    });
    const toolchainExecutor = createVmToolchainExecutor({
      guestVm,
    });

    const setupStore = createMemorySetupStore();
    const orchestrator = createSetupOrchestrator({
      session: session.state,
      paired: { load: () => storage.getSession() },
      checksPassed: () => true,
      steps: {
        images: {
          run: (): Promise<StepOutcome> =>
            Promise.resolve({
              kind: 'done',
              images: [
                {
                  reference: `tpi-guest@${GUEST_DIGEST}`,
                  digest: GUEST_DIGEST,
                  role: 'ide',
                  origin: 'registry',
                  pulled: false,
                },
              ],
            }),
        },
        workspace: {
          run: async () => {
            const prepared = await workspaceProvider.prepare({ sessionId });
            return {
              kind: 'done',
              workspace: {
                sessionId: prepared.sessionId,
                attemptKey: prepared.attemptKey,
                volume: prepared.volume,
                ideImage: prepared.ideImage,
              },
            };
          },
        },
        repository: {
          run: async (context) => {
            const outcome = await repositoryProvisioner.provision(
              {
                sessionId: context.sessionId,
                attemptKey: context.workspace?.attemptKey ?? `s-${context.sessionId}`,
                credentials: { token: (min) => session.keeper.token(min) },
                repo: context.repo,
                workspace: {
                  volume: context.workspace?.volume ?? `vm-ws-s-${context.sessionId}`,
                  mountPath: '/workspace',
                  owner: { uid: 1000, gid: 1000 },
                },
                context: {
                  engine: {} as never,
                  ideImage: { repository: 'tpi-guest', digest: GUEST_DIGEST },
                  backendOrigin: mock.baseUrl(),
                  packaged: false,
                },
              },
              {
                signal: createCancellationToken(),
                onProgress: () => undefined,
              },
            );
            if (outcome.kind === 'provisioned' || outcome.kind === 'already-present') {
              return { kind: 'done' };
            }
            return {
              kind: 'failed',
              failure: { reason: outcome.reason, failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
            };
          },
        },
        editor: {
          run: async () => {
            const handle = await workspaceProvider.launch(sessionId);
            expect(handle.runtime).toBe('vm');
            expect(handle.secret).toBe('vm-test-secret');
            return { kind: 'done' };
          },
        },
        report: {
          run: () => Promise.resolve({ kind: 'done' }),
        },
      },
      cleanup: {
        shutdown: async (sid) => {
          await workspaceProvider.shutdown(sid);
        },
      },
      store: setupStore,
      hashText: () => '0'.repeat(64),
      now: () => Date.now(),
      schedule: () => () => undefined,
      random: () => 0.5,
      onWarning: () => undefined,
    });

    await orchestrator.start();
    await orchestrator.whenSettled();
    expect(orchestrator.view().state).toBe('ready');

    // Confirm that repository provisioning created .tpi-ready in FakeGuest FS
    const readyFile = fakeGuest.fs.read('.tpi-ready');
    const marker = JSON.parse(readyFile?.content ?? '{}') as { version?: number; branch?: string };
    expect(marker).toMatchObject({ version: 1, branch: 'main' });

    // -------------------------------------------------------------------------
    // Phase 3: Workbench operations over guest channel (FS & Runner)
    // -------------------------------------------------------------------------
    const channel = guestVm.channel(vmId);

    // 3a. Workbench File Read
    let readFileResult: string | undefined;
    const readReqId = randomUUID();
    const readDone = new Promise<void>((resolve) => {
      const unsub = channel.onMessage((frame) => {
        if (frame.s === 'fs' && frame.id === readReqId && frame.t === 'read-result') {
          readFileResult = frame['text'] as string | undefined;
          unsub();
          resolve();
        }
      });
    });
    void channel.send({ v: 1, s: 'fs', t: 'read', id: readReqId, path: 'src/App.java' });
    await readDone;
    expect(readFileResult).toContain('public class App');

    // 3b. Workbench File Write
    const writeReqId = randomUUID();
    const updatedContent = 'public class App { /* updated in workbench */ }';
    const writeDone = new Promise<void>((resolve) => {
      const unsub = channel.onMessage((frame) => {
        if (frame.s === 'fs' && frame.id === writeReqId && frame.t === 'write-result') {
          expect(frame['ok']).toBe(true);
          unsub();
          resolve();
        }
      });
    });
    void channel.send({
      v: 1,
      s: 'fs',
      t: 'write',
      id: writeReqId,
      path: 'src/App.java',
      text: updatedContent,
    });
    await writeDone;
    expect(fakeGuest.fs.read('src/App.java')?.content).toBe(updatedContent);

    // 3c. Workbench Toolchain Run execution
    const parsedStack = parseStack(stored.stack);
    expect(parsedStack.ok).toBe(true);
    if (!parsedStack.ok) throw new Error('Stack failed to parse');
    const stack: Stack = parsedStack.value;
    const firstToolchain = stack.toolchains[0];
    if (firstToolchain === undefined) throw new Error('Toolchain missing in delivered stack');
    const logs: string[] = [];
    const execution = await toolchainExecutor.start(
      {
        sessionId,
        runId: 'run-vm-1',
        kind: 'BUILD',
        toolchain: firstToolchain,
        command: ['mvn', 'test'],
        workdir: '/workspace',
        egress: { mode: 'NONE' },
        services: [],
        ports: [],
      },
      (chunk) => logs.push(chunk.text),
    );
    const outcome = await execution.finished;
    expect(outcome.exitCode).toBe(0);
    expect(outcome.oomKilled).toBe(false);
    expect(logs.some((line) => line.includes('BUILD SUCCESS'))).toBe(true);

    // -------------------------------------------------------------------------
    // Phase 4: Signed Assessment Telemetry Batch ingestion
    // -------------------------------------------------------------------------
    const transport = new AssessmentTelemetryTransport({
      apiGatewayUrl: mock.baseUrl(),
      getSessionToken: () => storage.getSessionToken(),
      contractVersion: ASSESSMENT_CONTRACT_VERSION,
    });

    const deviceKey = await storage.getDeviceKey();
    expect(deviceKey).toBeDefined();
    if (deviceKey === undefined) throw new Error('Device key missing');

    const telemetryEvents: ClientEventEnvelope[] = [
      createAssessmentEvent(
        {
          eventId: randomUUID(),
          sessionId,
          clientTs: new Date().toISOString(),
          type: 'RUN_TEST',
          typeVersion: 1,
          payload: { runId: 'run-vm-1', exitCode: 0 },
          source: 'RUNNER',
        },
        1,
        ASSESSMENT_GENESIS_HASH,
      ),
    ];

    const signedBatch: AssessmentBatch = createSignedAssessmentBatch({
      sessionId,
      events: telemetryEvents,
      prevReceiptHash: '0'.repeat(64),
      clientSentAt: new Date().toISOString(),
      key: {
        keyId: stored.keyId,
        privateKeyPkcs8Base64: deviceKey.privateKey,
      },
    });

    const receipt = await transport.sendBatch({ body: signedBatch });
    expect(receipt.accepted).toBe(true);
    if (receipt.accepted) {
      expect(receipt.batchId).toBe(signedBatch.batchId);
      expect(receipt.nextExpectedSeq).toBe(2);
    }

    const acceptedTelemetry = mock.events().filter((ev) => ev.type === 'TELEMETRY_BATCH_ACCEPTED');
    expect(acceptedTelemetry.length).toBeGreaterThanOrEqual(1);

    // -------------------------------------------------------------------------
    // Phase 5: Submit and Freeze
    // -------------------------------------------------------------------------
    const submit = createSubmit({
      api: createHttpSubmitApi({ baseUrl: mock.baseUrl() }),
      tokens: { token: (min) => session.keeper.token(min) },
      attemptId: async () => (await storage.getSession())?.attemptId,
      sessionId: async () => (await storage.getSession())?.sessionId,
      branch: async () => (await storage.getSession())?.repo.branch,
      flushTelemetry: () => Promise.resolve(true),
      pushAttempt: () => Promise.resolve(true),
      commitWorkingTree: () => Promise.resolve({ kind: 'clean' }),
      proof: (sessionId) => session.signSubmit(sessionId),
      observeServerTime: (serverDateMs) => {
        session.serverClock.observe(serverDateMs);
      },
    });

    const submitOutcome = await submit.run();
    expect(submitOutcome).toMatchObject({
      kind: 'submitted',
      submission: {
        attemptId: DEFAULT_ATTEMPT_ID,
        mode: 'MANUAL',
        alreadyFrozen: false,
      },
    });

    const freezeEvents = mock.events().filter((ev) => ev.type === 'ATTEMPT_FROZEN');
    expect(freezeEvents).toHaveLength(1);

    const submitRequests = mock
      .requests()
      .filter((req) => req.path === submitPath(DEFAULT_ATTEMPT_ID));
    expect(submitRequests).toHaveLength(1);
  });
});
