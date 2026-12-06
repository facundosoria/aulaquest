import { describe, expect, it } from 'vitest';
import { Duplex, PassThrough } from 'node:stream';
import type { VmEnvelope } from '@tpi/contracts';
import {
  ChannelClosedError,
  FrameTooLargeError,
  MalformedFrameError,
  StreamTimeoutError,
  UnknownStreamError,
  VersionMismatchError,
} from './errors';
import { encodeFrame } from './frame-codec';
import { VmChannel } from './channel';

class PairedDuplex extends Duplex {
  constructor(
    private readonly inbound: PassThrough,
    private readonly outbound: PassThrough,
  ) {
    super();
    this.inbound.on('data', (chunk) => {
      if (!this.push(chunk)) {
        this.inbound.pause();
      }
    });
    this.inbound.on('end', () => this.push(null));
    this.inbound.on('error', (err) => this.destroy(err));
  }

  override _read(): void {
    this.inbound.resume();
  }

  override _write(
    chunk: unknown,
    encoding: BufferEncoding,
    callback: (error?: Error | null) => void,
  ): void {
    this.outbound.write(chunk, encoding, callback);
  }

  override _final(callback: (error?: Error | null) => void): void {
    this.outbound.end(callback);
  }
}

/** Creates a paired set of duplex streams simulating host <-> guest channel. */
function createDuplexPair(): [Duplex, Duplex] {
  const hostToGuest = new PassThrough();
  const guestToHost = new PassThrough();

  hostToGuest.on('error', () => {});
  guestToHost.on('error', () => {});

  const hostDuplex = new PairedDuplex(guestToHost, hostToGuest);
  const guestDuplex = new PairedDuplex(hostToGuest, guestToHost);

  hostDuplex.on('error', () => {});
  guestDuplex.on('error', () => {});

  return [hostDuplex, guestDuplex];
}

describe('VmChannel', () => {
  it('dispatches incoming frames to stream-specific handlers', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);

    const receivedControl: VmEnvelope[] = [];
    const receivedSys: VmEnvelope[] = [];

    hostChannel.onStream('control', (frame) => {
      receivedControl.push(frame);
    });
    hostChannel.onStream('sys', (frame) => {
      receivedSys.push(frame);
    });

    const fControl: VmEnvelope = { v: 1, s: 'control', t: 'ping' };
    const fSys: VmEnvelope = { v: 1, s: 'sys', t: 'health' };

    guestTransport.write(encodeFrame(fControl));
    guestTransport.write(encodeFrame(fSys));

    await new Promise((r) => setTimeout(r, 20));

    expect(receivedControl).toEqual([fControl]);
    expect(receivedSys).toEqual([fSys]);
  });

  it('matches request and response by id', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);
    const guestChannel = new VmChannel(guestTransport);

    // Guest answers any 'fs' 'list' request with a 'list-result'
    guestChannel.onStream('fs', async (frame) => {
      if (frame.t === 'list') {
        await guestChannel.send({
          v: 1,
          s: 'fs',
          id: frame.id,
          t: 'list-result',
          path: '.',
          entries: [{ name: 'file.txt', path: 'file.txt', type: 'file' }],
        });
      }
    });

    const response = await hostChannel.request({
      v: 1,
      s: 'fs',
      t: 'list',
      path: '.',
    });

    expect(response.s).toBe('fs');
    expect(response.t).toBe('list-result');
    expect(response['entries']).toEqual([{ name: 'file.txt', path: 'file.txt', type: 'file' }]);
  });

  it('rejects with StreamTimeoutError when request times out', async () => {
    const [hostTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport, { defaultTimeoutMs: 50 });

    await expect(
      hostChannel.request({
        v: 1,
        s: 'runner',
        t: 'req',
      }),
    ).rejects.toThrow(StreamTimeoutError);
  });

  it('fails closed on unknown stream (DSK-037)', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);

    let errorEmitted: Error | null = null;
    hostChannel.on('error', (err: Error) => {
      errorEmitted = err;
    });

    // Send unknown stream frame from guest
    guestTransport.write('{"v":1,"s":"exec","t":"run"}\n');

    await new Promise((r) => setTimeout(r, 20));

    expect(hostChannel.alive).toBe(false);
    expect(errorEmitted).toBeInstanceOf(UnknownStreamError);
  });

  it('fails closed on version mismatch', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);

    let errorEmitted: Error | null = null;
    hostChannel.on('error', (err: Error) => {
      errorEmitted = err;
    });

    guestTransport.write('{"v":2,"s":"sys","t":"hello"}\n');

    await new Promise((r) => setTimeout(r, 20));

    expect(hostChannel.alive).toBe(false);
    expect(errorEmitted).toBeInstanceOf(VersionMismatchError);
  });

  it('fails closed on malformed frame', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);

    let errorEmitted: Error | null = null;
    hostChannel.on('error', (err: Error) => {
      errorEmitted = err;
    });

    guestTransport.write('invalid raw line\n');

    await new Promise((r) => setTimeout(r, 20));

    expect(hostChannel.alive).toBe(false);
    expect(errorEmitted).toBeInstanceOf(MalformedFrameError);
  });

  it('fails closed on buffer overflow / oversized frame', async () => {
    const [hostTransport, guestTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport, { maxFrameBytes: 500 });

    let errorEmitted: Error | null = null;
    hostChannel.on('error', (err: Error) => {
      errorEmitted = err;
    });

    // Send line longer than maxFrameBytes
    guestTransport.write('x'.repeat(600) + '\n');

    await new Promise((r) => setTimeout(r, 20));

    expect(hostChannel.alive).toBe(false);
    expect(errorEmitted).toBeInstanceOf(FrameTooLargeError);
  });

  it('handles graceful shutdown cleanly', async () => {
    const [hostTransport] = createDuplexPair();
    const hostChannel = new VmChannel(hostTransport);

    let closed = false;
    hostChannel.on('close', () => {
      closed = true;
    });

    await hostChannel.closeGracefully();
    expect(hostChannel.alive).toBe(false);
    expect(closed).toBe(true);

    // Further sends fail with ChannelClosedError
    await expect(hostChannel.send({ v: 1, s: 'sys', t: 'health' })).rejects.toThrow(
      ChannelClosedError,
    );
  });
});
