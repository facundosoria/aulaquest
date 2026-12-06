import { describe, expect, it } from 'vitest';
import { createFakeGuestVm, type GuestVmFrame, type GuestVmStartRequest } from './guest-vm';

describe('GuestVmPort (Fake Adapter)', () => {
  it('manages guest VM lifecycle (start, health, stop)', async () => {
    const vm = createFakeGuestVm('starting');
    expect(await vm.health('vm-1')).toBe('starting');

    const startReq: GuestVmStartRequest = {
      sessionId: 'session-123',
      attemptKey: 'attempt-456',
    };
    const handle = await vm.start(startReq);
    expect(handle.vmId).toBe('vm-session-123');
    expect(handle.sessionId).toBe('session-123');
    expect(handle.engineVersion).toBeDefined();

    expect(await vm.health(handle.vmId)).toBe('healthy');
    expect(vm.starts).toEqual([startReq]);

    await vm.stop(handle.vmId);
    expect(await vm.health(handle.vmId)).toBe('stopped');
    expect(vm.stops).toEqual([handle.vmId]);
  });

  it('provides a bidirectional channel with frame exchange', async () => {
    const vm = createFakeGuestVm();
    const handle = await vm.start({ sessionId: 'session-abc' });
    const channel = vm.channel(handle.vmId);

    const received: GuestVmFrame[] = [];
    const unsubscribe = channel.onMessage((frame) => {
      received.push(frame);
    });

    const fakeChannel = vm.getChannel(handle.vmId);
    const testFrame: GuestVmFrame = {
      v: 1,
      s: 'control',
      t: 'ready',
      payload: { ok: true },
    };
    fakeChannel.receiveFrame(testFrame);
    expect(received).toEqual([testFrame]);

    // Send host to guest
    const hostFrame: GuestVmFrame = {
      v: 1,
      s: 'runner',
      t: 'run',
      payload: { command: 'test' },
    };
    await channel.send(hostFrame);
    expect(fakeChannel.sentFrames).toEqual([hostFrame]);

    // Test unsubscribe
    unsubscribe();
    fakeChannel.receiveFrame({ v: 1, s: 'sys', t: 'ping' });
    expect(received).toHaveLength(1);

    // Stop closes channel
    await vm.stop(handle.vmId);
    expect(channel.isClosed).toBe(true);
    expect(() => channel.send('invalid')).toThrow(/closed/);
  });

  it('allows manual health adjustment for test scenarios', async () => {
    const vm = createFakeGuestVm('starting');
    expect(await vm.health('any')).toBe('starting');
    vm.setHealth('unhealthy');
    expect(await vm.health('any')).toBe('unhealthy');
  });
});

describe('GuestVmPort (Fake Adapter) restarts', () => {
  it('gives a restarted VM a fresh open channel, as the launcher does for each boot', async () => {
    const vm = createFakeGuestVm('healthy');
    await vm.start({ sessionId: 'restart' });
    const first = vm.channel('vm-restart');

    await vm.stop('vm-restart');
    expect(first.isClosed).toBe(true);
    await vm.start({ sessionId: 'restart' });

    expect(vm.channel('vm-restart')).not.toBe(first);
    expect(vm.channel('vm-restart').isClosed).toBe(false);
  });

  it('keeps the same channel while the VM runs', async () => {
    const vm = createFakeGuestVm('healthy');
    await vm.start({ sessionId: 'same' });

    expect(vm.channel('vm-same')).toBe(vm.channel('vm-same'));
  });
});
