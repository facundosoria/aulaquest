import { describe, expect, it, vi } from 'vitest';
import { IPC_CHANNELS } from './ipc';
import { buildApi, type IpcChannel, type TpiTransport } from './transport';

interface RecordedCall {
  readonly channel: IpcChannel;
  readonly args: readonly unknown[];
}

interface RecordedSubscription {
  readonly channel: IpcChannel;
  readonly listener: (payload: unknown) => void;
}

function recordingTransport() {
  const calls: RecordedCall[] = [];
  const subscriptions: RecordedSubscription[] = [];
  const unsubscribe = vi.fn();
  const invoke = vi.fn((channel: IpcChannel, ...args: unknown[]) => {
    calls.push({ channel, args });
    return Promise.resolve(undefined);
  });
  const on = vi.fn((channel: IpcChannel, listener: (payload: unknown) => void) => {
    subscriptions.push({ channel, listener });
    return unsubscribe;
  });
  const transport: TpiTransport = { invoke, on };
  return { transport, calls, subscriptions, unsubscribe };
}

describe('IPC channel contract', () => {
  it('lets the renderer reopen a preview by its opaque id only, never close one or pick a target', () => {
    const { transport, calls } = recordingTransport();
    const api = buildApi(transport);
    expect(Object.keys(api.preview)).toEqual(['status', 'onStatus', 'open']);
    expect(Object.values(IPC_CHANNELS)).toContain('preview:open');
    expect(Object.values(IPC_CHANNELS)).not.toContain('preview:close');
    void api.preview.open('preview:api');
    expect(calls).toEqual([{ channel: 'preview:open', args: ['preview:api'] }]);
  });
  it('declares unique, non-empty channel names', () => {
    const values = Object.values(IPC_CHANNELS);
    expect(new Set(values).size).toBe(values.length);
    for (const value of values) {
      expect(value.length).toBeGreaterThan(0);
      expect(value.trim()).toBe(value);
    }
  });

  it('forwards call arguments to the transport', async () => {
    const { transport, calls } = recordingTransport();
    const api = buildApi(transport);
    const request = {
      workspaceVolumes: [{ name: 'tpi-workspace', confirmation: 'abcd' }],
    } as const;

    await api.pairing.submitCode('7KQ2-M9XP');
    await api.dataRemoval.run(request);

    expect(calls).toEqual([
      { channel: IPC_CHANNELS.pairingSubmitCode, args: ['7KQ2-M9XP'] },
      { channel: IPC_CHANNELS.dataRemovalRun, args: [request] },
    ]);
  });

  it('forwards subscription payloads and returns the unsubscribe function', () => {
    const { transport, subscriptions, unsubscribe } = recordingTransport();
    const api = buildApi(transport);
    const listener = vi.fn();

    const off = api.setup.onState(listener);
    const subscription = subscriptions.find(
      (entry) => entry.channel === IPC_CHANNELS.setupStateChanged,
    );
    expect(subscription).toBeDefined();

    subscription?.listener({ state: 'running' });
    expect(listener).toHaveBeenCalledWith({ state: 'running' });
    expect(off).toBe(unsubscribe);
  });

  it('exposes the initial appearance only when one was provided', () => {
    const { transport } = recordingTransport();
    expect(buildApi(transport).app.initialAppearance).toBeUndefined();
    expect(buildApi(transport, 'light:arcade:neon:10b981').app.initialAppearance).toBe(
      'light:arcade:neon:10b981',
    );
  });
});
