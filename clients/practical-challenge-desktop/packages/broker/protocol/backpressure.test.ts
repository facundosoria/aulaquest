import { describe, expect, it } from 'vitest';
import { PassThrough, Writable } from 'node:stream';
import { BackpressureError, ChannelClosedError } from './errors';
import { BackpressureWriter, BoundedQueue } from './backpressure';

function requireCallback<T>(value: T | null): NonNullable<T> {
  if (value === null) throw new Error('Expected write callback');
  return value as NonNullable<T>;
}

describe('BackpressureWriter', () => {
  it('writes data successfully when stream buffer has capacity', async () => {
    const stream = new PassThrough();
    const writer = new BackpressureWriter(stream);

    await expect(writer.write('hello world\n')).resolves.toBeUndefined();
    expect(writer.bufferedBytes).toBe(0);
  });

  it('pauses caller when stream signals backpressure and resumes on drain', async () => {
    // Custom writable with a tiny highWaterMark of 10 bytes
    let drainCallback: ((error?: Error | null) => void) | null = null;

    const slowStream = new Writable({
      highWaterMark: 10,
      write(...args) {
        // Hold the callback to simulate downstream bottleneck.
        drainCallback = args[2];
      },
    });

    const writer = new BackpressureWriter(slowStream, { maxBufferedBytes: 1000 });

    // Write chunk larger than 10 bytes: stream.write will return false
    const writePromise = writer.write('first chunk that exceeds 10 bytes');
    expect(writer.draining).toBe(true);

    // Call the held callback to drain the stream
    requireCallback<(error?: Error | null) => void>(drainCallback)();

    await expect(writePromise).resolves.toBeUndefined();
    expect(writer.draining).toBe(false);
  });

  it('rejects with BackpressureError when memory ceiling is exceeded', async () => {
    const slowStream = new Writable({
      highWaterMark: 50,
      write() {
        // Never drain, simulating completely frozen consumer
      },
    });

    const writer = new BackpressureWriter(slowStream, { maxBufferedBytes: 100 });

    // Fill buffer up to 90 bytes
    slowStream.write('x'.repeat(90));

    // Next write would exceed maxBufferedBytes (90 + 20 = 110 > 100)
    await expect(writer.write('y'.repeat(20))).rejects.toThrow(BackpressureError);
  });

  it('rejects writes when stream is destroyed', async () => {
    const stream = new PassThrough();
    const writer = new BackpressureWriter(stream);
    stream.destroy();

    await expect(writer.write('test')).rejects.toThrow(ChannelClosedError);
  });

  it('waitUntilDrained resolves immediately if stream buffer is empty', async () => {
    const stream = new PassThrough();
    const writer = new BackpressureWriter(stream);
    await expect(writer.waitUntilDrained()).resolves.toBeUndefined();
  });
});

describe('BoundedQueue', () => {
  it('enqueues and dequeues FIFO', () => {
    const queue = new BoundedQueue<string>(5);
    queue.push('a');
    queue.push('b');
    expect(queue.size).toBe(2);
    expect(queue.shift()).toBe('a');
    expect(queue.shift()).toBe('b');
    expect(queue.shift()).toBeUndefined();
  });

  it('throws BackpressureError when exceeding capacity', () => {
    const queue = new BoundedQueue<number>(2);
    queue.push(1);
    queue.push(2);
    expect(() => {
      queue.push(3);
    }).toThrow(BackpressureError);
  });
});
