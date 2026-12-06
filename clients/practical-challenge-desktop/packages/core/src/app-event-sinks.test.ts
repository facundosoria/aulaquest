import { describe, expect, it } from 'vitest';
import type { AppEvent, AppEventReceipt, AppEventSink } from './ports/app-event-sink';
import { createQueuedAppEventSink, describeAppEvent, withAppEventLogging } from './app-event-sinks';
import { buildEnvDegradedEvent, buildIdeRestartedEvent } from './environment-events';

const degraded = (n = 0): AppEvent =>
  buildEnvDegradedEvent({ component: 'DOCKER', reason: `reason-${String(n)}`, detectedAtMs: n });

/** A transport that records what it got and can be switched off. */
function transport(receipt: AppEventReceipt = 'handed') {
  const got: AppEvent[] = [];
  const control = { down: false, attempts: 0 };
  const sink: AppEventSink = {
    append: (event) => {
      control.attempts += 1;
      if (control.down) return Promise.reject(new Error('the transport is not ready'));
      got.push(event);
      return Promise.resolve(receipt);
    },
  };
  return { sink, got, control };
}

describe('the queued sink (the transport may not be ready)', () => {
  it('queues while there is no transport and says so: nothing is handed', async () => {
    const queue = createQueuedAppEventSink();
    expect(await queue.append(degraded(1))).toBe('queued');
    expect(await queue.append(degraded(2))).toBe('queued');
    expect(queue.pending()).toHaveLength(2);
  });

  it('hands the queue to the transport, in order, when it attaches', async () => {
    const queue = createQueuedAppEventSink();
    const t = transport();
    await queue.append(degraded(1));
    await queue.append(degraded(2));
    await queue.attach(t.sink);
    expect(t.got.map((e) => (e.type === 'ENV_DEGRADED' ? e.payload.reason : ''))).toEqual([
      'reason-1',
      'reason-2',
    ]);
    expect(queue.pending()).toEqual([]);
  });

  it('hands straight to an attached transport and passes its receipt on', async () => {
    const queue = createQueuedAppEventSink();
    const t = transport();
    await queue.attach(t.sink);
    expect(await queue.append(degraded(1))).toBe('handed');
    expect(t.got).toHaveLength(1);
    expect(queue.pending()).toEqual([]);
  });

  it('queues what the transport refuses and delivers it, still in order, on the next flush', async () => {
    const queue = createQueuedAppEventSink();
    const t = transport();
    await queue.attach(t.sink);
    t.control.down = true;
    expect(await queue.append(degraded(1))).toBe('queued');
    // Order is kept: a later event never overtakes a queued one.
    expect(await queue.append(degraded(2))).toBe('queued');
    expect(queue.pending()).toHaveLength(2);

    t.control.down = false;
    await queue.flush();
    expect(t.got.map((e) => (e.type === 'ENV_DEGRADED' ? e.payload.reason : ''))).toEqual([
      'reason-1',
      'reason-2',
    ]);
    expect(queue.pending()).toEqual([]);
  });

  it('stops a flush at the first failure and keeps the rest', async () => {
    const queue = createQueuedAppEventSink();
    const t = transport();
    await queue.append(degraded(1));
    await queue.append(degraded(2));
    t.control.down = true;
    await queue.attach(t.sink);
    expect(queue.pending()).toHaveLength(2);
    expect(t.control.attempts).toBe(1);
  });

  it('does nothing on flush without a transport or without events', async () => {
    const queue = createQueuedAppEventSink();
    await queue.flush();
    const t = transport();
    await queue.attach(t.sink);
    await queue.flush();
    expect(t.got).toEqual([]);
  });

  it('does not run two flushes at once, so an event is never handed twice', async () => {
    const queue = createQueuedAppEventSink();
    const t = transport();
    await queue.append(degraded(1));
    await Promise.all([queue.attach(t.sink), queue.flush(), queue.flush()]);
    expect(t.got).toHaveLength(1);
  });

  it('keeps a bounded queue: the oldest event is dropped, and the drop is reported', async () => {
    const dropped: AppEvent[] = [];
    const queue = createQueuedAppEventSink({
      capacity: 2,
      onDrop: (event) => dropped.push(event),
    });
    await queue.append(degraded(1));
    await queue.append(degraded(2));
    await queue.append(degraded(3));
    expect(queue.pending().map((e) => (e.type === 'ENV_DEGRADED' ? e.payload.reason : ''))).toEqual(
      ['reason-2', 'reason-3'],
    );
    expect(dropped).toHaveLength(1);
  });

  it('survives an onDrop that throws', async () => {
    const queue = createQueuedAppEventSink({
      capacity: 1,
      onDrop: () => {
        throw new Error('the log is gone');
      },
    });
    await queue.append(degraded(1));
    expect(await queue.append(degraded(2))).toBe('queued');
  });
});

describe('the logging decorator', () => {
  it('logs one line per event with the fields of the contract and passes the receipt through', async () => {
    const lines: string[] = [];
    const queue = createQueuedAppEventSink();
    const sink = withAppEventLogging(queue, (line) => lines.push(line));
    const receipt = await sink.append(
      buildIdeRestartedEvent({
        previousStartedAt: '2026-10-04T10:00:00.000Z',
        restartedAtMs: Date.UTC(2026, 9, 5),
        reason: 'APP_RESTART',
      }),
    );
    expect(receipt).toBe('queued');
    expect(lines).toHaveLength(1);
    expect(lines[0]).toContain('IDE_RESTARTED');
    expect(lines[0]).toContain('queued');
    expect(lines[0]).toContain('APP_RESTART');
  });

  it('prints only the fields it knows: an extra field (a secret that slipped in) never reaches the log', async () => {
    const lines: string[] = [];
    const sink = withAppEventLogging(createQueuedAppEventSink(), (line) => lines.push(line));
    const event = buildEnvDegradedEvent({ component: 'DOCKER', reason: 'r', detectedAtMs: 1 });
    const payload = { ...event.payload, token: 'super-secret-token', url: 'http://x/?k=1' };
    const polluted: AppEvent = { ...event, payload };
    await sink.append(polluted);
    expect(lines.join('\n')).not.toContain('super-secret-token');
    expect(lines.join('\n')).not.toContain('http://x');
    expect(lines.join('\n')).toContain('DOCKER');
  });

  it('logs a sink that rejects by the name of its error only, and rejects too', async () => {
    const lines: string[] = [];
    const failing: AppEventSink = {
      append: () => Promise.reject(new TypeError('secret /home/student/token')),
    };
    const sink = withAppEventLogging(failing, (line) => lines.push(line));
    await expect(sink.append(degraded(1))).rejects.toThrow(TypeError);
    expect(lines.join('\n')).toContain('TypeError');
    expect(lines.join('\n')).not.toContain('/home/student');
  });

  it('survives a log that throws', async () => {
    const sink = withAppEventLogging(createQueuedAppEventSink(), () => {
      throw new Error('the log is gone');
    });
    expect(await sink.append(degraded(1))).toBe('queued');
  });
});

describe('describeAppEvent', () => {
  it('renders an ENV_REPORTED with its digests and the origin of the IDE image, flagged for a local build', () => {
    const text = describeAppEvent({
      type: 'ENV_REPORTED',
      typeVersion: 1,
      source: 'APP',
      payload: {
        appVersion: '1.2.3',
        os: 'Windows 10',
        dockerVersion: '29.8.0',
        ideImageDigest: `sha256:${'c'.repeat(64)}`,
        toolchainImageDigests: [`sha256:${'a'.repeat(64)}`],
        stackHash: '1'.repeat(64),
      },
      annotations: { ideImageOrigin: 'local-build' },
    });
    expect(text).toContain('ENV_REPORTED');
    expect(text).toContain(`ideImageDigest=sha256:${'c'.repeat(64)}`);
    expect(text).toContain('ideImageOrigin=local-build');
    expect(text).toContain(`toolchainImageDigests=[sha256:${'a'.repeat(64)}]`);
    expect(text).toContain(`stackHash=${'1'.repeat(64)}`);
  });
});
