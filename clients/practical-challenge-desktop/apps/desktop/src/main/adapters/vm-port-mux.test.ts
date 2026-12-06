import { once } from 'node:events';
import { describe, expect, it, vi } from 'vitest';
import { createFakeGuestVmChannel, type FakeGuestVmChannel, type GuestVmFrame } from '@tpi/core';
import { VmPortMux, getChannelPortMux } from './vm-port-mux';

function sent(channel: FakeGuestVmChannel, type: string): GuestVmFrame[] {
  return channel.sentFrames.filter(
    (frame): frame is GuestVmFrame =>
      typeof frame !== 'string' && frame.s === 'port' && frame.t === type,
  );
}

async function opened(channel: FakeGuestVmChannel, mux: VmPortMux, port: number) {
  const pending = mux.openToGuest(port);
  await vi.waitFor(() => {
    expect(sent(channel, 'open')).toHaveLength(1);
  });
  const id = sent(channel, 'open')[0]?.id;
  if (!id) throw new Error('missing connection id');
  channel.receiveFrame({ v: 1, s: 'port', t: 'open-ack', id, ok: true });
  return { id, stream: await pending };
}

describe('VmPortMux host routing', () => {
  it('replaces allowed ports and refuses undeclared opens', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    await mux.allow([4200]);
    await mux.allow([5173]);
    expect(sent(channel, 'allow').map((frame) => frame['ports'])).toEqual([[4200], [5173]]);
    await expect(mux.openToGuest(4200)).rejects.toThrow('not-allowed');
    mux.close();
  });

  it('opens a guest stream, exchanges bytes, applies the ack window, and closes', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    await mux.allow([4200]);
    const { id, stream } = await opened(channel, mux, 4200);
    const inbound = once(stream, 'data');
    channel.receiveFrame({ v: 1, s: 'port', t: 'data', id, b64: 'aGVsbG8=' });
    expect((await inbound)[0]).toEqual(Buffer.from('hello'));
    await vi.waitFor(() => {
      expect(sent(channel, 'ack').at(-1)?.['bytes']).toBe(5);
    });

    let written = false;
    stream.write(Buffer.alloc(1024 * 1024 + 1), () => {
      written = true;
    });
    await vi.waitFor(() => {
      expect(sent(channel, 'data')).toHaveLength(4);
    });
    expect(written).toBe(false);
    channel.receiveFrame({ v: 1, s: 'port', t: 'ack', id, bytes: 256 * 1024 });
    await vi.waitFor(() => {
      expect(sent(channel, 'data')).toHaveLength(5);
    });
    await vi.waitFor(() => {
      expect(written).toBe(true);
    });
    stream.end();
    await vi.waitFor(() => {
      expect(sent(channel, 'close').at(-1)).toMatchObject({ id, reason: 'eof' });
    });
    mux.close();
  });

  it('routes guest to-host opens to a handler and enforces 32 connections', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    const handler = vi.fn();
    const detach = mux.onToHost('egress', handler);
    for (let i = 0; i < 32; i++) {
      channel.receiveFrame({
        v: 1,
        s: 'port',
        t: 'open',
        id: `guest-${i}`,
        dir: 'to-host',
        target: 'egress',
      });
    }
    await vi.waitFor(() => {
      expect(handler).toHaveBeenCalledTimes(32);
    });
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'overflow',
      dir: 'to-host',
      target: 'egress',
    });
    await vi.waitFor(() => {
      expect(sent(channel, 'open-ack').at(-1)).toMatchObject({
        id: 'overflow',
        ok: false,
        reason: 'limit',
      });
    });
    channel.receiveFrame({ v: 1, s: 'port', t: 'close', id: 'guest-0', reason: 'eof' });
    detach();
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'unavailable',
      dir: 'to-host',
      target: 'egress',
    });
    await vi.waitFor(() => {
      expect(sent(channel, 'open-ack').at(-1)).toMatchObject({
        id: 'unavailable',
        ok: false,
        reason: 'unavailable',
      });
    });
    mux.close();
  });

  it('limits host to-guest connections independently', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    await mux.allow([4200]);
    for (let i = 0; i < 32; i++) {
      const pending = mux.openToGuest(4200);
      await vi.waitFor(() => {
        expect(sent(channel, 'open')).toHaveLength(i + 1);
      });
      const id = sent(channel, 'open')[i]?.id;
      if (!id) throw new Error('missing connection id');
      channel.receiveFrame({ v: 1, s: 'port', t: 'open-ack', id, ok: true });
      await pending;
    }
    await expect(mux.openToGuest(4200)).rejects.toThrow('limit');
    mux.close();
  });

  it('closes the channel when the guest acknowledges more bytes than were sent', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    await mux.allow([4200]);
    const { id } = await opened(channel, mux, 4200);
    channel.receiveFrame({ v: 1, s: 'port', t: 'ack', id, bytes: 1 });
    expect(channel.isClosed).toBe(true);
    mux.close();
  });

  it('stops answering guest frames after close and tears down open connections', async () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    const handler = vi.fn();
    mux.onToHost('egress', handler);
    await mux.allow([4200]);
    await opened(channel, mux, 4200);
    mux.close();
    expect(mux.isClosed).toBe(true);
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'after-close',
      dir: 'to-host',
      target: 'egress',
    });
    expect(handler).not.toHaveBeenCalled();
    expect(sent(channel, 'open-ack')).toHaveLength(0);
  });

  it('replaces a closed mux on the same channel and refuses closed channels', () => {
    const channel = createFakeGuestVmChannel();
    const first = getChannelPortMux(channel);
    expect(getChannelPortMux(channel)).toBe(first);
    first.close();
    const second = getChannelPortMux(channel);
    expect(second).not.toBe(first);
    second.close();
    channel.close();
    expect(() => getChannelPortMux(channel)).toThrow('Channel is closed');
  });

  it('closes the channel on malformed port frames', () => {
    const channel = createFakeGuestVmChannel();
    const mux = new VmPortMux(channel);
    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'bad',
      dir: 'to-host',
      target: 'shell',
    });
    expect(channel.isClosed).toBe(true);
    mux.close();
  });
});
