import type {
  BackendConnectivityPort,
  RequirementsReport,
  RequirementCheck,
  HostSystemPort,
} from '@tpi/core';
import { runMacosPreflight } from '../../../../launcher/macos/src/preflight';

const GIB = 1024 ** 3;
// The guest image is ~0.5 GB and a challenge workspace a few hundred MB: 3 GB leaves room for the
// extracted image, the workspace disk and the clone. This is the microVM runtime, not Docker.
const MIN_FREE_DISK = 3 * GIB;

type VmPreflight = {
  readonly ok: boolean;
  readonly errors: readonly string[];
  readonly totalMemoryBytes?: number;
  readonly freeMemoryBytes?: number;
};

const failed = (
  id: RequirementCheck['id'],
  remediation: string,
  detail?: string,
): RequirementCheck => ({
  id,
  status: 'fail',
  remediation,
  ...(detail === undefined ? {} : { detail }),
});

const passed = (id: RequirementCheck['id'], detail?: string): RequirementCheck => ({
  id,
  status: 'pass',
  ...(detail === undefined ? {} : { detail }),
});

/**
 * Runs the host preflight for the build's VM launcher. It intentionally has no container-engine
 * dependency: the VM build must reach pairing even when Docker is absent.
 */
async function launcherPreflight(): Promise<VmPreflight> {
  if (process.platform !== 'darwin') {
    throw new Error(`VM runtime is supported only on macOS; received ${process.platform}.`);
  }
  return runMacosPreflight();
}

const ACCELERATOR_ERROR = /virtualiz|hypervisor|kvm|whpx|hv_support|apparmor/i;
const ENGINE_ERROR = /runner|motor|executable|binary|accelerator/i;

function preflightCheck(report: VmPreflight, id: 'vm-accelerator' | 'vm-engine'): RequirementCheck {
  // An error that names neither check (for example the non-macOS refusal) counts against both: a
  // check must never read as passed when the preflight did not clear it.
  const unclassified = (error: string): boolean =>
    !ACCELERATOR_ERROR.test(error) && !ENGINE_ERROR.test(error);
  if (id === 'vm-accelerator') {
    const acceleratorErrors = report.errors.filter(
      (error) => ACCELERATOR_ERROR.test(error) || unclassified(error),
    );
    return acceleratorErrors.length === 0
      ? passed(id, 'Virtualización de hardware disponible')
      : failed(
          id,
          `La virtualización no está disponible. ${acceleratorErrors.join(' ')}`,
          acceleratorErrors.join(' '),
        );
  }
  const engineErrors = report.errors.filter(
    (error) => ENGINE_ERROR.test(error) || unclassified(error),
  );
  return engineErrors.length === 0
    ? passed(id, 'Motor de máquina virtual listo')
    : failed(
        id,
        `El motor de máquina virtual no está listo. ${engineErrors.join(' ')}`,
        engineErrors.join(' '),
      );
}

export async function runVmRequirementChecks(
  host: HostSystemPort,
  connectivity: BackendConnectivityPort,
): Promise<RequirementsReport> {
  const [preflight, ramBytes, freeDiskBytes, backend] = await Promise.all([
    launcherPreflight().catch((error: unknown): VmPreflight => ({
      ok: false,
      errors: [error instanceof Error ? error.message : String(error)],
    })),
    host.totalRamBytes().catch(() => undefined),
    host.freeDiskBytes().catch(() => undefined),
    connectivity
      .check()
      .catch(() => ({ reachable: false, detail: 'No se pudo comprobar la conexión.' })),
  ]);

  const checks: RequirementCheck[] = [
    preflightCheck(preflight, 'vm-accelerator'),
    preflightCheck(preflight, 'vm-engine'),
    ramBytes === undefined
      ? failed('ram', 'No pudimos leer la memoria RAM. Reiniciá la app y probá de nuevo.')
      : ramBytes >= 4 * GIB
        ? passed('ram', `${(ramBytes / GIB).toFixed(1)} GB`)
        : failed(
            'ram',
            `Hay poca memoria RAM para iniciar la máquina virtual. Se necesitan al menos 4 GB.`,
            `${(ramBytes / GIB).toFixed(1)} GB`,
          ),
    freeDiskBytes === undefined
      ? failed('disk', 'No pudimos leer el espacio libre. Reiniciá la app y probá de nuevo.')
      : freeDiskBytes >= MIN_FREE_DISK
        ? passed('disk', `${(freeDiskBytes / GIB).toFixed(1)} GB libres`)
        : failed(
            'disk',
            'Hay poco espacio libre para la máquina virtual. Se necesitan al menos 3 GB.',
            `${(freeDiskBytes / GIB).toFixed(1)} GB libres`,
          ),
    backend.reachable
      ? passed('connectivity')
      : failed(
          'connectivity',
          'No hay conexión con la plataforma. Revisá tu conexión y probá de nuevo.',
          backend.detail,
        ),
  ];

  return {
    checks,
    passed: checks.every((check) => check.status === 'pass'),
    system: {
      os: host.os(),
      runtime: 'vm',
      ...(ramBytes === undefined ? {} : { totalRamBytes: ramBytes }),
      ...(freeDiskBytes === undefined ? {} : { freeDiskBytes }),
    },
  };
}
