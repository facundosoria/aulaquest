import { describe, expect, it } from 'vitest';
import { parseStack } from '@tpi/contracts';
import { PortError, createFakeGuestVm } from '@tpi/core';
import { allowDeclaredNodePorts, nodeDeclaredPorts } from './vm-declared-ports';

const DIGEST = `sha256:${'b'.repeat(64)}`;

const MAVEN = {
  alias: 'maven',
  image: `maven@${DIGEST}`,
  workdir: '/workspace',
  kinds: ['BUILD', 'TEST'],
  limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
};
const NODE = {
  alias: 'node',
  image: `node@${DIGEST}`,
  workdir: '/workspace',
  kinds: ['BUILD', 'TEST', 'RUN'],
  limits: { cpus: 1.5, memoryMb: 1024, timeoutSec: 60, pids: 256 },
};

function stackWith({
  ports,
  toolchains = [MAVEN, NODE],
}: {
  ports: unknown[];
  toolchains?: unknown[];
}) {
  const parsed = parseStack({ schemaVersion: 1, toolchains, ports });
  if (!parsed.ok) throw new Error(`bad fixture: ${JSON.stringify(parsed.error)}`);
  return parsed.value;
}

const frontendPort = {
  name: 'frontend',
  containerPort: 4200,
  hostPort: 4200,
  protocol: 'tcp',
  toolchain: 'node',
};
const apiPort = {
  name: 'api',
  containerPort: 8080,
  hostPort: 8080,
  protocol: 'tcp',
  toolchain: 'maven',
};

describe('nodeDeclaredPorts', () => {
  it('returns the container ports declared for the node toolchain only', () => {
    const stack = stackWith({ ports: [frontendPort, apiPort] });

    expect(nodeDeclaredPorts(stack)).toEqual([4200]);
  });

  it('is empty when the stack declares no port for a node toolchain', () => {
    expect(nodeDeclaredPorts(stackWith({ ports: [apiPort] }))).toEqual([]);
  });
});

describe('allowDeclaredNodePorts', () => {
  it('sends the C1 allow frame with exactly the node ports of a composite session stack', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const stack = stackWith({ ports: [frontendPort, apiPort] });

    const ports = await allowDeclaredNodePorts({ guestVm, vmId: 'vm-s1', stack });

    expect(ports).toEqual([4200]);
    expect(guestVm.getChannel('vm-s1').sentFrames).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [4200] }),
    ]);
  });

  it('sends an empty allow when the stack declares no ports at all', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });

    const ports = await allowDeclaredNodePorts({
      guestVm,
      vmId: 'vm-s1',
      stack: stackWith({ ports: [] }),
    });

    expect(ports).toEqual([]);
    expect(guestVm.getChannel('vm-s1').sentFrames).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [] }),
    ]);
  });

  it('sends an empty allow when the session stack is not known (fail closed)', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });

    const ports = await allowDeclaredNodePorts({ guestVm, vmId: 'vm-s1', stack: undefined });

    expect(ports).toEqual([]);
    expect(guestVm.getChannel('vm-s1').sentFrames).toEqual([
      expect.objectContaining({ s: 'port', t: 'allow', ports: [] }),
    ]);
  });

  it('refuses a port below 1024 instead of sending it to the guest', async () => {
    const guestVm = createFakeGuestVm('healthy');
    await guestVm.start({ sessionId: 's1' });
    const stack = stackWith({
      ports: [
        { name: 'web', containerPort: 80, hostPort: 8080, protocol: 'tcp', toolchain: 'node' },
      ],
    });

    await expect(allowDeclaredNodePorts({ guestVm, vmId: 'vm-s1', stack })).rejects.toThrow(
      PortError,
    );
    expect(guestVm.getChannel('vm-s1').sentFrames).toEqual([]);
  });
});
