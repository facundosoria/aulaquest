import { describe, expect, it } from 'vitest';
import type { IdeStatus } from '../shared/ipc';
import { describeIdeAccess, describeIdeStatus } from './ide-status';

const enabled = (status: IdeStatus): string[] =>
  Object.entries(describeIdeStatus(status).actions)
    .filter(([, on]) => on)
    .map(([name]) => name);

const degraded = (phase: 'waiting' | 'recovering' | 'failed'): IdeStatus => ({
  state: 'degraded',
  component: 'ide',
  phase,
  title: 'The IDE stopped',
  detail: 'Your files are safe in the workspace.',
});

describe('describeIdeStatus', () => {
  it('offers only the controls that make sense in each state', () => {
    expect(enabled({ state: 'idle' })).toEqual([]);
    expect(enabled({ state: 'starting', step: 'image' })).toEqual([]);
    expect(enabled({ state: 'running', url: 'http://127.0.0.1:8443/', port: 8443 })).toEqual([
      'open',
      'stop',
      'close',
    ]);
    expect(enabled({ state: 'stopped' })).toEqual(['close']);
    expect(enabled({ state: 'closing' })).toEqual([]);
    expect(enabled({ state: 'error', message: 'x' })).toEqual(['close']);
  });

  it('shows the URL when running and the readable message on error', () => {
    const running = describeIdeStatus({
      state: 'running',
      url: 'http://127.0.0.1:51234/',
      port: 51234,
    });
    expect(running.tone).toBe('ok');
    expect(running.title).toBe('El editor está en ejecución');
    expect(running.tile).toBe('En ejecución');
    const failed = describeIdeStatus({ state: 'error', message: 'Docker is not reachable.' });
    expect(failed.tone).toBe('fail');
    expect(failed.detail).toBe('Docker is not reachable.');
  });

  it('keeps a standing notice visible while the IDE runs, healthy or not', () => {
    const base = { state: 'running', url: 'http://127.0.0.1:8443/', port: 8443 } as const;
    const notice = 'The editor has no way to reach the platform until it is fixed.';
    expect(describeIdeStatus({ ...base, notice }).detail).toContain(notice);
    expect(describeIdeStatus({ ...base, health: 'unhealthy', notice }).detail).toContain(notice);
    expect(describeIdeStatus(base).detail).not.toContain('platform');
  });

  it('names the part that stopped and what the student can do about it', () => {
    const base = { state: 'running', url: 'http://127.0.0.1:8443/', port: 8443 } as const;
    const gateway = describeIdeStatus({ ...base, health: 'unhealthy', failing: 'editor-gateway' });
    expect(gateway.title).toBe('Se detuvo la puerta del editor');
    expect(gateway.detail).toMatch(/Detener” y después “Reanudar/);
    const proxy = describeIdeStatus({ ...base, health: 'unhealthy', failing: 'ide-proxy' });
    expect(proxy.title).toBe('Se detuvo el proxy de red del editor');
    expect(proxy.detail).toMatch(/Detener” y después “Reanudar/);
    const editor = describeIdeStatus({ ...base, health: 'unhealthy', failing: 'editor' });
    expect(editor.title).toBe('El editor no responde');
    // Without a diagnosis it stays the generic message.
    expect(describeIdeStatus({ ...base, health: 'unhealthy' }).title).toBe(editor.title);
    for (const view of [gateway, proxy, editor]) {
      expect(view.tone).toBe('fail');
      expect(
        Object.entries(view.actions)
          .filter(([, on]) => on)
          .map(([name]) => name),
      ).toEqual(['open', 'stop', 'close']);
    }
  });

  it('shows a degraded environment with the fixed sentences of the supervisor (DSK-015)', () => {
    const waiting = describeIdeStatus({
      state: 'degraded',
      component: 'engine',
      phase: 'waiting',
      title: 'Docker stopped',
      detail: 'Your files are safe in the workspace. Start Docker.',
    });
    expect(waiting).toMatchObject({
      tone: 'fail',
      title: 'Docker stopped',
      detail: 'Your files are safe in the workspace. Start Docker.',
    });
    // Nothing to press while the app waits or restarts by itself, except ending the session.
    expect(enabled(degraded('waiting'))).toEqual(['close']);
    expect(enabled(degraded('recovering'))).toEqual(['close']);
    expect(describeIdeStatus(degraded('recovering')).tone).toBe('busy');
  });

  it('offers "Restart the environment" once the automatic restarts stopped', () => {
    const failed = describeIdeStatus(degraded('failed'));
    expect(failed.tone).toBe('fail');
    expect(failed.resumeLabel).toBe('Reiniciar el entorno');
    expect(enabled(degraded('failed'))).toEqual(['resume', 'close']);
    expect(describeIdeStatus({ state: 'stopped' }).resumeLabel).toBeUndefined();
  });

  it('describes every start step, including a long first build', () => {
    for (const step of ['image', 'workspace', 'container', 'waiting', 'resuming'] as const) {
      const view = describeIdeStatus({ state: 'starting', step });
      expect(view.tone).toBe('busy');
      expect(view.detail.length).toBeGreaterThan(10);
    }
    expect(describeIdeStatus({ state: 'starting', step: 'image' }).detail).toMatch(
      /varios minutos/,
    );
  });
});

describe('describeIdeAccess', () => {
  const running: IdeStatus = { state: 'running', url: 'http://127.0.0.1:51234/', port: 51234 };

  it('keeps the native window flow in the desktop app', () => {
    expect(describeIdeAccess(running, false)).toEqual({ kind: 'native' });
  });

  it('offers the link when the web UI runs the IDE', () => {
    expect(describeIdeAccess(running, true)).toEqual({
      kind: 'link',
      href: '/ide/open',
      label: 'Abrir el editor',
    });
  });

  it('offers the link for an unhealthy but running IDE too', () => {
    const unhealthy: IdeStatus = { ...running, health: 'unhealthy' };

    expect(describeIdeAccess(unhealthy, true).kind).toBe('link');
  });

  it('offers no link while the IDE is not running', () => {
    expect(describeIdeAccess({ state: 'idle' }, true)).toEqual({ kind: 'none' });
    expect(describeIdeAccess({ state: 'starting', step: 'image' }, true)).toEqual({ kind: 'none' });
    expect(describeIdeAccess({ state: 'stopped' }, true)).toEqual({ kind: 'none' });
    expect(describeIdeAccess({ state: 'error', message: 'x' }, true)).toEqual({ kind: 'none' });
  });

  it('does not talk about an editor window in the browser', () => {
    const view = describeIdeStatus(running, true);

    expect(view.detail).not.toContain('propia ventana');
    expect(view.detail).toContain('Abrir el editor');
    expect(describeIdeStatus(running).detail).toContain('propia ventana');
  });
});
