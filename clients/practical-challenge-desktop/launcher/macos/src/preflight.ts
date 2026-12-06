import os from 'node:os';
import { execFile, execFileSync } from 'node:child_process';
import { promisify } from 'node:util';
import type {
  MacosPreflightReport,
  MacosVmHardwareRequirements,
  SystemInspector,
} from './types.js';

const execFileAsync = promisify(execFile);

export const DEFAULT_MACOS_REQUIREMENTS: MacosVmHardwareRequirements = {
  minMemoryBytes: 4 * 1024 * 1024 * 1024, // 4 GiB
  minFreeMemoryBytes: 1.5 * 1024 * 1024 * 1024, // 1.5 GiB
  minDarwinMajorVersion: 22, // macOS 13+ Ventura
  minCpuCores: 2,
};

/**
 * Shown when the Intel build runs on an Apple chip. It names the virtual machine engine ("motor") so
 * the requirement checks report it under that check, and it tells the student the one way out.
 */
export const WRONG_BUILD_MESSAGE =
  'Se abrió la versión de la app para Mac con procesador Intel, y tu Mac tiene chip Apple: el motor de ' +
  'máquina virtual no puede arrancar así. Cerrá la app y volvé a instalarla con el comando de ' +
  '«Mac con chip Apple» de la página del desafío.';

export class MacosPreflightError extends Error {
  public readonly report: MacosPreflightReport;

  constructor(message: string, report: MacosPreflightReport) {
    super(message);
    this.name = 'MacosPreflightError';
    this.report = report;
  }
}

/**
 * Memory macOS can hand to a new process: free plus inactive, speculative and purgeable pages.
 * `os.freemem()` reports only the free pages, which on a busy Mac is a few hundred MiB.
 */
export function availableMemoryFromVmStat(text: string): number | undefined {
  const pageSize = /page size of (\d+) bytes/.exec(text)?.[1];
  if (pageSize === undefined) return undefined;
  const pages = (label: string): number =>
    Number(new RegExp(`^Pages ${label}:\\s+(\\d+)\\.`, 'm').exec(text)?.[1] ?? 0);
  return (
    (pages('free') + pages('inactive') + pages('speculative') + pages('purgeable')) *
    Number(pageSize)
  );
}

export class DefaultSystemInspector implements SystemInspector {
  platform(): string {
    return os.platform();
  }

  arch(): string {
    return os.arch();
  }

  release(): string {
    return os.release();
  }

  totalmem(): number {
    return os.totalmem();
  }

  freemem(): number {
    if (os.platform() !== 'darwin') return os.freemem();
    try {
      return (
        availableMemoryFromVmStat(execFileSync('vm_stat', { encoding: 'utf8' })) ?? os.freemem()
      );
    } catch {
      return os.freemem();
    }
  }

  cpus(): number {
    return os.cpus().length;
  }

  async checkHvSupport(): Promise<boolean> {
    try {
      const { stdout } = await execFileAsync('sysctl', ['-n', 'kern.hv_support']);
      return stdout.trim() === '1';
    } catch {
      return false;
    }
  }

  async runsTranslated(): Promise<boolean> {
    if (os.platform() !== 'darwin') return false;
    try {
      // 1 under Rosetta, 0 natively; the key does not exist on an Intel Mac.
      const { stdout } = await execFileAsync('sysctl', ['-n', 'sysctl.proc_translated']);
      return stdout.trim() === '1';
    } catch {
      return false;
    }
  }
}

export function parseDarwinMajorVersion(release: string): number {
  const match = /^(\d+)/.exec(release);
  const major = match?.[1];
  return major !== undefined ? parseInt(major, 10) : 0;
}

export async function runMacosPreflight(
  inspector: SystemInspector = new DefaultSystemInspector(),
  requirements: MacosVmHardwareRequirements = DEFAULT_MACOS_REQUIREMENTS,
): Promise<MacosPreflightReport> {
  const errors: string[] = [];

  const platform = inspector.platform();
  if (platform !== 'darwin') {
    errors.push(`Invalid platform: expected "darwin", received "${platform}".`);
  }

  const arch = inspector.arch();
  if (arch !== 'arm64' && arch !== 'x64') {
    errors.push(`Unsupported architecture: expected "arm64" or "x64", received "${arch}".`);
  }

  // macOS chooses which installed copy opens the app's link, so the Intel build can end up running on
  // an Apple chip. Its virtual machine would fail much later with a generic error: stop here instead.
  if ((await inspector.runsTranslated?.().catch(() => false)) === true) {
    errors.push(WRONG_BUILD_MESSAGE);
  }

  const osRelease = inspector.release();
  const darwinMajor = parseDarwinMajorVersion(osRelease);
  if (darwinMajor < requirements.minDarwinMajorVersion) {
    errors.push(
      `Unsupported macOS version: Darwin major version is ${darwinMajor} (requires >= ${requirements.minDarwinMajorVersion}, macOS 13 Ventura or newer).`,
    );
  }

  let hvSupported = false;
  try {
    hvSupported = await inspector.checkHvSupport();
    if (!hvSupported) {
      errors.push(
        'Apple virtualization (Hypervisor.framework / Virtualization.framework) is not supported or disabled (kern.hv_support != 1).',
      );
    }
  } catch (err) {
    errors.push(
      `Failed to verify hardware virtualization support: ${err instanceof Error ? err.message : String(err)}`,
    );
  }

  const totalMemoryBytes = inspector.totalmem();
  if (totalMemoryBytes < requirements.minMemoryBytes) {
    const totalGB = (totalMemoryBytes / (1024 * 1024 * 1024)).toFixed(2);
    const reqGB = (requirements.minMemoryBytes / (1024 * 1024 * 1024)).toFixed(2);
    errors.push(
      `Insufficient total memory: system has ${totalGB} GiB, requires at least ${reqGB} GiB.`,
    );
  }

  const freeMemoryBytes = inspector.freemem();
  if (freeMemoryBytes < requirements.minFreeMemoryBytes) {
    const freeMB = (freeMemoryBytes / (1024 * 1024)).toFixed(0);
    const reqMB = (requirements.minFreeMemoryBytes / (1024 * 1024)).toFixed(0);
    errors.push(
      `Insufficient available memory: only ${freeMB} MiB available, requires at least ${reqMB} MiB free.`,
    );
  }

  const cpuCores = inspector.cpus();
  if (cpuCores < requirements.minCpuCores) {
    errors.push(
      `Insufficient CPU cores: system has ${cpuCores} cores, requires at least ${requirements.minCpuCores}.`,
    );
  }

  const ok = errors.length === 0;

  return {
    ok,
    platform,
    arch,
    osRelease,
    darwinMajorVersion: darwinMajor,
    hvSupported,
    totalMemoryBytes,
    freeMemoryBytes,
    cpuCores,
    errors,
  };
}

export function assertPreflightOk(report: MacosPreflightReport): void {
  if (!report.ok) {
    throw new MacosPreflightError(
      `macOS MicroVM preflight check failed:\n- ${report.errors.join('\n- ')}`,
      report,
    );
  }
}
