import { describe, expect, it } from 'vitest';
import {
  PROFILE_BUILD,
  PROFILE_SERVER,
  SANDBOX_LIMITS,
  resolveSandboxProfile,
} from './sandbox-profile.mjs';

describe('sandbox-profile', () => {
  it('keeps the command timeout and the default limits for build', () => {
    expect(resolveSandboxProfile(PROFILE_BUILD, { runTimeoutMs: 600_000 })).toEqual({
      timeoutMs: 600_000,
      limits: SANDBOX_LIMITS,
      bindTcpPorts: [],
    });
  });

  it('has no timeout for a server and binds only its declared ports', () => {
    expect(
      resolveSandboxProfile(PROFILE_SERVER, { runTimeoutMs: 600_000, bindTcpPorts: [5173] }),
    ).toEqual({ timeoutMs: null, limits: SANDBOX_LIMITS, bindTcpPorts: [5173] });
  });

  it('refuses a build that asks for a bind port', () => {
    expect(() =>
      resolveSandboxProfile(PROFILE_BUILD, { runTimeoutMs: 1, bindTcpPorts: [5173] }),
    ).toThrow('build-profile-no-bind');
  });

  it('refuses a server without a declared port', () => {
    expect(() => resolveSandboxProfile(PROFILE_SERVER, { runTimeoutMs: 1 })).toThrow(
      'server-needs-port',
    );
  });

  it('refuses a server port outside the unprivileged range', () => {
    expect(() =>
      resolveSandboxProfile(PROFILE_SERVER, { runTimeoutMs: 1, bindTcpPorts: [80] }),
    ).toThrow('invalid bind port: 80');
  });

  it('refuses an unknown profile', () => {
    expect(() => resolveSandboxProfile('root', { runTimeoutMs: 1 })).toThrow(
      'unknown-sandbox-profile: root',
    );
  });
});

describe('sandbox-profile stack limits for the server', () => {
  const STACK_LIMITS = { cpus: 1.5, memoryMb: 1024, pids: 256 };

  it('gives a server the cgroup limits of its toolchain stack', () => {
    expect(
      resolveSandboxProfile(PROFILE_SERVER, {
        runTimeoutMs: 1,
        bindTcpPorts: [5173],
        limits: STACK_LIMITS,
      }).limits,
    ).toEqual(STACK_LIMITS);
  });

  it('keeps only the three cgroup fields of the given limits', () => {
    expect(
      resolveSandboxProfile(PROFILE_SERVER, {
        runTimeoutMs: 1,
        bindTcpPorts: [5173],
        limits: { ...STACK_LIMITS, timeoutSec: 60 },
      }).limits,
    ).toEqual(STACK_LIMITS);
  });

  it('falls back to the default limits when the frame carries none', () => {
    expect(
      resolveSandboxProfile(PROFILE_SERVER, { runTimeoutMs: 1, bindTcpPorts: [5173] }).limits,
    ).toEqual(SANDBOX_LIMITS);
  });

  it('refuses a server whose stack limits the cgroup cannot hold', () => {
    expect(() =>
      resolveSandboxProfile(PROFILE_SERVER, {
        runTimeoutMs: 1,
        bindTcpPorts: [5173],
        limits: { cpus: 1, memoryMb: 0, pids: 64 },
      }),
    ).toThrow(/memory/i);
  });

  it('keeps the default limits for build even when limits are given', () => {
    expect(
      resolveSandboxProfile(PROFILE_BUILD, { runTimeoutMs: 1, limits: STACK_LIMITS }).limits,
    ).toEqual(SANDBOX_LIMITS);
  });
});
