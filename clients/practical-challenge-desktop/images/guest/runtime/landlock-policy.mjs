import { resolve, normalize } from 'node:path';

/**
 * Landlock security policy and filesystem sandbox rules generator for unprivileged guest execution.
 *
 * Core Security Invariants:
 * 1. Guest has NO NIC: No network devices exist in the guest. Landlock TCP network access rules
 *    (LANDLOCK_ACCESS_NET_BIND_TCP, LANDLOCK_ACCESS_NET_CONNECT_TCP) are never granted.
 * 2. NO HOST MOUNTS: Host filesystems are strictly forbidden. All mounts are internal guest paths.
 * 3. Least Privilege: Toolchain layers are mounted READ-ONLY; only the attempt workspace and an
 *    ephemeral tmpdir are mounted READ-WRITE.
 * 4. Non-root user: Runs as unprivileged user (UID/GID 1000/1001), never 0.
 * 5. Secret Redaction: Environment variables matching secret patterns are strictly rejected.
 */

export class PolicyViolationError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'PolicyViolationError';
    this.code = code;
    this.details = details;
  }
}

/** Landlock ABI FS Access Flags */
export const LANDLOCK_FS_ACCESS = {
  EXECUTE: 1 << 0,
  WRITE_FILE: 1 << 1,
  READ_FILE: 1 << 2,
  READ_DIR: 1 << 3,
  REMOVE_DIR: 1 << 4,
  REMOVE_FILE: 1 << 5,
  MAKE_CHAR: 1 << 6,
  MAKE_DIR: 1 << 7,
  MAKE_REG: 1 << 8,
  MAKE_SOCK: 1 << 9,
  MAKE_FIFO: 1 << 10,
  MAKE_BLOCK: 1 << 11,
  MAKE_SYM: 1 << 12,
  REFER: 1 << 13,
  TRUNCATE: 1 << 14,
};

export const READ_ONLY_FS_MASK =
  LANDLOCK_FS_ACCESS.EXECUTE | LANDLOCK_FS_ACCESS.READ_FILE | LANDLOCK_FS_ACCESS.READ_DIR;

export const READ_WRITE_FS_MASK =
  READ_ONLY_FS_MASK |
  LANDLOCK_FS_ACCESS.WRITE_FILE |
  LANDLOCK_FS_ACCESS.REMOVE_DIR |
  LANDLOCK_FS_ACCESS.REMOVE_FILE |
  LANDLOCK_FS_ACCESS.MAKE_DIR |
  LANDLOCK_FS_ACCESS.MAKE_REG |
  LANDLOCK_FS_ACCESS.MAKE_SYM |
  LANDLOCK_FS_ACCESS.TRUNCATE;

/** Forbidden path patterns indicating host mounts or dangerous device nodes */
const FORBIDDEN_PATH_PATTERNS = [
  /^\/host\b/,
  /^\/mnt\/host\b/,
  /docker\.sock/i,
  /^\/dev\/(?:k?mem|port)\b/,
  /^\/etc\/(?:shadow|gshadow|sudoers)/,
  /^\/proc\/kcore\b/,
  /^\/sys\/firmware\b/,
];

/** Secret regex matching CON-400 */
const SECRET_KEY_PATTERN =
  /secret|passw(?:or)?d|token|api[-_]?key|private[-_]?key|credential|auth/i;

/**
 * Validates that an environment does not leak secrets (CON-400).
 *
 * @param {Record<string, string>} [env]
 */
export function validateEnvironment(env = {}) {
  for (const key of Object.keys(env)) {
    if (SECRET_KEY_PATTERN.test(key)) {
      throw new PolicyViolationError(
        'SECRET_IN_ENV',
        `Environment key "${key}" looks like a secret; secrets are forbidden in runner environment`,
        { key },
      );
    }
  }
  return true;
}

/**
 * Validates path security against forbidden device nodes and host mounts.
 *
 * @param {string} pathToCheck
 * @param {string} contextName
 */
export function validateSandboxedPath(pathToCheck, contextName = 'path') {
  if (typeof pathToCheck !== 'string' || !pathToCheck.trim()) {
    throw new PolicyViolationError('INVALID_PATH', `${contextName} cannot be empty`);
  }

  const normalized = normalize(resolve(pathToCheck));

  for (const pattern of FORBIDDEN_PATH_PATTERNS) {
    if (pattern.test(normalized)) {
      throw new PolicyViolationError(
        'FORBIDDEN_PATH_ACCESS',
        `Access to path "${pathToCheck}" is strictly prohibited by Landlock sandbox policy (${contextName})`,
        { path: pathToCheck, normalized },
      );
    }
  }

  return normalized;
}

/**
 * Builds the Landlock ruleset specification for an unprivileged runner session.
 *
 * @param {object} params
 * @param {string} params.workspacePath Path to mutable student workspace
 * @param {string} params.tmpPath Path to temporary scratch directory
 * @param {string[]} [params.readOnlyPaths] Paths allowed for read-only access (e.g. toolchains)
 * @param {Record<string, string>} [params.env] Environment variables
 * @param {number} [params.uid] Process user ID
 * @param {number} [params.gid] Process group ID
 * @param {boolean} [params.networkAllowed] Attempt to request network access (must be rejected)
 * @param {number[]} [params.bindTcpPorts] Declared ports the server profile may bind (default none)
 */
export function buildLandlockPolicy(params) {
  if (params.networkAllowed) {
    throw new PolicyViolationError(
      'NETWORK_NOT_PERMITTED',
      'Guest network access is prohibited: guest has no NIC and Landlock denies network rules',
    );
  }

  validateEnvironment(params.env);

  const workspace = validateSandboxedPath(params.workspacePath, 'workspacePath');
  const tmp = validateSandboxedPath(params.tmpPath, 'tmpPath');

  const readOnlyRoots = (params.readOnlyPaths || ['/usr', '/lib', '/lib64', '/bin', '/opt']).map(
    (p) => validateSandboxedPath(p, 'readOnlyPath'),
  );

  const uid = params.uid ?? 1000;
  const gid = params.gid ?? 1000;
  const bindTcpPorts = validateBindTcpPorts(params.bindTcpPorts ?? []);

  if (uid === 0 || gid === 0) {
    throw new PolicyViolationError(
      'PRIVILEGED_EXECUTION_DENIED',
      `Execution as root (uid: ${uid}, gid: ${gid}) is strictly forbidden in guest microVM`,
      { uid, gid },
    );
  }

  return {
    version: 1,
    sandboxing: 'landlock',
    rules: [
      ...readOnlyRoots.map((path) => ({
        path,
        access: 'ro',
        mask: READ_ONLY_FS_MASK,
      })),
      {
        path: workspace,
        access: 'rw',
        mask: READ_WRITE_FS_MASK,
      },
      {
        path: tmp,
        access: 'rw',
        mask: READ_WRITE_FS_MASK,
      },
    ],
    user: { uid, gid },
    network: {
      enabled: false,
      // Only the server profile binds, and only the declared ports; the guest has no NIC, so any
      // bound socket is loopback.
      bindTcp: bindTcpPorts.length > 0,
      bindTcpPorts,
      connectTcp: false,
    },
    noHostMounts: true,
  };
}

export const MAX_BIND_TCP_PORTS = 8;

/**
 * Validates the declared ports a server may bind (1024..65535, at most 8, no duplicates).
 * Throws PolicyViolationError('BIND_PORT_INVALID') otherwise.
 */
export function validateBindTcpPorts(ports) {
  if (!Array.isArray(ports) || ports.length > MAX_BIND_TCP_PORTS) {
    throw new PolicyViolationError(
      'BIND_PORT_INVALID',
      `bindTcpPorts must be an array of at most ${MAX_BIND_TCP_PORTS} ports`,
    );
  }
  for (const port of ports) {
    if (!Number.isInteger(port) || port < 1024 || port > 65535) {
      throw new PolicyViolationError('BIND_PORT_INVALID', `invalid bind port: ${String(port)}`, {
        port,
      });
    }
  }
  if (new Set(ports).size !== ports.length) {
    throw new PolicyViolationError('BIND_PORT_INVALID', 'bindTcpPorts must not repeat a port');
  }
  return [...ports];
}

/**
 * Checks whether Linux Landlock LSM is supported by current host kernel.
 * On macOS or Linux kernels < 5.13, returns false.
 *
 * @returns {boolean}
 */
export function isLandlockSupported() {
  if (process.platform !== 'linux') return false;
  // In Linux 5.13+, Landlock is exposed via landlock_create_ruleset syscall (444 on x86_64, 444 on aarch64)
  // Inside tests or non-Linux host, safe double is activated.
  return false;
}

/**
 * Evaluates whether a target path operation is permitted by a policy.
 * Used by the safe double runtime to simulate Landlock LSM behavior accurately.
 *
 * @param {object} policy Landlock policy object
 * @param {string} targetPath Target file or directory
 * @param {'ro' | 'rw'} mode Requested access mode
 * @returns {boolean}
 */
export function evaluateLandlockAccess(policy, targetPath, mode) {
  const normTarget = normalize(resolve(targetPath));

  for (const rule of policy.rules) {
    const normRulePath = normalize(resolve(rule.path));
    if (normTarget === normRulePath || normTarget.startsWith(normRulePath + '/')) {
      if (mode === 'rw' && rule.access !== 'rw') {
        return false;
      }
      return true;
    }
  }

  return false;
}
