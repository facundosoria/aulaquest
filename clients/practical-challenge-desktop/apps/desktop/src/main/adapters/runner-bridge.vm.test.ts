import { describe, expect, it } from 'vitest';

import type { GuestVmChannel, GuestVmFrame, RunnerService } from '@tpi/core';
import { attachGuestChannelProcess } from './guest-channel-process';
import { createRunnerBridge } from './runner-bridge';
import { signBridgeFrame } from './runner-protocol';

function createRunnerChannel(): GuestVmChannel & {
  readonly sent: GuestVmFrame[];
  isClosed: boolean;
} {
  const listeners = new Set<(frame: GuestVmFrame) => void>();
  const sent: GuestVmFrame[] = [];
  let isClosed = false;
  return {
    sent,
    get isClosed() {
      return isClosed;
    },
    set isClosed(value: boolean) {
      isClosed = value;
    },
    send(value) {
      const frame = typeof value === 'string' ? (JSON.parse(value) as GuestVmFrame) : value;
      sent.push(frame);
      if (frame.s === 'runner' && frame.t === 'hello') {
        const signed = signBridgeFrame(String(frame['secret']), 0, { t: 'ready' });
        for (const listener of listeners) listener({ v: 1, s: 'runner', ...signed });
      }
    },
    onMessage(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    close() {
      isClosed = true;
      listeners.clear();
    },
  };
}

describe('runner bridge over guest channel', () => {
  it('keeps runner protocol frames signed and leaves the multiplexed channel open on stop', async () => {
    const channel = createRunnerChannel();
    const bridge = createRunnerBridge({
      guestVm: { channel: () => channel },
      attachGuestProcess: attachGuestChannelProcess,
      runner: {} as RunnerService,
      generateSecret: () => 'fixture-session-secret-0123456789',
    });

    await bridge.start({ sessionId: 'session-1', vmId: 'vm-1' });

    expect(bridge.running).toBe(true);
    expect(channel.sent[0]).toMatchObject({
      v: 1,
      s: 'runner',
      t: 'hello',
      secret: 'fixture-session-secret-0123456789',
    });
    await bridge.stop();
    expect(channel.isClosed).toBe(false);
  });
});
