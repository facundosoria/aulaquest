import { SESSION_LABEL_KEY, classifyEngine, describeEngineForLog, type HostOs } from '@tpi/core';
import { fingerprint } from '../diagnostics';
import { createDockerProbe } from './docker-probe';
import { decodeOutput, summarize, type CommandRunner } from './exec';

const TIMEOUT_MS = 8000;

/** The endpoint of a local engine usually contains the user's name: show `~` instead. */
const homeToTilde = (endpoint: string): string =>
  endpoint.replace(/(?:[A-Za-z]:)?[\\/](?:Users|home)[\\/][^\\/]+/i, '~');

const WORKSPACE_PREFIX = 'tpi-ws-';
const BACKING_SUFFIX = /(\.data|-data)$/;

/**
 * A workspace volume is named after the attempt key (`tpi-ws-<key>` and its backing volume), and the key
 * must not leave the computer: show a fingerprint, the same for both volumes of the pair.
 */
export function maskWorkspaceVolume(name: string): string {
  if (!name.startsWith(WORKSPACE_PREFIX)) return name;
  const rest = name.slice(WORKSPACE_PREFIX.length);
  const suffix = BACKING_SUFFIX.exec(rest)?.[0] ?? '';
  const key = suffix === '' ? rest : rest.slice(0, -suffix.length);
  return `tpi-ws#${fingerprint(key)}${suffix}`;
}

/**
 * Read-only facts about the container engine for the diagnostics bundle (DSK-025): versions, the
 * context, the engine's OS type, memory, CPUs and storage driver, whether each platform image is
 * present, and the names and states of the resources this app labelled. Argument vectors only, fixed
 * `--format` templates (no `docker info` dump: it lists the host name and registry credentials stores),
 * and nothing that changes state.
 */
export async function collectEngineDiagnostics(options: {
  readonly run: CommandRunner;
  /** `repository@sha256:digest` of the platform images in the lock. */
  readonly imageRefs: readonly string[];
  /** When given, the engine flavour and tier are classified and listed (DSK-028). */
  readonly hostOs?: HostOs;
}): Promise<readonly string[]> {
  const { run } = options;
  const docker = async (args: readonly string[]) => {
    const result = await run('docker', args, { timeoutMs: TIMEOUT_MS });
    return {
      result,
      ok: result.exitCode === 0 && result.failure === undefined,
      text: summarize(decodeOutput(result.stdout), 400),
      raw: decodeOutput(result.stdout)
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter((line) => line !== ''),
    };
  };

  const version = await docker([
    'version',
    '--format',
    'client={{.Client.Version}} server={{.Server.Version}} api={{.Server.APIVersion}}',
  ]);
  if (version.result.failure === 'not-found') return ['docker: not found on PATH'];
  const lines = [
    version.ok
      ? `docker version: ${version.text}`
      : `docker version: unavailable (exit ${String(version.result.exitCode)})`,
  ];
  if (!version.ok) return lines;

  const context = await docker(['context', 'show']);
  if (context.ok) lines.push(`docker context: ${context.text}`);

  const info = await docker([
    'info',
    '--format',
    'OSType={{.OSType}} MemTotal={{.MemTotal}} NCPU={{.NCPU}} Driver={{.Driver}} OperatingSystem={{.OperatingSystem}}',
  ]);
  if (info.ok) lines.push(`engine: ${info.text}`);

  if (options.hostOs !== undefined) {
    const facts = await createDockerProbe({ platform: process.platform, run })
      .info?.()
      .catch(() => undefined);
    if (facts !== undefined) {
      const engine = classifyEngine(facts, options.hostOs);
      lines.push(
        `engine flavour: ${describeEngineForLog(engine)}, tier ${String(engine.tier)}`,
        `engine classification reason: ${engine.reason}`,
        `engine endpoint: ${homeToTilde(facts.endpoint)}`,
        `engine rootless: ${facts.rootless ? 'yes' : 'no'}`,
      );
    }
  }

  for (const ref of options.imageRefs) {
    const image = await docker(['image', 'inspect', '--format', '{{.Id}}', ref]);
    lines.push(`image ${ref}: ${image.ok ? 'present' : 'missing'}`);
  }

  const label = `label=${SESSION_LABEL_KEY}`;
  const containers = await docker([
    'ps',
    '-a',
    '--filter',
    label,
    '--format',
    '{{.Names}} {{.Image}} {{.Status}}',
  ]);
  if (containers.ok) {
    lines.push(
      containers.raw.length === 0
        ? 'containers: none'
        : `containers:\n${containers.raw.map((line) => `  ${line}`).join('\n')}`,
    );
  }
  for (const [kind, args] of [
    ['network', ['network', 'ls', '--filter', label, '--format', '{{.Name}}']],
    ['volume', ['volume', 'ls', '--filter', label, '--format', '{{.Name}}']],
  ] as const) {
    const listed = await docker(args);
    if (listed.ok)
      for (const name of listed.raw) lines.push(`${kind}: ${maskWorkspaceVolume(name)}`);
  }
  return lines;
}
