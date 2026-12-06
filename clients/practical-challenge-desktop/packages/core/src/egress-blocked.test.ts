import type { EgressBlockedEvent } from '@tpi/contracts';
import { describe, expect, it } from 'vitest';
import {
  DEFAULT_EGRESS_WINDOW_MS,
  createEgressBlockAggregator,
  createProxyLogParser,
  type BlockedConnection,
  type ProxyDenial,
} from './egress-blocked';

/** A manual scheduler: timers fire when the test says so. */
function manualClock() {
  const timers = new Map<number, { at: number; callback: () => void }>();
  let now = 0;
  let nextId = 0;
  return {
    schedule: (callback: () => void, delayMs: number) => {
      const id = nextId++;
      timers.set(id, { at: now + delayMs, callback });
      return () => {
        timers.delete(id);
      };
    },
    advance(ms: number) {
      now += ms;
      for (const [id, timer] of [...timers]) {
        if (timer.at <= now) {
          timers.delete(id);
          timer.callback();
        }
      }
    },
    pending: () => timers.size,
  };
}

const denial = (host: string, extra: Partial<BlockedConnection> = {}): BlockedConnection => ({
  host,
  port: 443,
  protocol: 'tcp',
  ...extra,
});

function setup(options: { windowMs?: number } = {}) {
  const clock = manualClock();
  const events: EgressBlockedEvent[] = [];
  const aggregator = createEgressBlockAggregator({
    origin: 'RUNNER',
    schedule: clock.schedule,
    onEvent: (event) => events.push(event),
    ...options,
  });
  return { clock, events, aggregator };
}

describe('createEgressBlockAggregator (CON-110)', () => {
  it('emits one event with count=40 for 40 attempts at one destination in a window', () => {
    const { clock, events, aggregator } = setup();
    for (let i = 0; i < 40; i += 1) aggregator.record(denial('evil.example.com'));
    expect(events).toEqual([]);
    clock.advance(DEFAULT_EGRESS_WINDOW_MS);
    expect(events).toEqual([
      {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        payload: {
          origin: 'RUNNER',
          destinationHost: 'evil.example.com',
          destinationPort: 443,
          protocol: 'tcp',
          count: 40,
        },
      },
    ]);
  });

  it('keeps destinations, ports and protocols apart, in order of first denial', () => {
    const { clock, events, aggregator } = setup();
    aggregator.record(denial('a.example.com'));
    aggregator.record(denial('b.example.com'));
    aggregator.record({ host: 'a.example.com', port: 80, protocol: 'http' });
    aggregator.record(denial('a.example.com'));
    clock.advance(DEFAULT_EGRESS_WINDOW_MS);
    expect(
      events.map((e) => [e.payload.destinationHost, e.payload.destinationPort, e.payload.count]),
    ).toEqual([
      ['a.example.com', 443, 2],
      ['b.example.com', 443, 1],
      ['a.example.com', 80, 1],
    ]);
  });

  it('keeps the runs apart and carries the run id only when it is known', () => {
    const { clock, events, aggregator } = setup();
    aggregator.record(denial('x.example.com', { runId: 'r-1' }));
    aggregator.record(denial('x.example.com', { runId: 'r-2' }));
    aggregator.record(denial('x.example.com', { runId: 'r-1' }));
    aggregator.record(denial('x.example.com'));
    clock.advance(DEFAULT_EGRESS_WINDOW_MS);
    expect(events.map((e) => [e.payload.runId, e.payload.count])).toEqual([
      ['r-1', 2],
      ['r-2', 1],
      [undefined, 1],
    ]);
    expect(events[2]?.payload).not.toHaveProperty('runId');
  });

  it('starts a new window with the next denial and does not repeat what it already sent', () => {
    const { clock, events, aggregator } = setup({ windowMs: 1_000 });
    aggregator.record(denial('a.example.com'));
    clock.advance(1_000);
    expect(events).toHaveLength(1);
    clock.advance(10_000);
    expect(events).toHaveLength(1);
    aggregator.record(denial('a.example.com'));
    aggregator.record(denial('a.example.com'));
    clock.advance(1_000);
    expect(events).toHaveLength(2);
    expect(events[1]?.payload.count).toBe(2);
  });

  it('honours a configurable window counted from the first denial', () => {
    const { clock, events, aggregator } = setup({ windowMs: 2_000 });
    aggregator.record(denial('a.example.com'));
    clock.advance(1_500);
    aggregator.record(denial('a.example.com'));
    clock.advance(499);
    expect(events).toEqual([]);
    clock.advance(1);
    expect(events).toHaveLength(1);
    expect(events[0]?.payload.count).toBe(2);
  });

  it('flush emits at once and cancels the timer; stop flushes and ignores later records', () => {
    const { clock, events, aggregator } = setup();
    aggregator.record(denial('a.example.com'));
    aggregator.flush();
    expect(events).toHaveLength(1);
    expect(clock.pending()).toBe(0);

    aggregator.record(denial('b.example.com'), 3);
    aggregator.stop();
    aggregator.stop();
    expect(events.map((e) => e.payload.count)).toEqual([1, 3]);
    aggregator.record(denial('c.example.com'));
    clock.advance(60_000);
    expect(events).toHaveLength(2);
  });

  it('caps the destinations per window and warns about what it dropped', () => {
    const clock = manualClock();
    const events: EgressBlockedEvent[] = [];
    const warnings: string[] = [];
    const aggregator = createEgressBlockAggregator({
      origin: 'RUNNER',
      schedule: clock.schedule,
      maxDestinations: 2,
      onEvent: (event) => events.push(event),
      onWarning: (message) => warnings.push(message),
    });
    aggregator.record(denial('a.example'));
    aggregator.record(denial('b.example'));
    aggregator.record(denial('c.example'));
    aggregator.record(denial('c.example'));
    clock.advance(DEFAULT_EGRESS_WINDOW_MS);
    expect(events.map((event) => event.payload.destinationHost)).toEqual([
      'a.example',
      'b.example',
    ]);
    expect(warnings).toHaveLength(1);
    expect(warnings[0]).toContain('Dropped 2');
  });

  it('emits nothing for an empty window and ignores a non-positive count', () => {
    const { clock, events, aggregator } = setup();
    aggregator.record(denial('a.example.com'), 0);
    aggregator.flush();
    clock.advance(60_000);
    expect(events).toEqual([]);
  });
});

describe('createProxyLogParser', () => {
  function parse(...chunks: string[]): ProxyDenial[] {
    const found: ProxyDenial[] = [];
    const parser = createProxyLogParser((d) => found.push(d));
    for (const chunk of chunks) parser.push(chunk);
    return found;
  }

  const line = (record: object): string => `${JSON.stringify(record)}\n`;

  it('reads a denial with the container that made it and ignores the LISTENING line', () => {
    const found = parse(
      line({ ev: 'LISTENING', port: 3128 }),
      line({
        ev: 'EGRESS_BLOCKED',
        host: 'Example.COM',
        port: 443,
        protocol: 'tcp',
        src: '172.20.0.3',
        peer: 'tpi-run-s1-r-1',
      }),
    );
    expect(found).toEqual([
      { host: 'example.com', port: 443, protocol: 'tcp', peer: 'tpi-run-s1-r-1' },
    ]);
  });

  it('reports a denial whose container could not be told', () => {
    expect(
      parse(line({ ev: 'EGRESS_BLOCKED', host: 'a.example.com', port: 80, protocol: 'http' })),
    ).toEqual([{ host: 'a.example.com', port: 80, protocol: 'http' }]);
  });

  it('carries the accumulated count and ignores implausible values', () => {
    expect(
      parse(line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp', count: 40 })),
    ).toEqual([{ host: 'ok.com', port: 443, protocol: 'tcp', count: 40 }]);
    for (const count of [1, 0, -1, 1.5, '3', 2_000_000]) {
      expect(
        parse(line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp', count })),
      ).toEqual([{ host: 'ok.com', port: 443, protocol: 'tcp' }]);
    }
  });

  it('reassembles lines split across chunks', () => {
    const text = line({ ev: 'EGRESS_BLOCKED', host: 'a.example.com', port: 80, protocol: 'http' });
    expect(parse(text.slice(0, 20), text.slice(20, 55), text.slice(55))).toEqual([
      { host: 'a.example.com', port: 80, protocol: 'http' },
    ]);
  });

  it('drops malformed, oversized and hostile records', () => {
    expect(
      parse(
        'not json\n',
        '[1,2]\n',
        line({ ev: 'EGRESS_BLOCKED', host: 'a b', port: 443, protocol: 'tcp' }),
        line({ ev: 'EGRESS_BLOCKED', host: 'bad\u001b[31m.com', port: 443, protocol: 'tcp' }),
        line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 0, protocol: 'tcp' }),
        line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'udp' }),
        line({ ev: 'EGRESS_BLOCKED', host: 'a'.repeat(300), port: 443, protocol: 'tcp' }),
        `${'x'.repeat(9_000)}\n`,
        line({ ev: 'OTHER', host: 'ok.com', port: 443, protocol: 'tcp' }),
      ),
    ).toEqual([]);
  });

  it('ignores a peer that is not a plain container name', () => {
    expect(
      parse(
        line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp', peer: 'a b' }),
        line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp', peer: '../x' }),
      ),
    ).toEqual([
      { host: 'ok.com', port: 443, protocol: 'tcp' },
      { host: 'ok.com', port: 443, protocol: 'tcp' },
    ]);
  });

  it('discards a runaway line without growing and keeps parsing afterwards', () => {
    expect(
      parse(
        'y'.repeat(20_000),
        `\n${line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp', peer: 'bad name' })}`,
      ),
    ).toEqual([{ host: 'ok.com', port: 443, protocol: 'tcp' }]);
  });

  it('counts oversized lines instead of dropping them silently', () => {
    const found: ProxyDenial[] = [];
    const parser = createProxyLogParser((denial) => found.push(denial));
    parser.push(`${'x'.repeat(9_000)}\n`);
    parser.push('y'.repeat(20_000));
    parser.push(
      `\n${line({ ev: 'EGRESS_BLOCKED', host: 'ok.com', port: 443, protocol: 'tcp' })}\n`,
    );
    expect(found).toEqual([{ host: 'ok.com', port: 443, protocol: 'tcp' }]);
    expect(parser.droppedOversized()).toBe(2);
  });
});
