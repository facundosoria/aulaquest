import { describe, expect, it, vi } from 'vitest';
import { createWebIpcBus } from './web-ipc-bus';

describe('createWebIpcBus', () => {
  it('invokes a registered handler with the arguments and returns its result', async () => {
    const bus = createWebIpcBus();
    bus.handle('math:add', (a, b) => (a as number) + (b as number));

    await expect(bus.invoke('math:add', [2, 3])).resolves.toBe(5);
    expect(bus.hasChannel('math:add')).toBe(true);
    expect(bus.hasChannel('math:sub')).toBe(false);
  });

  it('awaits async handlers', async () => {
    const bus = createWebIpcBus();
    bus.handle('later', () => Promise.resolve('done'));

    await expect(bus.invoke('later', [])).resolves.toBe('done');
  });

  it('turns a synchronous throw into a rejection', async () => {
    const bus = createWebIpcBus();
    bus.handle('boom', () => {
      throw new Error('sync failure');
    });

    await expect(bus.invoke('boom', [])).rejects.toThrow('sync failure');
  });

  it('rejects an unknown channel', async () => {
    const bus = createWebIpcBus();

    await expect(bus.invoke('nope', [])).rejects.toThrow('Unknown channel');
  });

  it('throws on a duplicate registration', () => {
    const bus = createWebIpcBus();
    bus.handle('dup', () => 1);

    expect(() => {
      bus.handle('dup', () => 2);
    }).toThrow();
  });

  it('accepts and ignores the trusted option', async () => {
    const bus = createWebIpcBus();
    bus.handle('open', () => 'ok', { trusted: false });
    bus.handle('guarded', () => 'ok2', { trusted: true });

    await expect(bus.invoke('open', [])).resolves.toBe('ok');
    await expect(bus.invoke('guarded', [])).resolves.toBe('ok2');
  });

  it('fans a broadcast out to every subscriber', () => {
    const bus = createWebIpcBus();
    const a = vi.fn();
    const b = vi.fn();
    bus.subscribe(a);
    bus.subscribe(b);

    bus.broadcast('evt', { n: 1 });

    expect(a).toHaveBeenCalledWith('evt', { n: 1 });
    expect(b).toHaveBeenCalledWith('evt', { n: 1 });
  });

  it('passes an undefined payload through and keeps null', () => {
    const bus = createWebIpcBus();
    const listener = vi.fn();
    bus.subscribe(listener);

    bus.broadcast('none');
    bus.broadcast('nil', null);

    expect(listener).toHaveBeenNthCalledWith(1, 'none', undefined);
    expect(listener).toHaveBeenNthCalledWith(2, 'nil', null);
  });

  it('stops delivering after unsubscribe', () => {
    const bus = createWebIpcBus();
    const listener = vi.fn();
    const unsubscribe = bus.subscribe(listener);

    unsubscribe();
    bus.broadcast('evt');

    expect(listener).not.toHaveBeenCalled();
  });

  it('isolates a throwing listener and reports it through onError', () => {
    const onError = vi.fn();
    const bus = createWebIpcBus({ onError });
    const failure = new Error('listener broke');
    const healthy = vi.fn();
    bus.subscribe(() => {
      throw failure;
    });
    bus.subscribe(healthy);

    expect(() => {
      bus.broadcast('evt', 1);
    }).not.toThrow();
    expect(healthy).toHaveBeenCalledWith('evt', 1);
    expect(onError).toHaveBeenCalledWith('evt', failure);
  });

  it('survives a throwing listener without an onError dependency', () => {
    const bus = createWebIpcBus();
    bus.subscribe(() => {
      throw new Error('x');
    });

    expect(() => {
      bus.broadcast('evt');
    }).not.toThrow();
  });

  it('tolerates a listener unsubscribing during a broadcast', () => {
    const bus = createWebIpcBus();
    const second = vi.fn();
    const unsubscribeFirst = bus.subscribe(() => {
      unsubscribeFirst();
    });
    bus.subscribe(second);

    bus.broadcast('evt');

    expect(second).toHaveBeenCalledTimes(1);
  });
});
