import { parsePinnedImage, verifyFileDigest, verifyContentDigest } from './digest-verifier.mjs';
import { validateResourceLimits, computeCgroupsV2Config } from './cgroups-limiter.mjs';
import { buildLandlockPolicy } from './landlock-policy.mjs';
import { createRuntimeAdapter, probeHostCapabilities } from './runtime-adapter.mjs';

/**
 * Top-level Unprivileged OCI Stack Image Runner for guest microVM.
 *
 * Implements:
 * - RUN-016: Digest-pinned image execution & tamper rejection
 * - AGENTS.md: Guest has no NIC; no host mounts
 * - Security sandboxing: cgroups v2 resource limits, Landlock filesystem policy, unprivileged user
 * - Safe double fallback for unsupported host environments (macOS/Darwin)
 */

export class OciRunnerError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   * @param {object} [details]
   */
  constructor(code, message, details = {}) {
    super(message);
    this.name = 'OciRunnerError';
    this.code = code;
    this.details = details;
  }
}

/**
 * Declares host verification capabilities.
 * If running on non-Linux hosts (e.g. macOS), explicitly declares unavailable host verification.
 */
export function getHostVerificationDeclaration() {
  const caps = probeHostCapabilities();
  return {
    hostPlatform: caps.platform,
    isNativeSupported: caps.isLinux && caps.hasCrun,
    unavailableHostVerification: caps.unavailableFeatures,
    doublesActive: !caps.isLinux || !caps.hasCrun,
    summary: caps.isLinux
      ? caps.hasCrun
        ? 'Native Linux OCI runtime available'
        : 'Linux host missing crun binary: safe double active'
      : `Host (${caps.platform}) lacks Linux container kernel features; safe doubles activated for cgroups v2, Landlock LSM, and crun`,
  };
}

/**
 * Runs a command inside an unprivileged OCI stack image container/double.
 *
 * @param {object} params
 * @param {string} params.image Pinned image string: <repo>@sha256:<64 hex>
 * @param {string} [params.expectedDigest] Expected digest (if verified separately from image string)
 * @param {string[]} params.command Command array to execute
 * @param {string} params.workspacePath Path to attempt workspace (guest-local)
 * @param {string} [params.rootfsPath] Path to extracted image rootfs or layer bundle
 * @param {Buffer | string} [params.layerContent] Layer content to verify before run
 * @param {string} [params.layerFile] Layer file to verify before run
 * @param {string} [params.workdir] Working directory (default '/workspace')
 * @param {{ cpus: number, memoryMb: number, pids: number, timeoutSec?: number }} params.limits
 * @param {Record<string, string>} [params.env] Environment variables (no secrets)
 * @param {boolean} [params.allowNetwork] Must be false or undefined (guest has no NIC)
 * @param {number} [params.uid] Non-zero UID (default 1000)
 * @param {number} [params.gid] Non-zero GID (default 1000)
 * @param {(chunk: { stream: 'stdout' | 'stderr', data: string }) => void} [params.onOutput]
 * @param {AbortSignal} [params.signal]
 * @param {boolean} [params.forceDouble] Force safe double mode even on Linux
 */
export async function runStackImage(params) {
  // 1. Digest Enforcement (RUN-016)
  const parsedImage = parsePinnedImage(params.image);
  const targetDigest = params.expectedDigest || parsedImage.digest;

  if (params.expectedDigest && params.expectedDigest !== parsedImage.digest) {
    throw new OciRunnerError(
      'DIGEST_CONFLICT',
      `Image digest "${parsedImage.digest}" does not match specified expected digest "${params.expectedDigest}"`,
    );
  }

  // Verify layer content if provided
  if (params.layerContent !== undefined) {
    verifyContentDigest(params.layerContent, targetDigest);
  }

  // Verify layer file if provided
  if (params.layerFile) {
    await verifyFileDigest(params.layerFile, targetDigest);
  }

  // 2. Resource Limits Validation
  validateResourceLimits(params.limits);
  const cgroupsConfig = computeCgroupsV2Config(params.limits);

  // 3. Landlock and Sandbox Policy Enforcement
  const tmpPath = params.tmpPath || '/tmp';
  const landlockPolicy = buildLandlockPolicy({
    workspacePath: params.workspacePath,
    tmpPath,
    readOnlyPaths: params.rootfsPath ? [params.rootfsPath, '/usr', '/lib', '/bin'] : undefined,
    env: params.env,
    uid: params.uid ?? 1000,
    gid: params.gid ?? 1000,
    networkAllowed: params.allowNetwork,
  });

  // 4. Runtime Adapter Selection & Execution
  const adapter = createRuntimeAdapter({ forceDouble: params.forceDouble });

  const runSpec = {
    command: params.command,
    workdir: params.workdir || '/workspace',
    workspacePath: params.workspacePath,
    rootfsPath: params.rootfsPath || params.workspacePath,
    bundleDir: params.bundleDir,
    env: params.env || {},
    limits: params.limits,
    cgroupsConfig,
    landlockPolicy,
    user: landlockPolicy.user,
  };

  const outcome = await adapter.execute(runSpec, params.onOutput, { signal: params.signal });

  return {
    ...outcome,
    imageDigest: parsedImage.digest,
    imageRepository: parsedImage.repository,
  };
}
