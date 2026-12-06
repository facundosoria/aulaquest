import { describe, expect, it, vi } from 'vitest';
import { parseStack, type RunEvent, type Stack } from '@tpi/contracts';
import {
  createFakeGuestVm,
  createRunnerService,
  type FakeGuestVmChannel,
  type GuestVmFrame,
  type ToolchainRunSpec,
} from '@tpi/core';
import { FakeGuest } from '../../../../../tools/fake-guest/src/fake-guest';
import { createVmToolchainExecutor } from './vm-toolchain-executor';
import { allowDeclaredNodePorts } from './vm-declared-ports';

const DIGEST = `sha256:${'c'.repeat(64)}`;

function nodeStack(ports: unknown[] = []): Stack {
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'node',
        image: `node@${DIGEST}`,
        workdir: '/workspace',
        kinds: ['BUILD', 'TEST', 'RUN'],
        limits: { cpus: 1, memoryMb: 512, timeoutSec: 60, pids: 128 },
      },
    ],
    ports,
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
}

/** Routes every frame the host sends into the fake guest and feeds its replies back (as l1 does). */
function attachFakeGuest(channel: FakeGuestVmChannel, guest: FakeGuest): void {
  const originalSend = channel.send.bind(channel);
  channel.send = (frame) => {
    void originalSend(frame);
    const replies = guest.processLine(JSON.stringify(frame)) ?? [];
    for (const reply of replies) channel.receiveFrame(JSON.parse(reply) as GuestVmFrame);
  };
}

async function harness(stack: Stack = nodeStack()) {
  const guest = new FakeGuest();
  const guestVm = createFakeGuestVm('healthy');
  await guestVm.start({ sessionId: 's1' });
  const channel = guestVm.getChannel('vm-s1');
  attachFakeGuest(channel, guest);

  const executor = createVmToolchainExecutor({ guestVm });
  const events: RunEvent[] = [];
  let counter = 0;
  const service = createRunnerService({
    sessionId: 's1',
    stack,
    workspaceRoot: '/workspace',
    executor,
    clock: { monotonicMs: () => Date.now() },
    schedule: () => () => undefined,
    newRunId: () => `run-${String((counter += 1))}`,
    onRunEvent: (event) => events.push(event),
  });
  return { guestVm, channel, executor, service, events };
}

function submitOk(
  service: ReturnType<typeof createRunnerService>,
  kind: 'BUILD' | 'TEST' | 'RUN',
  command: string[],
) {
  const started = service.submit({ alias: 'node', kind, command, cwd: '/workspace' });
  if (!started.ok) throw new Error(`submit rejected: ${JSON.stringify(started.error)}`);
  return started.value;
}

describe('node toolchain through the VM runner (fake guest, C2/C5)', () => {
  it('runs a node build in the guest with an explicit node toolchain line', async () => {
    const { channel, service } = await harness();

    const result = await submitOk(service, 'BUILD', ['npm', 'run', 'build']).finished;

    expect(channel.sentFrames).toContainEqual(
      expect.objectContaining({
        s: 'runner',
        t: 'exec',
        line: 'tpi-run build --toolchain node',
        toolchain: 'node',
      }),
    );
    expect(result).toMatchObject({ exitCode: 0, terminatedBy: 'EXIT' });
  });

  it('reports the vitest summary of a node test run in RUN_FINISHED', async () => {
    const { service, events } = await harness();

    const result = await submitOk(service, 'TEST', ['npm', 'test']).finished;

    expect(result).toMatchObject({ exitCode: 0, terminatedBy: 'EXIT' });
    expect(events.find((event) => event.type === 'RUN_FINISHED')).toMatchObject({
      payload: { testSummary: { passed: 2, failed: 0, skipped: 0 } },
    });
  });

  it('starts a node run that owns a declared port as a server (network alias set)', async () => {
    const stack = nodeStack([
      { name: 'app', containerPort: 5173, hostPort: 5173, protocol: 'tcp', toolchain: 'node' },
    ]);
    const { executor, service } = await harness(stack);
    const start = vi.spyOn(executor, 'start');

    await submitOk(service, 'RUN', ['npm', 'start']).finished;

    const spec = start.mock.calls[0]?.[0] as ToolchainRunSpec;
    expect(spec.kind).toBe('RUN');
    expect(spec.networkAlias).toBe('node');
  });

  it('sends the allow frame for the declared node port before the first run', async () => {
    const stack = nodeStack([
      { name: 'app', containerPort: 5173, hostPort: 5173, protocol: 'tcp', toolchain: 'node' },
    ]);
    const { guestVm, channel } = await harness(stack);

    await allowDeclaredNodePorts({ guestVm, vmId: 'vm-s1', stack });

    expect(channel.sentFrames).toContainEqual(
      expect.objectContaining({ s: 'port', t: 'allow', ports: [5173] }),
    );
  });
});
