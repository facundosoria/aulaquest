import { validateResourceLimits } from '../../runtime/cgroups-limiter.mjs';
import { MAX_BIND_TCP_PORTS, validateBindTcpPorts } from '../../runtime/landlock-policy.mjs';

/** Limits of the build profile (today's limits, unchanged). */
export const SANDBOX_LIMITS = Object.freeze({ cpus: 2, memoryMb: 1536, pids: 512 });

export const PROFILE_BUILD = 'build';
export const PROFILE_SERVER = 'server';

/**
 * Resolves what a sandboxed process may use. BUILD/TEST keep the command timeout and the default
 * limits. A SERVER (a RUN with a declared port) has no timeout: it lives until it is stopped or the
 * session ends, it may bind only its declared ports, and its cgroup takes the stack limits of its
 * toolchain (`limits`, from the exec frame), falling back to the default when none came.
 */
export function resolveSandboxProfile(
  profile = PROFILE_BUILD,
  { runTimeoutMs, bindTcpPorts = [], limits = undefined } = {},
) {
  if (profile === PROFILE_BUILD) {
    if (bindTcpPorts.length > 0) throw new Error('build-profile-no-bind');
    return { timeoutMs: runTimeoutMs, limits: SANDBOX_LIMITS, bindTcpPorts: [] };
  }
  if (profile === PROFILE_SERVER) {
    const ports = validateBindTcpPorts(bindTcpPorts);
    if (ports.length === 0 || ports.length > MAX_BIND_TCP_PORTS)
      throw new Error('server-needs-port');
    const source = limits ?? SANDBOX_LIMITS;
    // Only the three cgroup fields are taken; the validator throws on anything the cgroup cannot hold.
    const serverLimits = { cpus: source.cpus, memoryMb: source.memoryMb, pids: source.pids };
    validateResourceLimits(serverLimits);
    return { timeoutMs: null, limits: serverLimits, bindTcpPorts: ports };
  }
  throw new Error(`unknown-sandbox-profile: ${String(profile)}`);
}
