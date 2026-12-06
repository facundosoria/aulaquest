import { describe, expect, it } from 'vitest';
import { SANDBOX_FIX_HINT, exitStatusOf, needsNoSandbox } from './linux-sandbox';

describe('exitStatusOf (what the dev launcher exits with)', () => {
  it('passes the exit code of the child through', () => {
    expect(exitStatusOf(0, null)).toBe(0);
    expect(exitStatusOf(3, null)).toBe(3);
  });

  it('reports a child killed by a signal as a failure (128 + signal number)', () => {
    expect(exitStatusOf(null, 'SIGTERM')).toBe(143);
    expect(exitStatusOf(null, 'SIGINT')).toBe(130);
    expect(exitStatusOf(null, 'SIGKILL')).toBe(137);
  });

  it('never reports success when it knows neither a code nor a signal', () => {
    expect(exitStatusOf(null, null)).toBe(1);
  });
});

const REGULAR_FILE = 0o100000;
const SETUID = 0o4000;

describe('needsNoSandbox (development start on Linux)', () => {
  it('asks for --noSandbox when the helper is not owned by root', () => {
    expect(
      needsNoSandbox({
        platform: 'linux',
        sandbox: { uid: 1000, mode: REGULAR_FILE | 0o755 },
      }),
    ).toBe(true);
  });

  it('asks for --noSandbox when the helper is root-owned but not setuid', () => {
    expect(
      needsNoSandbox({ platform: 'linux', sandbox: { uid: 0, mode: REGULAR_FILE | 0o755 } }),
    ).toBe(true);
  });

  it('keeps the sandbox when the helper is root-owned with the setuid bit (mode 4755)', () => {
    expect(
      needsNoSandbox({
        platform: 'linux',
        sandbox: { uid: 0, mode: REGULAR_FILE | SETUID | 0o755 },
      }),
    ).toBe(false);
  });

  it('leaves it to Electron when the helper cannot be found', () => {
    expect(needsNoSandbox({ platform: 'linux', sandbox: undefined })).toBe(false);
  });

  it.each(['win32', 'darwin'] as const)('never changes anything on %s', (platform) => {
    expect(needsNoSandbox({ platform, sandbox: { uid: 1000, mode: REGULAR_FILE | 0o755 } })).toBe(
      false,
    );
  });

  it('tells how to keep the sandbox instead', () => {
    expect(SANDBOX_FIX_HINT).toContain('chown root:root');
    expect(SANDBOX_FIX_HINT).toContain('chmod 4755');
  });
});
