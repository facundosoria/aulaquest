import { describe, expect, it, vi } from 'vitest';
import { createRunControl } from './sql-run-control';

interface Deferred<T> {
  readonly promise: Promise<T>;
  readonly resolve: (value: T) => void;
  readonly reject: (reason: unknown) => void;
}

function deferred<T>(): Deferred<T> {
  let resolve: (value: T) => void = () => undefined;
  let reject: (reason: unknown) => void = () => undefined;
  const promise = new Promise<T>((done, fail) => {
    resolve = done;
    reject = fail;
  });
  return { promise, resolve, reject };
}

function setup() {
  const runs: Deferred<string>[] = [];
  const cancels: Deferred<undefined>[] = [];
  const onResult = vi.fn<(result: string) => void>();
  const onFailure = vi.fn<(error: unknown) => void>();
  const onCancel = vi.fn<(outcome: 'confirmed' | 'failed') => void>();
  const control = createRunControl<string>({
    run: () => {
      const next = deferred<string>();
      runs.push(next);
      return next.promise;
    },
    cancel: () => {
      const next = deferred<undefined>();
      cancels.push(next);
      return next.promise;
    },
    onResult,
    onFailure,
    onCancel,
    onChange: () => undefined,
  });
  return { control, runs, cancels, onResult, onFailure, onCancel };
}

const tick = (): Promise<void> =>
  new Promise((done) => {
    setTimeout(done, 0);
  });

describe('SQL trial and cancellation control', () => {
  it('never overlaps two trials', () => {
    const { control } = setup();
    expect(control.start('a')).toBe(true);
    expect(control.start('b')).toBe(false);
  });

  it('releases the screen when the trial ends', async () => {
    const { control, runs, onResult } = setup();
    control.start('a');
    runs[0]?.resolve('rows');
    await tick();
    expect(onResult).toHaveBeenCalledWith('rows');
    expect(control.running()).toBe(false);
    expect(control.start('b')).toBe(true);
  });

  it('does not start another trial until the cancellation is confirmed', async () => {
    const { control, cancels } = setup();
    control.start('a');
    expect(control.stop()).toBe(true);
    expect(control.cancelling()).toBe(true);
    expect(control.start('b')).toBe(false);
    cancels[0]?.resolve(undefined);
    await tick();
    expect(control.cancelling()).toBe(false);
    expect(control.start('b')).toBe(true);
  });

  it('drops the result of a trial whose cancellation was confirmed', async () => {
    const { control, runs, cancels, onResult, onCancel } = setup();
    control.start('a');
    control.stop();
    cancels[0]?.resolve(undefined);
    await tick();
    runs[0]?.resolve('late rows');
    await tick();
    expect(onCancel).toHaveBeenCalledWith('confirmed');
    expect(onResult).not.toHaveBeenCalled();
  });

  // Regresión del review de la PR 88: un Stop fallido dejaba la pantalla ocupada para siempre.
  it('releases the screen when the cancellation fails and the original trial then completes', async () => {
    const { control, runs, cancels, onResult, onCancel } = setup();
    control.start('a');
    control.stop();
    cancels[0]?.reject(new Error('503'));
    await tick();
    expect(onCancel).toHaveBeenCalledWith('failed');
    expect(control.running()).toBe(true);
    expect(control.start('b')).toBe(false);

    runs[0]?.resolve('rows');
    await tick();

    expect(onResult).toHaveBeenCalledWith('rows');
    expect(control.running()).toBe(false);
    expect(control.cancelling()).toBe(false);
    expect(control.start('b')).toBe(true);
  });

  it('releases the screen when the original trial fails after a failed cancellation', async () => {
    const { control, runs, cancels, onFailure } = setup();
    control.start('a');
    control.stop();
    cancels[0]?.reject(new Error('503'));
    await tick();
    runs[0]?.reject(new Error('timeout'));
    await tick();
    expect(onFailure).toHaveBeenCalledTimes(1);
    expect(control.start('b')).toBe(true);
  });

  it('allows asking to stop again after a failed cancellation, and a second one can succeed', async () => {
    const { control, cancels } = setup();
    control.start('a');
    control.stop();
    cancels[0]?.reject(new Error('503'));
    await tick();
    expect(control.stop()).toBe(true);
    cancels[1]?.resolve(undefined);
    await tick();
    expect(control.running()).toBe(false);
    expect(control.start('b')).toBe(true);
  });

  it('refuses to stop when nothing runs or a cancellation is already in flight', () => {
    const { control } = setup();
    expect(control.stop()).toBe(false);
    control.start('a');
    expect(control.stop()).toBe(true);
    expect(control.stop()).toBe(false);
  });
});
