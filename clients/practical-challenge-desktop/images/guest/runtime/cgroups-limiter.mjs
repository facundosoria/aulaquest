import { existsSync, writeFileSync, mkdirSync } from 'node:fs';
import { join } from 'node:path';

/**
 * Manages cgroups v2 resource bounds for unprivileged guest toolchain executions.
 * Supports:
 * - cpu.max (quota and period)
 * - memory.max (bytes) and memory.high
 * - pids.max
 *
 * Implements a safe double when cgroups v2 controllers are not available
 * (e.g. running unit tests on non-Linux host or without root cgroup delegation).
 */

export class CgroupsError extends Error {
  /**
   * @param {string} code
   * @param {string} message
   */
  constructor(code, message) {
    super(message);
    this.name = 'CgroupsError';
    this.code = code;
  }
}

/**
 * Validates stack limits.
 *
 * @param {{ cpus?: number, memoryMb?: number, pids?: number, timeoutSec?: number }} limits
 */
export function validateResourceLimits(limits) {
  if (!limits || typeof limits !== 'object') {
    throw new CgroupsError('INVALID_LIMITS', 'Resource limits must be an object');
  }

  if (typeof limits.cpus !== 'number' || limits.cpus <= 0 || !Number.isFinite(limits.cpus)) {
    throw new CgroupsError(
      'INVALID_CPU_LIMIT',
      `CPU limit must be a positive number, got ${limits.cpus}`,
    );
  }

  if (
    typeof limits.memoryMb !== 'number' ||
    limits.memoryMb <= 0 ||
    !Number.isInteger(limits.memoryMb)
  ) {
    throw new CgroupsError(
      'INVALID_MEMORY_LIMIT',
      `Memory limit must be a positive integer in MB, got ${limits.memoryMb}`,
    );
  }

  if (typeof limits.pids !== 'number' || limits.pids <= 0 || !Number.isInteger(limits.pids)) {
    throw new CgroupsError(
      'INVALID_PIDS_LIMIT',
      `PIDs limit must be a positive integer, got ${limits.pids}`,
    );
  }

  if (
    limits.timeoutSec !== undefined &&
    (typeof limits.timeoutSec !== 'number' ||
      limits.timeoutSec <= 0 ||
      !Number.isInteger(limits.timeoutSec))
  ) {
    throw new CgroupsError(
      'INVALID_TIMEOUT_LIMIT',
      `Timeout limit must be a positive integer in seconds, got ${limits.timeoutSec}`,
    );
  }

  return true;
}

/**
 * Computes cgroup v2 parameters from stack limits.
 *
 * @param {{ cpus: number, memoryMb: number, pids: number, timeoutSec?: number }} limits
 */
export function computeCgroupsV2Config(limits) {
  validateResourceLimits(limits);

  const periodUs = 100_000; // 100ms default period
  const quotaUs = Math.round(limits.cpus * periodUs);
  const memoryBytes = limits.memoryMb * 1024 * 1024;
  // memory.high set to 90% of memory.max to throttle before hard OOM kill
  const memoryHighBytes = Math.floor(memoryBytes * 0.9);

  return {
    cpu: {
      max: `${quotaUs} ${periodUs}`,
      quota: quotaUs,
      period: periodUs,
    },
    memory: {
      max: memoryBytes,
      high: memoryHighBytes,
    },
    pids: {
      max: limits.pids,
    },
    timeoutSec: limits.timeoutSec ?? 300,
  };
}

/**
 * Translates cgroup limits to OCI LinuxResources object for config.json.
 *
 * @param {{ cpus: number, memoryMb: number, pids: number }} limits
 * @returns {object} OCI resources object
 */
export function toOciLinuxResources(limits) {
  const cfg = computeCgroupsV2Config(limits);
  return {
    cpu: {
      quota: cfg.cpu.quota,
      period: cfg.cpu.period,
    },
    memory: {
      limit: cfg.memory.max,
    },
    pids: {
      limit: cfg.pids.max,
    },
  };
}

/**
 * Checks if cgroups v2 unified hierarchy is available at path.
 *
 * @param {string} cgroupRoot
 * @returns {boolean}
 */
export function isCgroupV2Available(cgroupRoot = '/sys/fs/cgroup') {
  if (process.platform !== 'linux') return false;
  return existsSync(join(cgroupRoot, 'cgroup.controllers'));
}

/**
 * Writes cgroup v2 control files for a specific slice/cgroup path.
 * Safe double: if cgroups v2 filesystem is not mounted or not Linux,
 * simulates write operations in mock directory or memory.
 *
 * @param {string} cgroupPath Target directory
 * @param {object} config Computed cgroups v2 configuration
 * @param {{ isSafeDouble?: boolean }} [options]
 */
export function applyCgroupsV2Limits(cgroupPath, config, options = {}) {
  const isDouble = options.isSafeDouble ?? !isCgroupV2Available();

  if (isDouble) {
    return {
      applied: true,
      safeDouble: true,
      cgroupPath,
      config,
    };
  }

  try {
    mkdirSync(cgroupPath, { recursive: true });
    writeFileSync(join(cgroupPath, 'cpu.max'), config.cpu.max, 'utf8');
    writeFileSync(join(cgroupPath, 'memory.max'), String(config.memory.max), 'utf8');
    writeFileSync(join(cgroupPath, 'pids.max'), String(config.pids.max), 'utf8');
    return {
      applied: true,
      safeDouble: false,
      cgroupPath,
      config,
    };
  } catch (error) {
    throw new CgroupsError(
      'CGROUP_APPLY_FAILED',
      `Failed to apply cgroups limits at ${cgroupPath}: ${error.message}`,
    );
  }
}
