/**
 * Container engine compatibility (DSK-028). Pure logic: `EngineInfo` is gathered by the Docker
 * adapter, classified here and turned into requirement checks with student-facing remediation.
 *
 * Support tiers (user decision, see the installer plan):
 * - Tier 1: Docker Desktop, Docker Engine on Linux. Supported.
 * - Tier 2: Rancher Desktop in dockerd mode, Colima, Docker Engine inside WSL2. Tolerated, best
 *   effort, always labelled as such.
 * - Tier 3: everything else (Podman, rootless Docker, remote engines, unknown). Refused.
 *
 * The heuristics below read the Docker context name, its endpoint and the `OperatingSystem`, `Name`
 * and kernel fields of `docker info`. They were verified against Docker Desktop on Windows only
 * (the machine the app is developed on); the other flavours use values documented by each
 * project and are UNVERIFIED until a teammate runs the release checklist on that engine.
 *
 * ADVISORY ONLY (review F10): every field above is SELF-REPORTED by the daemon the local `docker` CLI
 * reaches, and a student controls both. The tier exists to give an honest message on an engine we
 * never tested; it is not attestation of what runs the work and must never gate anything the server
 * decides. `DOCKER_HOST` wins over the context, as it does for every CLI call, so the classification
 * follows the engine the app really talks to.
 */

import type { HostOs } from './ports/host-system';
import {
  GIB,
  DEFAULT_THRESHOLDS,
  type RequirementCheck,
  type RequirementThresholds,
} from './requirements';
import { m } from './messages/index';

export type EngineFlavour =
  | 'docker-desktop'
  | 'docker-engine'
  | 'rancher-desktop'
  | 'colima'
  | 'wsl2-engine'
  | 'podman'
  | 'remote'
  | 'unknown';

/** 1 supported, 2 tolerated (best effort), 3 refused. */
export type EngineTier = 1 | 2 | 3;

/** Facts about the engine the resolved `docker` CLI talks to. */
export interface EngineInfo {
  /** `docker info` OSType: `linux` or `windows` (Windows containers mode). */
  readonly osType: string;
  /** `docker info` MemTotal: the memory the engine VM or host exposes, in bytes. */
  readonly memTotalBytes: number;
  readonly ncpu: number;
  readonly serverVersion: string;
  /** `docker info` OperatingSystem, for example `Docker Desktop` or `Ubuntu 22.04.5 LTS`. */
  readonly operatingSystem: string;
  /** `docker info` Name (the engine host name; kept only to classify and for diagnostics). */
  readonly name: string;
  readonly kernelVersion: string;
  /** `docker info` SecurityOptions contains `name=rootless`. */
  readonly rootless: boolean;
  /** Active docker context name (`docker context show`). */
  readonly contextName: string;
  /** Endpoint of that context (`unix:///var/run/docker.sock`, `npipe:////./pipe/...`). */
  readonly endpoint: string;
  /** `docker version` Server.Platform.Name (`Docker Desktop 4.92.0 (240144)`), empty if absent. */
  readonly platformName: string;
  /** `docker version` Server.Components names (`Engine`, `containerd`, `Podman Engine`...). */
  readonly components: readonly string[];
}

export interface EngineClassification {
  readonly flavour: EngineFlavour;
  readonly tier: EngineTier;
  /** Human label, for example `Docker Desktop` or `Colima`. */
  readonly label: string;
  /** Why the classifier decided so (diagnostics, never shown as the student's remediation). */
  readonly reason: string;
}

/**
 * `MemTotal` is smaller than the memory given to a VM (the kernel keeps part of it). Measured on Docker
 * Desktop (WSL 2): 8 GiB configured -> 8 133 396 kB (0.970); 16 GiB -> 16 732 622 848 B (0.974); a
 * linear fit gives about 0.963 at 5 GiB. The floor (2 GiB) and the recommendation (4 GiB) applied to
 * `MemTotal` are the configured sizes times this margin. UNVERIFIED at 2 and 4 GiB until it is
 * measured on a real PC.
 */
export const ENGINE_MEMORY_REPORTING_MARGIN = 0.93;

/**
 * Kernel release of the WSL 2 VM (`/proc/sys/kernel/osrelease` of the app container, `docker info`
 * KernelVersion of the engine). Both classifiers read it through here so they always agree.
 * `microsoft-standard` covers the early WSL 2 kernels (`4.19.128-microsoft-standard`), which predate
 * the `WSL2` suffix; the WSL 1 kernel (`4.4.0-19041-Microsoft`) never matches, and Docker cannot run
 * there anyway.
 */
export const WSL_KERNEL = /microsoft.*wsl2|wsl2|microsoft-standard/i;

const LABELS: Readonly<Record<EngineFlavour, string>> = {
  'docker-desktop': 'Docker Desktop',
  'docker-engine': 'Docker Engine',
  'rancher-desktop': 'Rancher Desktop',
  colima: 'Colima',
  get 'wsl2-engine'() {
    return m('engineCompat.docker-engine-dentro-de-wsl-2');
  },
  podman: 'Podman',
  get remote() {
    return m('engineCompat.un-motor-de-docker-remoto');
  },
  get unknown() {
    return m('engineCompat.un-motor-de-contenedores-no');
  },
};

export const SUPPORTED_ENGINES_TEXT = (): string =>
  m('engineCompat.compatibles-docker-desktop-y-docker') +
  m('engineCompat.rancher-desktop-modo-dockerd-colima');

function isRemoteEndpoint(endpoint: string): boolean {
  const match = /^(ssh|tcp|https?):\/\/(?:[^@/]*@)?(\[[^\]]*\]|[^:/]*)/i.exec(endpoint);
  if (match === null) return false;
  if (match[1]?.toLowerCase() === 'ssh') return true;
  const host = (match[2] ?? '').toLowerCase();
  return !['localhost', '127.0.0.1', '[::1]', ''].includes(host);
}

function classification(flavour: EngineFlavour, tier: EngineTier, reason: string) {
  return { flavour, tier, label: LABELS[flavour], reason } satisfies EngineClassification;
}

/** Classifies the engine by context name, endpoint and the identification fields of `docker info`. */
export function classifyEngine(info: EngineInfo, hostOs: HostOs): EngineClassification {
  const context = info.contextName.toLowerCase();
  const endpoint = info.endpoint.toLowerCase();
  const system = info.operatingSystem.toLowerCase();
  const name = info.name.toLowerCase();

  if (
    info.components.some((c) => /podman/i.test(c)) ||
    /podman/i.test(info.platformName) ||
    /podman/.test(system)
  ) {
    return classification('podman', 3, 'server components or platform name mention Podman');
  }
  if (isRemoteEndpoint(info.endpoint)) {
    return classification('remote', 3, `endpoint ${info.endpoint} is not local`);
  }
  if (context.startsWith('colima') || endpoint.includes('/.colima/') || name === 'colima') {
    return classification('colima', 2, 'context, endpoint or name says colima');
  }
  if (
    context === 'rancher-desktop' ||
    endpoint.includes('/.rd/') ||
    system.includes('rancher desktop') ||
    name.includes('rancher-desktop')
  ) {
    return classification(
      'rancher-desktop',
      2,
      'context, endpoint or OperatingSystem says Rancher',
    );
  }
  if (
    system.startsWith('docker desktop') ||
    name === 'docker-desktop' ||
    /docker desktop/i.test(info.platformName)
  ) {
    return classification(
      'docker-desktop',
      1,
      'OperatingSystem, Name or platform says Docker Desktop',
    );
  }
  if (hostOs === 'windows' && WSL_KERNEL.test(info.kernelVersion)) {
    return classification(
      'wsl2-engine',
      2,
      'a WSL2 kernel behind a Windows host without Docker Desktop',
    );
  }
  if (hostOs === 'linux') {
    return info.rootless
      ? classification('docker-engine', 3, 'rootless Docker Engine')
      : classification('docker-engine', 1, 'a local Docker Engine on a Linux host');
  }
  return classification('unknown', 3, 'no known engine matched');
}

/** One line for the checks and diagnostics: `Colima (tolerated, best effort)`. */
export function describeEngine(engine: EngineClassification): string {
  switch (engine.tier) {
    case 1:
      return m('engineCompat.label-compatible', { label: engine.label });
    case 2:
      return m('engineCompat.label-tolerado-sin-garantia-no', { label: engine.label });
    case 3:
      return m('engineCompat.label-no-compatible', { label: engine.label });
  }
}

/** English flavour names for the diagnostics file and the logs, which support reads. */
const LOG_LABELS: Readonly<Record<EngineFlavour, string>> = {
  'docker-desktop': 'Docker Desktop',
  'docker-engine': 'Docker Engine',
  'rancher-desktop': 'Rancher Desktop',
  colima: 'Colima',
  'wsl2-engine': 'Docker Engine inside WSL2',
  podman: 'Podman',
  remote: 'a remote Docker engine',
  unknown: 'an unrecognised container engine',
};

/** The same line as `describeEngine`, in English, for the diagnostics zip and the logs. */
export function describeEngineForLog(engine: EngineClassification): string {
  const label = LOG_LABELS[engine.flavour];
  switch (engine.tier) {
    case 1:
      return `${label} (supported)`;
    case 2:
      return `${label} (tolerated, best effort: not part of the validated set)`;
    case 3:
      return `${label} (not supported)`;
  }
}

const gib = (bytes: number): string => (bytes / GIB).toFixed(1);

function lowMemoryRemediation(
  engine: EngineClassification,
  hostOs: HostOs,
  minBytes: number,
  recommendedBytes: number,
  info: EngineInfo,
): string {
  const need = m('engineCompat.el-motor-de-contenedores-tiene', {
    memTotalBytes: gib(info.memTotalBytes),
    minBytes: gib(minBytes),
  });
  const recommendedGb = String(Math.round(recommendedBytes / GIB));
  const wsl = m('engineCompat.crea-o-edita-userprofile-wslconfig', { recommendedGb });
  switch (engine.flavour) {
    case 'docker-desktop':
      return hostOs === 'windows'
        ? m('engineCompat.need-con-el-backend-wsl', { need: need, wsl: wsl })
        : m('engineCompat.need-abri-docker-desktop-settings', { need: need });
    case 'rancher-desktop':
      return hostOs === 'windows'
        ? `${need}${wsl}`
        : m('engineCompat.need-abri-rancher-desktop-preferences', { need: need });
    case 'colima':
      return m('engineCompat.need-ejecuta-colima-stop-y', { need: need, recommendedGb });
    case 'wsl2-engine':
      return `${need}${wsl}`;
    default:
      return m('engineCompat.need-este-motor-usa-la', { need: need });
  }
}

function windowsModeRemediation(engine: EngineClassification, info: EngineInfo): string {
  if (engine.flavour === 'docker-desktop') {
    return m('engineCompat.docker-desktop-esta-usando-contenedores');
  }
  return m('engineCompat.el-motor-de-contenedores-informa', { osType: info.osType });
}

function refusal(engine: EngineClassification, info: EngineInfo): string {
  if (engine.flavour === 'docker-engine' && info.rootless) {
    return m('engineCompat.docker-rootless-no-es-compatible', {
      supported: SUPPORTED_ENGINES_TEXT(),
    });
  }
  const detected =
    engine.flavour === 'unknown'
      ? m('engineCompat.el-contexto-contextname', { contextName: info.contextName })
      : engine.label;
  return m('engineCompat.este-motor-de-contenedores-no', {
    detected: detected,
    supported: SUPPORTED_ENGINES_TEXT(),
  });
}

/**
 * Evaluates the engine facts (DSK-028): Linux containers, engine memory, supported flavour. Every
 * check carries the detected engine in `detail` so the student sees what the app is talking to.
 */
export function evaluateEngineCompat(
  info: EngineInfo,
  hostOs: HostOs,
  overrides: Partial<
    Pick<RequirementThresholds, 'minEngineMemoryBytes' | 'recommendedEngineMemoryBytes'>
  > = {},
): RequirementCheck[] {
  const minBytes = overrides.minEngineMemoryBytes ?? DEFAULT_THRESHOLDS.minEngineMemoryBytes;
  const recommendedBytes = Math.max(
    overrides.recommendedEngineMemoryBytes ?? DEFAULT_THRESHOLDS.recommendedEngineMemoryBytes,
    minBytes,
  );
  const engine = classifyEngine(info, hostOs);
  const checks: RequirementCheck[] = [];

  const linux = info.osType.toLowerCase() === 'linux';
  checks.push(
    linux
      ? { id: 'engine-os-type', status: 'pass', detail: m('engineCompat.contenedores-linux') }
      : {
          id: 'engine-os-type',
          status: 'fail',
          detail: m('engineCompat.tipo-de-sistema', {
            osType: info.osType === '' ? m('engineCompat.desconocido') : info.osType,
          }),
          remediation: windowsModeRemediation(engine, info),
        },
  );

  if (!linux) {
    checks.push({
      id: 'engine-memory',
      status: 'skipped',
      detail: m('engineCompat.no-se-revisa-hasta-que'),
    });
  } else if (info.memTotalBytes >= recommendedBytes * ENGINE_MEMORY_REPORTING_MARGIN) {
    checks.push({ id: 'engine-memory', status: 'pass', detail: `${gib(info.memTotalBytes)} GB` });
  } else if (info.memTotalBytes >= minBytes * ENGINE_MEMORY_REPORTING_MARGIN) {
    // Between the floor and the recommendation (decision D3): it works, maybe slower. Never a block.
    checks.push({
      id: 'engine-memory',
      status: 'warn',
      detail: `${gib(info.memTotalBytes)} GB`,
      remediation: m('engineCompat.el-motor-de-contenedores-tiene-podes-seguir', {
        memTotalBytes: gib(info.memTotalBytes),
        recommendedGb: String(Math.round(recommendedBytes / GIB)),
      }),
    });
  } else {
    checks.push({
      id: 'engine-memory',
      status: 'fail',
      detail: `${gib(info.memTotalBytes)} GB`,
      remediation: lowMemoryRemediation(engine, hostOs, minBytes, recommendedBytes, info),
    });
  }

  checks.push(
    engine.tier === 3
      ? {
          id: 'engine-supported',
          status: 'fail',
          detail: describeEngine(engine),
          remediation: refusal(engine, info),
        }
      : { id: 'engine-supported', status: 'pass', detail: describeEngine(engine) },
  );
  return checks;
}
