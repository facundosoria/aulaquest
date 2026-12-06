import { describe, expect, it, vi } from 'vitest';

import { createFakeGuestVm, type GuestVmChannel } from '@tpi/core';
import { attachGuestChannelProcess } from './guest-channel-process';
import { getVmPortMux } from './vm-port-mux';

describe('attachGuestChannelProcess', () => {
  it('attaches one port mux to the shared VM channel and routes frames both ways', async () => {
    const vm = createFakeGuestVm();
    const channel = vm.getChannel('vm-session');
    const control = attachGuestChannelProcess(channel, 'control', () => undefined);
    const runner = attachGuestChannelProcess(channel, 'runner', () => undefined);
    const mux = getVmPortMux(vm, 'vm-session');
    expect(getVmPortMux(vm, 'vm-session')).toBe(mux);
    const onToHost = vi.fn();
    mux.onToHost('egress', onToHost);

    channel.receiveFrame({
      v: 1,
      s: 'port',
      t: 'open',
      id: 'relay',
      dir: 'to-host',
      target: 'egress',
    });
    await vi.waitFor(() => {
      expect(onToHost).toHaveBeenCalledOnce();
    });
    expect(channel.sentFrames).toContainEqual({
      v: 1,
      s: 'port',
      t: 'open-ack',
      id: 'relay',
      ok: true,
    });
    await mux.allow([4200]);
    expect(channel.sentFrames).toContainEqual({
      v: 1,
      s: 'port',
      t: 'allow',
      id: 'allow',
      ports: [4200],
    });

    control.stop();
    runner.stop();
    expect(getVmPortMux(vm, 'vm-session')).toBe(mux);
    mux.close();
  });

  it('preserves control protocol frames while adding only the VM envelope', async () => {
    const vm = createFakeGuestVm();
    const channel = vm.getChannel('vm-session');
    const stdout = vi.fn();
    const process = attachGuestChannelProcess(channel, 'control', stdout);

    process.write('{"t":"bootstrap","sessionId":"s1"}\n');

    expect(channel.sentFrames).toEqual([{ v: 1, s: 'control', t: 'bootstrap', sessionId: 's1' }]);
    channel.receiveFrame({ v: 1, s: 'control', t: 'ready', sessionId: 's1' });
    expect(stdout).toHaveBeenCalledWith('{"t":"ready","sessionId":"s1"}\n');
    process.stop();
    await expect(process.done).resolves.toEqual({ exitCode: 0 });
    expect(channel.isClosed).toBe(false);
  });

  it('does not leak frames from another VM stream', () => {
    const vm = createFakeGuestVm();
    const stdout = vi.fn();
    attachGuestChannelProcess(vm.getChannel('vm-session'), 'runner', stdout);
    vm.getChannel('vm-session').receiveFrame({ v: 1, s: 'control', t: 'ready' });
    expect(stdout).not.toHaveBeenCalled();
  });

  it('strips the transport id and cannot be redirected by protocol fields', () => {
    const vm = createFakeGuestVm();
    const channel = vm.getChannel('vm-session');
    const stdout = vi.fn();
    attachGuestChannelProcess(channel, 'control', stdout);
    channel.receiveFrame({ v: 1, s: 'control', id: 'transport-id', t: 'ready' });
    expect(stdout).toHaveBeenCalledWith('{"t":"ready"}\n');
    const other = attachGuestChannelProcess(channel, 'control', () => undefined);
    other.write('{"v":9,"s":"git","t":"capture","event":{}}\n');
    expect(channel.sentFrames.at(-1)).toEqual({ v: 1, s: 'control', t: 'capture', event: {} });
  });

  it('fails closed on malformed host input', async () => {
    const vm = createFakeGuestVm();
    const stderr = vi.fn();
    const process = attachGuestChannelProcess(
      vm.getChannel('vm-session'),
      'control',
      () => undefined,
      stderr,
    );
    process.write('{not-json}\n');
    expect(stderr).toHaveBeenCalledWith('guest-channel-invalid-json');
    await expect(process.done).resolves.toEqual({ exitCode: null });
  });
});

describe('attachGuestChannelProcess failure paths', () => {
  it('ends the process when a line has no message type', async () => {
    const vm = createFakeGuestVm();
    const channel = vm.getChannel('vm-session');
    const stderr = vi.fn();
    const process = attachGuestChannelProcess(channel, 'control', () => undefined, stderr);

    process.write('{"payload":1}');

    await expect(process.done).resolves.toEqual({ exitCode: null });
    expect(stderr).toHaveBeenCalledWith('guest-channel-missing-type');
    expect(channel.sentFrames).toEqual([]);
  });

  it('reports a rejected send and ends the process with its message', async () => {
    const rejected: GuestVmChannel = {
      send: () => Promise.reject(new Error('link dropped')),
      onMessage: () => () => undefined,
      close: () => undefined,
      isClosed: false,
    };
    const stderr = vi.fn();
    const process = attachGuestChannelProcess(rejected, 'runner', () => undefined, stderr);

    process.write('{"t":"run"}');

    await expect(process.done).resolves.toEqual({ exitCode: null });
    expect(stderr).toHaveBeenCalledWith('link dropped');
  });

  it('reports a generic failure when a rejected send carries no message', async () => {
    const rejected: GuestVmChannel = {
      // A non-Error rejection is the case this test covers: the adapter must not read `.message`.
      // eslint-disable-next-line @typescript-eslint/prefer-promise-reject-errors
      send: () => Promise.reject('not an error'),
      onMessage: () => () => undefined,
      close: () => undefined,
      isClosed: false,
    };
    const stderr = vi.fn();
    const process = attachGuestChannelProcess(rejected, 'runner', () => undefined, stderr);

    process.write('{"t":"run"}');

    await expect(process.done).resolves.toEqual({ exitCode: null });
    expect(stderr).toHaveBeenCalledWith('guest-channel-send-failed');
  });

  it('accepts attachment without a stderr handler and still reports bad input', async () => {
    const vm = createFakeGuestVm();
    const process = attachGuestChannelProcess(
      vm.getChannel('vm-session'),
      'control',
      () => undefined,
    );

    expect(() => {
      process.write('not json');
    }).not.toThrow();
    await expect(process.done).resolves.toEqual({ exitCode: null });
  });
});
