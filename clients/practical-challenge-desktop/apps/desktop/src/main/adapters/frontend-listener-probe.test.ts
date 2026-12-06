import { describe, expect, it, vi } from 'vitest';
import { parseFrontendListeners, probeFrontendListener } from './frontend-listener-probe';
import type { ContainerEnginePort } from '@tpi/core';

const row = (address: string, port: string) =>
  ` 0: ${address}:${port} 00000000:0000 0A 00000000:00000000 00:00000000 00000000 1000 0 1`;
const table = (...rows: string[]) => ` sl local_address rem_address st\n${rows.join('\n')}\n`;

describe('frontend listener inspection', () => {
  it('filters Docker DNS before selecting an alternate wildcard listener', () => {
    expect(parseFrontendListeners(table(row('0B00007F', 'ABCD'), row('00000000', '1069')))).toEqual(
      [4201],
    );
  });
  it('reads the Vite listener next to the Docker embedded DNS in the real kernel layout', () => {
    // LISTEN rows of a live web run: Vite on 0.0.0.0:5173 and the embedded DNS on 127.0.0.11:40387,
    // as `cat /proc/net/tcp /proc/net/tcp6` prints them (tcp6 has no listener).
    const header =
      '  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode';
    const output = [
      header,
      '   0: 00000000:1435 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 41001 1 0000000000000000 100 0 0 10 0',
      '   1: 0B00007F:9DC3 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 41002 1 0000000000000000 100 0 0 10 0',
      header,
    ].join('\n');
    expect(parseFrontendListeners(output)).toEqual([5173]);
  });
  it('says how many candidate listeners it found when the evidence is ambiguous', () => {
    expect(() =>
      parseFrontendListeners(table(row('00000000', '1068'), row('00000000', '1069'))),
    ).toThrow(/2 candidate/);
  });
  it('rejects malformed, oversized, loopback-only and ambiguous evidence', () => {
    for (const output of [
      'garbage',
      'x'.repeat(65537),
      table(row('0100007F', '1068')),
      table(row('00000000', '1068'), row('00000000', '1069')),
    ]) {
      expect(() => parseFrontendListeners(output)).toThrow();
    }
  });
  it('filters IPv6 loopback and accepts wildcard IPv6', () => {
    expect(
      parseFrontendListeners(
        table(
          row('00000000000000000000000001000000', '1068'),
          row('00000000000000000000000000000000', '1069'),
        ),
      ),
    ).toEqual([4201]);
  });
  it('revalidates identity after inspecting and returns only the owned literal endpoint', async () => {
    const info = {
      id: 'owned',
      state: 'running',
      labels: {
        'tpi.session': 's1',
        'tpi.attempt': 'a1',
        'tpi.role': 'toolchain',
        'tpi.run': 'r1',
      },
      addresses: { net: '172.20.0.3' },
    };
    const inspectContainer = vi.fn().mockResolvedValue(info);
    const attachProcess = vi.fn((request: Parameters<ContainerEnginePort['attachProcess']>[0]) => {
      request.onStdout(table(row('00000000', '1069')));
      return Promise.resolve({
        done: Promise.resolve({ exitCode: 0 }),
        stop: vi.fn(),
        endInput: vi.fn(),
      });
    });
    const engine = { inspectContainer, attachProcess } as unknown as ContainerEnginePort;
    const binding = {
      containerId: 'owned',
      sessionId: 's1',
      attemptKey: 'a1',
      runId: 'r1',
      network: 'net',
    };
    await expect(probeFrontendListener(engine, binding, () => true)).resolves.toEqual({
      host: '172.20.0.3',
      port: 4201,
      internalNetwork: 'net',
      sessionId: 's1',
      runId: 'r1',
      containerId: 'owned',
    });
    expect(attachProcess.mock.calls[0]?.[0].command).toEqual([
      '/bin/cat',
      '/proc/net/tcp',
      '/proc/net/tcp6',
    ]);
    inspectContainer
      .mockResolvedValueOnce(info)
      .mockResolvedValueOnce({ ...info, labels: { ...info.labels, 'tpi.run': 'other' } });
    await expect(probeFrontendListener(engine, binding, () => true)).rejects.toThrow();
    await expect(probeFrontendListener(engine, binding, () => false)).rejects.toThrow();
  });
});

it.each([
  { state: 'exited' },
  { id: 'foreign' },
  { labels: { 'tpi.session': 'foreign' } },
  { labels: { 'tpi.session': 's1', 'tpi.attempt': 'foreign' } },
  { labels: { 'tpi.session': 's1', 'tpi.attempt': 'a1', 'tpi.run': 'r1', 'tpi.role': 'ide' } },
  { addresses: { other: '172.20.0.3' } },
  { addresses: { net: '127.0.0.11' } },
  { addresses: { net: '0.0.0.0' } },
  { addresses: { net: 'untrusted.example' } },
])('rejects foreign, stopped or unroutable ownership before attachment: %o', async (override) => {
  const attachProcess = vi.fn();
  const engine = {
    inspectContainer: () =>
      Promise.resolve({
        id: 'owned',
        state: 'running',
        labels: {
          'tpi.session': 's1',
          'tpi.attempt': 'a1',
          'tpi.run': 'r1',
          'tpi.role': 'toolchain',
        },
        addresses: { net: '172.20.0.3' },
        ...override,
      }),
    attachProcess,
  } as unknown as ContainerEnginePort;
  await expect(
    probeFrontendListener(
      engine,
      { containerId: 'owned', sessionId: 's1', attemptKey: 'a1', runId: 'r1', network: 'net' },
      () => true,
    ),
  ).rejects.toThrow();
  expect(attachProcess).not.toHaveBeenCalled();
});

it('bounds a hung attachment and stops only that inspection process', async () => {
  vi.useFakeTimers();
  const stop = vi.fn();
  const engine = {
    inspectContainer: () =>
      Promise.resolve({
        id: 'owned',
        state: 'running',
        labels: {
          'tpi.session': 's1',
          'tpi.attempt': 'a1',
          'tpi.run': 'r1',
          'tpi.role': 'toolchain',
        },
        addresses: { net: '172.20.0.3' },
      }),
    attachProcess: () => Promise.resolve({ done: new Promise(() => undefined), stop }),
  } as unknown as ContainerEnginePort;
  try {
    const probe = probeFrontendListener(
      engine,
      { containerId: 'owned', sessionId: 's1', attemptKey: 'a1', runId: 'r1', network: 'net' },
      () => true,
    );
    const result = expect(probe).rejects.toThrow('timed out');
    await vi.advanceTimersByTimeAsync(10_001);
    await result;
    expect(stop).toHaveBeenCalledOnce();
  } finally {
    vi.useRealTimers();
  }
});

it('allows a slow Docker Desktop attachment to finish inside the bounded deadline', async () => {
  vi.useFakeTimers();
  const info = {
    id: 'owned',
    state: 'running',
    labels: {
      'tpi.session': 's1',
      'tpi.attempt': 'a1',
      'tpi.run': 'r1',
      'tpi.role': 'toolchain',
    },
    addresses: { net: '172.20.0.3' },
  };
  const stop = vi.fn();
  let inspections = 0;
  const engine = {
    inspectContainer: () => {
      inspections += 1;
      return inspections === 1
        ? Promise.resolve(info)
        : new Promise<typeof info>((resolve) =>
            setTimeout(() => {
              resolve(info);
            }, 3000),
          );
    },
    attachProcess: (request: Parameters<ContainerEnginePort['attachProcess']>[0]) => {
      const done = new Promise<{ exitCode: number }>((resolve) => {
        setTimeout(() => {
          request.onStdout(table(row('00000000', '1068')));
          resolve({ exitCode: 0 });
        }, 3000);
      });
      return Promise.resolve({ done, stop });
    },
  } as unknown as ContainerEnginePort;
  try {
    const probe = probeFrontendListener(
      engine,
      { containerId: 'owned', sessionId: 's1', attemptKey: 'a1', runId: 'r1', network: 'net' },
      () => true,
    );
    await vi.advanceTimersByTimeAsync(6001);
    await expect(probe).resolves.toMatchObject({ port: 4200, host: '172.20.0.3' });
    expect(stop).toHaveBeenCalledOnce();
  } finally {
    vi.useRealTimers();
  }
});
