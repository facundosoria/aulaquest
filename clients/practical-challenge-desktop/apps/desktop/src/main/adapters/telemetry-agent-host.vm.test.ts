/* eslint-disable @typescript-eslint/require-await -- Promise-returning port doubles mirror production interfaces. */
import { describe, expect, it } from 'vitest';

import { FakeGuest } from '../../../../../tools/fake-guest/src/fake-guest';
import type { GuestVmChannel, GuestVmFrame } from '@tpi/core';
import { attachGuestChannelProcess } from './guest-channel-process';
import { createTelemetryAgentHost } from './telemetry-agent-host';
import type { AgentSnapshotStore } from '@tpi/agent';

function channelFor(guest: FakeGuest): GuestVmChannel {
  const listeners = new Set<(frame: GuestVmFrame) => void>();
  let closed = false;
  return {
    get isClosed() {
      return closed;
    },
    send(value) {
      if (closed) throw new Error('channel-closed');
      const line = typeof value === 'string' ? value : JSON.stringify(value);
      for (const response of guest.processLine(line.trimEnd()) ?? []) {
        const frame = JSON.parse(response) as GuestVmFrame;
        for (const listener of listeners) listener(frame);
      }
    },
    onMessage(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    close() {
      closed = true;
      listeners.clear();
    },
  };
}

describe('telemetry agent host over fake guest channel', () => {
  it('bootstraps, captures Monaco frames, and keeps the shared channel open on stop', async () => {
    const guest = new FakeGuest();
    const channel = channelFor(guest);
    const snapshots: AgentSnapshotStore = {
      load: async () => undefined,
      save: async () => undefined,
      clear: async () => undefined,
    };
    const host = createTelemetryAgentHost({
      guestVm: { channel: () => channel },
      attachGuestProcess: attachGuestChannelProcess,
      snapshots,
      transport: {
        sendBatch: async () => ({ accepted: false, problemType: 'offline' }),
        isReachable: async () => false,
      },
      credentials: async (sessionId) => ({
        sessionId,
        keyId: 'fixture-key',
        privateKeyPkcs8Base64: 'fixture-private-key',
        heartbeatIntervalSec: 20,
      }),
    });

    await host.start({ sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a102', vmId: 'vm-attempt' });
    await host.captureInput('d9428888-122b-4a3b-8b5a-55b1e3f6a102', {
      type: 'EDITOR_COPY',
      source: 'AGENT',
      payload: {
        file: 'src/App.java',
        characters: 3,
        lines: 1,
        truncated: false,
        textHash: 'a'.repeat(64),
      },
    });

    expect(guest.control.events).toHaveLength(1);
    expect(guest.control.events[0]).toMatchObject({
      type: 'EDITOR_COPY',
      source: 'AGENT',
      payload: { file: 'src/App.java', characters: 3 },
    });
    await host.stop('d9428888-122b-4a3b-8b5a-55b1e3f6a102');
    expect(channel.isClosed).toBe(false);
  });
});
