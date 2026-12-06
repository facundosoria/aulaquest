import { describe, it, expect } from 'vitest';
import { PassThrough } from 'node:stream';
import {
  MacosGuestVmChannel,
  validateFrameEnvelope,
  VmChannelError,
  MAX_VM_FRAME_BYTES,
} from '../src/channel.js';
import type { GuestVmFrame } from '@tpi/core';
import { VM_STREAMS } from '@tpi/contracts';

describe('channel (vsock & virtio-serial GuestVmChannel)', () => {
  it('validates proper frame envelope format', () => {
    const validFrame = {
      v: 1,
      s: 'control',
      t: 'bootstrap',
      payload: { test: true },
    };

    expect(() => {
      validateFrameEnvelope(validFrame);
    }).not.toThrow();
  });

  it('accepts every stream of the VM channel contract, port forwarding included', () => {
    for (const s of VM_STREAMS) {
      expect(() => {
        validateFrameEnvelope({ v: 1, s, t: 'open', id: 'frame-1' });
      }).not.toThrow();
    }
  });

  it('rejects frame with invalid version', () => {
    const invalidVersion = {
      v: 2,
      s: 'control',
      t: 'bootstrap',
    };

    expect(() => {
      validateFrameEnvelope(invalidVersion);
    }).toThrow(VmChannelError);
    expect(() => {
      validateFrameEnvelope(invalidVersion);
    }).toThrow(/Invalid frame version/);
  });

  it('rejects frame with unknown or disallowed stream name', () => {
    const invalidStream = {
      v: 1,
      s: 'exec_arbitrary',
      t: 'run',
    };

    expect(() => {
      validateFrameEnvelope(invalidStream);
    }).toThrow(VmChannelError);
    expect(() => {
      validateFrameEnvelope(invalidStream);
    }).toThrow(/not in the allowed stream list/);
  });

  it('rejects frame with empty or invalid type t', () => {
    const invalidType = {
      v: 1,
      s: 'fs',
      t: '',
    };

    expect(() => {
      validateFrameEnvelope(invalidType);
    }).toThrow(VmChannelError);
  });

  it('transfers and dispatches framed messages over duplex stream', () => {
    const stream = new PassThrough();
    const channel = new MacosGuestVmChannel(stream);

    const received: GuestVmFrame[] = [];
    const unsubscribe = channel.onMessage((frame) => {
      received.push(frame);
    });

    const frame1: GuestVmFrame = {
      v: 1,
      s: 'sys',
      t: 'hello',
      payload: { secret: 'abcdef0123456789' },
    };
    const frame2: GuestVmFrame = { v: 1, s: 'runner', t: 'status', payload: { ok: true } };

    // Push into stream as newline-delimited chunks
    stream.write(JSON.stringify(frame1) + '\n' + JSON.stringify(frame2) + '\n');

    expect(received).toHaveLength(2);
    expect(received[0]?.s).toBe('sys');
    expect(received[1]?.s).toBe('runner');

    unsubscribe();
    channel.close();
  });

  it('rejects sending when channel is closed', () => {
    const channel = new MacosGuestVmChannel();
    channel.close();

    expect(() => {
      channel.send({ v: 1, s: 'sys', t: 'ping' });
    }).toThrow(VmChannelError);
    expect(() => {
      channel.send({ v: 1, s: 'sys', t: 'ping' });
    }).toThrow(/Channel is closed/i);
  });

  it('rejects sending frames that exceed 512 KiB limit', () => {
    const channel = new MacosGuestVmChannel();
    const hugePayload = 'A'.repeat(MAX_VM_FRAME_BYTES + 100);

    expect(() => {
      channel.send({
        v: 1,
        s: 'fs',
        t: 'write',
        payload: { content: hugePayload },
      });
    }).toThrow(VmChannelError);
    expect(() => {
      channel.send({
        v: 1,
        s: 'fs',
        t: 'write',
        payload: { content: hugePayload },
      });
    }).toThrow(/exceeds maximum limit/);
  });

  it('fails closed when receiving unknown stream over the wire', () => {
    const stream = new PassThrough();
    const channel = new MacosGuestVmChannel(stream);

    expect(() => {
      stream.write(JSON.stringify({ v: 1, s: 'unknown-stream', t: 'hack' }) + '\n');
    }).toThrow(VmChannelError);

    expect(channel.isClosed).toBe(true);
  });

  it('fails closed when receiving malformed JSON over the wire', () => {
    const stream = new PassThrough();
    const channel = new MacosGuestVmChannel(stream);

    expect(() => {
      stream.write('this is not json at all\n');
    }).toThrow(VmChannelError);

    expect(channel.isClosed).toBe(true);
  });

  it('supports sending and receiving frames with id and sends raw valid string', () => {
    const stream = new PassThrough();
    const channel = new MacosGuestVmChannel(stream);

    const received: GuestVmFrame[] = [];
    channel.onMessage((frame) => {
      received.push(frame);
    });

    const frameWithId: GuestVmFrame = {
      v: 1,
      s: 'control',
      id: 'req-42',
      t: 'bootstrap',
    };

    channel.send(JSON.stringify(frameWithId));

    expect(() => {
      validateFrameEnvelope(frameWithId);
    }).not.toThrow();

    expect(() => {
      channel.send('not valid json');
    }).toThrow(VmChannelError);

    channel.close();
  });
});
