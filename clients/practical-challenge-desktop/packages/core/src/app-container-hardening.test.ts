import { describe, expect, it } from 'vitest';
import {
  APP_CONTAINER_HARDENING,
  APP_CONTAINER_UID,
  SANDBOX_REMEDIATION,
  hardeningArgs,
} from './app-container-hardening';

const args = hardeningArgs();

describe('app container hardening flags', () => {
  it('drops every capability and adds back only what the entrypoint needs to become uid 1000', () => {
    expect(args).toContain('--cap-drop=ALL');
    const added = args.filter((a) => a.startsWith('--cap-add='));
    expect(added.sort()).toEqual(['--cap-add=SETGID', '--cap-add=SETUID']);
    expect(APP_CONTAINER_UID).toBe(1000);
  });

  it('forbids privilege gain and keeps the root filesystem read-only with tmpfs for scratch space', () => {
    expect(args).toContain('--security-opt=no-new-privileges');
    expect(args).toContain('--read-only');
    expect(args.some((a) => a.startsWith('--tmpfs=/tmp:'))).toBe(true);
    expect(args.some((a) => a.startsWith('--tmpfs=/home/tpi:'))).toBe(true);
  });

  it('lets Chromium create its own namespace sandbox (Docker default seccomp blocks user namespaces)', () => {
    expect(args).toContain('--security-opt=seccomp=unconfined');
  });

  it('bounds memory, processes and shared memory', () => {
    expect(args.some((a) => /^--memory=\d+[mg]$/.test(a))).toBe(true);
    expect(args.some((a) => /^--pids-limit=\d+$/.test(a))).toBe(true);
    expect(args.some((a) => /^--shm-size=\d+[mg]$/.test(a))).toBe(true);
  });

  it('guarantees the app 512 MB and caps it at 2 GB (decision D5)', () => {
    expect(args).toContain('--memory-reservation=512m');
    expect(args).toContain('--memory=2g');
  });

  it('gives the app no swap beyond its memory limit', () => {
    const memory = args.find((a) => a.startsWith('--memory='));
    const swap = args.find((a) => a.startsWith('--memory-swap='));
    expect(memory).toBeDefined();
    expect(swap?.split('=')[1]).toBe(memory?.split('=')[1]);
  });

  it('gives the app longer than its own quit deadline (15 s) before docker stop kills it', () => {
    const stop = args.find((a) => a.startsWith('--stop-timeout='));
    expect(stop).toBeDefined();
    expect(Number(stop?.split('=')[1])).toBeGreaterThan(15);
  });

  it('never grants what the hardening exists to avoid', () => {
    const joined = args.join(' ');
    expect(joined).not.toMatch(
      /--privileged|--network|--net=|--pid=|--ipc=|--userns=|SYS_ADMIN|--no-sandbox/,
    );
  });

  it('explains every flag (docs/container-mode.md renders these reasons)', () => {
    for (const flag of APP_CONTAINER_HARDENING) {
      expect(flag.args.length).toBeGreaterThan(0);
      expect(flag.why.length).toBeGreaterThan(20);
    }
  });

  it('every argument is a single token without whitespace (safe to place in any shell)', () => {
    for (const a of args) expect(a).toMatch(/^--[a-z-]+(=[A-Za-z0-9_=:,/.-]+)?$/);
  });

  it('tells the student how to get the sandbox flag back', () => {
    expect(SANDBOX_REMEDIATION).toContain('seccomp=unconfined');
  });
});
