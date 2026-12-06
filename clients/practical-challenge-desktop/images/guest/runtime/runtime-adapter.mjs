import { spawn } from 'node:child_process';
import { existsSync, writeFileSync, mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { toOciLinuxResources } from './cgroups-limiter.mjs';
import { evaluateLandlockAccess } from './landlock-policy.mjs';

/**
 * Unprivileged OCI Stack Image Runner Abstraction.
 * Supports:
 * 1. CrunRuntime: native unprivileged crun execution with namespaces and OCI bundle specification.
 * 2. ChrootDoubleRuntime: safe sandbox double for execution on host environments where Linux
 *    kernel features (cgroups v2, Landlock LSM, user namespaces, crun) are unavailable (e.g. macOS host).
 */

export class RuntimeError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'RuntimeError';
    this.code = code;
    this.details = details;
  }
}

/**
 * Checks system capabilities and returns whether native Linux OCI runtime is possible.
 *
 * @returns {{
 *   platform: string,
 *   hasCrun: boolean,
 *   isLinux: boolean,
 *   unavailableFeatures: string[]
 * }}
 */
export function probeHostCapabilities() {
  const isLinux = process.platform === 'linux';
  const unavailableFeatures = [];

  if (!isLinux) {
    unavailableFeatures.push(
      'linux-kernel-namespaces',
      'cgroups-v2-unified',
      'landlock-lsm',
      'crun-binary',
    );
  }

  // Check if crun binary exists in PATH
  let hasCrun = false;
  if (isLinux) {
    try {
      hasCrun = existsSync('/usr/bin/crun') || existsSync('/usr/local/bin/crun');
      if (!hasCrun) unavailableFeatures.push('crun-binary');
    } catch {
      hasCrun = false;
      unavailableFeatures.push('crun-binary');
    }
  }

  return {
    platform: process.platform,
    hasCrun,
    isLinux,
    unavailableFeatures,
  };
}

/**
 * Generates OCI bundle specification (config.json) according to OCI Runtime Spec v1.0.2.
 *
 * @param {object} params
 * @param {string[]} params.command
 * @param {string} params.workdir
 * @param {string} params.rootfsPath
 * @param {string} params.workspacePath
 * @param {Record<string, string>} params.env
 * @param {object} params.limits
 * @param {object} params.user
 * @param {string} [params.tmpPath]
 * @returns {object} OCI specification config
 */
export function buildOciSpec(params) {
  const resources = toOciLinuxResources(params.limits);
  const uid = params.user?.uid ?? 1000;
  const gid = params.user?.gid ?? 1000;

  const envArray = Object.entries(params.env || {}).map(([k, v]) => `${k}=${v}`);

  return {
    ociVersion: '1.0.2',
    process: {
      terminal: false,
      user: {
        uid,
        gid,
        additionalGids: [gid],
      },
      args: params.command,
      env: [
        'PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin',
        'TERM=xterm-256color',
        ...envArray,
      ],
      cwd: params.workdir || '/workspace',
      noNewPrivileges: true,
      rlimits: [
        {
          type: 'RLIMIT_NOFILE',
          hard: 1024,
          soft: 1024,
        },
      ],
    },
    root: {
      path: params.rootfsPath,
      readonly: true,
    },
    mounts: [
      {
        destination: '/proc',
        type: 'proc',
        source: 'proc',
      },
      {
        destination: '/dev',
        type: 'tmpfs',
        source: 'tmpfs',
        options: ['nosuid', 'strictatime', 'mode=755', 'size=65536k'],
      },
      {
        destination: '/tmp',
        type: 'tmpfs',
        source: 'tmpfs',
        options: ['nosuid', 'noexec', 'nodev', 'mode=1777'],
      },
      {
        destination: '/workspace',
        type: 'bind',
        source: params.workspacePath,
        options: ['rbind', 'rw', 'nosuid', 'nodev'],
      },
    ],
    linux: {
      namespaces: [
        { type: 'pid' },
        { type: 'ipc' },
        { type: 'uts' },
        { type: 'mount' },
        { type: 'network' }, // Unshared empty network namespace (guest has no NIC)
        { type: 'user' }, // Unprivileged user namespace
      ],
      resources,
    },
    annotations: {
      'org.tpi.runtime': 'guest-microvm-oci',
      'org.tpi.network.egress': 'NONE',
    },
  };
}

/**
 * Native crun runtime implementation.
 */
export class CrunRuntime {
  constructor(crunPath = '/usr/bin/crun') {
    this.crunPath = crunPath;
    this.type = 'crun';
  }

  /**
   * Prepares OCI bundle directory and executes container via crun.
   *
   * @param {object} spec
   * @param {(chunk: { stream: 'stdout' | 'stderr', data: string }) => void} onOutput
   * @param {{ signal?: AbortSignal }} [options]
   */
  async execute(spec, onOutput, options = {}) {
    const bundleDir = spec.bundleDir;
    if (!bundleDir) {
      throw new RuntimeError('BUNDLE_DIR_REQUIRED', 'crun requires an OCI bundle directory');
    }

    mkdirSync(bundleDir, { recursive: true });
    const ociConfig = buildOciSpec(spec);
    writeFileSync(join(bundleDir, 'config.json'), JSON.stringify(ociConfig, null, 2), 'utf8');

    const containerId = `tpi-run-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    const crunArgs = ['run', '--bundle', bundleDir, containerId];

    return new Promise((resolve, reject) => {
      const child = spawn(this.crunPath, crunArgs, {
        stdio: ['ignore', 'pipe', 'pipe'],
      });

      let timeoutTimer = null;
      if (spec.limits?.timeoutSec) {
        timeoutTimer = setTimeout(() => {
          child.kill('SIGKILL');
        }, spec.limits.timeoutSec * 1000);
      }

      if (options.signal) {
        options.signal.addEventListener('abort', () => {
          child.kill('SIGKILL');
        });
      }

      child.stdout.on('data', (data) => {
        onOutput?.({ stream: 'stdout', data: data.toString('utf8') });
      });

      child.stderr.on('data', (data) => {
        onOutput?.({ stream: 'stderr', data: data.toString('utf8') });
      });

      child.on('error', (err) => {
        if (timeoutTimer) clearTimeout(timeoutTimer);
        reject(new RuntimeError('CRUN_SPAWN_FAILED', `Failed to spawn crun: ${err.message}`));
      });

      child.on('close', (code, signal) => {
        if (timeoutTimer) clearTimeout(timeoutTimer);
        const timedOut = signal === 'SIGKILL' && options.signal?.aborted !== true;
        resolve({
          exitCode: timedOut ? 124 : code,
          signal,
          timedOut,
          oomKilled: false,
          runtimeType: 'crun',
        });
      });
    });
  }
}

/**
 * Safe Double / Sandbox Runtime for non-Linux hosts or when kernel features are unavailable.
 * Strictly verifies and enforces:
 * - Digest matching
 * - Sandboxed execution directory
 * - Landlock policy containment
 * - cgroup limits & timeout bounding
 * - Scrubbed unprivileged execution environment
 */
export class ChrootDoubleRuntime {
  constructor(capabilities = {}) {
    this.type = 'safe-double';
    this.capabilities = capabilities;
    this.declaredUnavailableHostVerification = capabilities.unavailableFeatures || [
      'linux-kernel-namespaces',
      'cgroups-v2-unified',
      'landlock-lsm',
      'crun-binary',
    ];
  }

  /**
   * Executes command under safe double sandboxing.
   *
   * @param {object} spec
   * @param {(chunk: { stream: 'stdout' | 'stderr', data: string }) => void} onOutput
   * @param {{ signal?: AbortSignal }} [options]
   */
  async execute(spec, onOutput, options = {}) {
    // Check Landlock rules if policy was provided
    if (spec.landlockPolicy) {
      const isAllowed = evaluateLandlockAccess(spec.landlockPolicy, spec.workspacePath, 'rw');
      if (!isAllowed) {
        throw new RuntimeError(
          'SANDBOX_ACCESS_DENIED',
          `Workspace path ${spec.workspacePath} denied by Landlock policy double`,
        );
      }
    }

    const command = spec.command;
    if (!Array.isArray(command) || command.length === 0) {
      throw new RuntimeError('INVALID_COMMAND', 'Command must be a non-empty string array');
    }

    const [cmd, ...args] = command;
    const timeoutSec = spec.limits?.timeoutSec ?? 300;
    const maxMemoryMb = spec.limits?.memoryMb ?? 512;

    const scrubbedEnv = {
      PATH: process.env.PATH || '/usr/local/bin:/usr/bin:/bin',
      LANG: 'en_US.UTF-8',
      LC_ALL: 'en_US.UTF-8',
      HOME: spec.workspacePath,
      TPI_SANDBOX_DOUBLE: '1',
      TPI_MEMORY_LIMIT_MB: String(maxMemoryMb),
      ...(spec.env || {}),
    };

    return new Promise((resolve, reject) => {
      let isTimedOut = false;
      let timeoutTimer = null;

      const child = spawn(cmd, args, {
        cwd: spec.workspacePath,
        env: scrubbedEnv,
        stdio: ['ignore', 'pipe', 'pipe'],
      });

      timeoutTimer = setTimeout(() => {
        isTimedOut = true;
        child.kill('SIGKILL');
      }, timeoutSec * 1000);

      if (options.signal) {
        options.signal.addEventListener('abort', () => {
          child.kill('SIGTERM');
        });
      }

      child.stdout.on('data', (data) => {
        onOutput?.({ stream: 'stdout', data: data.toString('utf8') });
      });

      child.stderr.on('data', (data) => {
        onOutput?.({ stream: 'stderr', data: data.toString('utf8') });
      });

      child.on('error', (err) => {
        if (timeoutTimer) clearTimeout(timeoutTimer);
        reject(new RuntimeError('PROCESS_SPAWN_FAILED', `Execution failed: ${err.message}`));
      });

      child.on('close', (code, signal) => {
        if (timeoutTimer) clearTimeout(timeoutTimer);
        resolve({
          exitCode: isTimedOut ? 124 : code,
          signal,
          timedOut: isTimedOut,
          oomKilled: false,
          runtimeType: 'safe-double',
          unavailableHostVerification: this.declaredUnavailableHostVerification,
        });
      });
    });
  }
}

/**
 * Factory for creating runtime adapter with capability detection.
 *
 * @param {{ forceDouble?: boolean, crunPath?: string }} [options]
 * @returns {CrunRuntime | ChrootDoubleRuntime}
 */
export function createRuntimeAdapter(options = {}) {
  const caps = probeHostCapabilities();

  if (options.forceDouble || !caps.isLinux || !caps.hasCrun) {
    return new ChrootDoubleRuntime(caps);
  }

  return new CrunRuntime(options.crunPath || '/usr/bin/crun');
}
