import { createHash } from 'node:crypto';
import { strToU8, zipSync, type Zippable } from 'fflate';
import {
  SUPERVISED_COMPONENTS,
  redactText,
  sanitizeLogLine,
  type ComponentSnapshot,
  type RequirementsReport,
  type SetupRecord,
  type SetupView,
  type SupervisedComponent,
} from '@tpi/core';

/**
 * The diagnostics bundle (DSK-025, design 8.7): a zip the student saves or a text summary they copy,
 * to attach to a support request. It holds facts about this installation and the recent redacted log,
 * and NOTHING that grants access: no token, key, pairing code, consent payload, environment variable,
 * workspace content or attempt key. Session ids appear only as a short fingerprint. Crash dumps are
 * NEVER included: a minidump is process memory and can hold exactly the secrets this bundle excludes.
 */

/** Short, stable, non-reversible tag of an id: enough to tell sessions apart in a support thread. */
export function fingerprint(id: string): string {
  return createHash('sha256').update(id).digest('hex').slice(0, 8);
}

export const DIAGNOSTICS_LOG_LINES = 2000;

export interface DiagnosticsAppFacts {
  readonly version: string;
  /** `release`, `demo` or `development`. */
  readonly flavour: string;
  readonly electron: string;
  readonly chrome: string;
  readonly node: string;
  readonly os: string;
  readonly arch: string;
}

export interface DiagnosticsImageFacts {
  readonly lockId: string;
  readonly stub: boolean;
  readonly images: readonly {
    readonly name: string;
    /** `repository@sha256:digest`. */
    readonly ref: string;
    readonly present?: boolean;
  }[];
}

export interface DiagnosticsInput {
  readonly generatedAt: string;
  readonly app: DiagnosticsAppFacts;
  readonly runtime?: 'docker' | 'vm';
  readonly checks?: RequirementsReport | undefined;
  /** Output of the engine collectors (versions, context, memory, labelled resources). */
  readonly engine?: readonly string[] | undefined;
  /** Output of VM collectors when running in VM mode (TPI_RUNTIME=vm). */
  readonly vm?: readonly string[] | undefined;
  readonly setup?: { readonly view?: SetupView; readonly record?: SetupRecord } | undefined;
  readonly imageLock?: DiagnosticsImageFacts | undefined;
  /** The supervisor's view of each component (DSK-024); absent while no session is supervised. */
  readonly supervision?: Readonly<Record<SupervisedComponent, ComponentSnapshot>> | undefined;
  /** Raw ids of the sessions this app knows. They are replaced by fingerprints everywhere. */
  readonly sessionIds: readonly string[];
  /** Attempt keys the app knows (the stored setup record's is always added). Replaced everywhere. */
  readonly attemptKeys?: readonly string[] | undefined;
  /** The anonymous installation id. Replaced everywhere. */
  readonly installId?: string | undefined;
  /** Log lines as read from disk; they are sanitized again here. */
  readonly logLines: readonly string[];
}

const UUID = /\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi;

/** The ids this bundle must never show raw, each with the tag that replaces it. */
function knownIdsOf(input: DiagnosticsInput): readonly { id: string; tag: string }[] {
  return [
    ...input.sessionIds.map((id) => ({ id, tag: 'session' })),
    ...(input.setup?.record === undefined
      ? []
      : [
          { id: input.setup.record.sessionId, tag: 'session' },
          { id: input.setup.record.attemptKey, tag: 'attempt' },
        ]),
    ...(input.attemptKeys ?? []).map((id) => ({ id, tag: 'attempt' })),
    ...(input.installId === undefined ? [] : [{ id: input.installId, tag: 'install' }]),
  ];
}

/**
 * Replaces the known ids by a fingerprint, then ANY other UUID too: an id the app did not know it had
 * (a stale attempt, another install) is just as identifying. Longest ids first so that an id that
 * contains another one is replaced whole.
 */
function scrubIds(text: string, known: readonly { id: string; tag: string }[]): string {
  let out = text;
  const ordered = [...known].sort((a, b) => b.id.length - a.id.length);
  for (const { id, tag } of ordered) {
    if (id !== '') out = out.split(id).join(`${tag}#${fingerprint(id)}`);
  }
  return out.replace(UUID, (uuid) => `id#${fingerprint(uuid)}`);
}

function checksSection(checks: RequirementsReport | undefined): string[] {
  if (checks === undefined) return ['Requirement checks: not run yet'];
  const lines = [`Requirement checks: ${checks.passed ? 'passed' : 'did not pass'}`];
  for (const check of checks.checks) {
    lines.push(
      `  - ${check.id}: ${check.status}${check.detail === undefined ? '' : ` (${check.detail})`}`,
    );
  }
  const system = checks.system;
  const engineDetails =
    system.runtime === 'vm'
      ? `runtime=vm vmEngine=${system.vmEngineVersion ?? 'unknown'}${system.hypervisor ? ` hypervisor=${system.hypervisor}` : ''}`
      : `docker=${system.dockerVersion ?? 'unknown'}`;
  lines.push(
    `  System: os=${system.os} ${engineDetails} ram=${
      system.totalRamBytes === undefined ? 'unknown' : `${String(system.totalRamBytes)} B`
    } freeDisk=${system.freeDiskBytes === undefined ? 'unknown' : `${String(system.freeDiskBytes)} B`}`,
  );
  return lines;
}

function setupSection(setup: DiagnosticsInput['setup']): string[] {
  const view = setup?.view;
  const record = setup?.record;
  if (view === undefined && record === undefined) return ['Setup: no information'];
  const lines: string[] = [];
  if (view !== undefined) {
    lines.push(
      `Setup: state=${view.state}${view.cancelCause === undefined ? '' : ` cancel=${view.cancelCause}`}`,
    );
    lines.push(`  steps: ${view.steps.map((step) => `${step.id}=${step.status}`).join(', ')}`);
    if (view.failure !== undefined) {
      lines.push(
        `  failure: step=${view.failure.step} class=${view.failure.class} code=${view.failure.code} retryable=${String(view.failure.retryable)}`,
      );
    }
    if (view.retrying !== undefined) {
      lines.push(
        `  retrying: ${view.retrying.step} ${String(view.retrying.attempt)}/${String(view.retrying.of)}`,
      );
    }
  } else {
    lines.push('Setup: state unknown');
  }
  if (record !== undefined) {
    // Allow-list: the attempt key and the workspace volume name are left out on purpose.
    lines.push(
      `  record: session=session#${fingerprint(record.sessionId)} lastStep=${record.lastStep} keySource=${record.attemptKeySource} updatedAt=${record.updatedAt}` +
        (record.provisionedAt === undefined ? '' : ` provisionedAt=${record.provisionedAt}`) +
        (record.ideStartedAt === undefined ? '' : ` ideStartedAt=${record.ideStartedAt}`) +
        (record.stackHash === undefined ? '' : ` stack=${record.stackHash.slice(0, 12)}`) +
        (record.cancelled === undefined ? '' : ` cancelled=${record.cancelled}`),
    );
    if (record.failure !== undefined) {
      lines.push(
        `  record failure: step=${record.failure.step} class=${record.failure.failureClass} reason=${record.failure.reason} retryable=${String(record.failure.retryable)}`,
      );
    }
  }
  return lines;
}

function supervisionSection(supervision: DiagnosticsInput['supervision']): string[] {
  if (supervision === undefined) return ['Supervision: not running'];
  return [
    'Supervision:',
    ...SUPERVISED_COMPONENTS.map((component) => {
      const state = supervision[component];
      const counts =
        state.restartsInWindow === 0 && state.consecutiveFailures === 0
          ? ''
          : ` restarts=${String(state.restartsInWindow)} failures=${String(state.consecutiveFailures)}`;
      return `  ${component}: ${state.phase}${counts}`;
    }),
  ];
}

function imagesSection(images: DiagnosticsImageFacts | undefined): string[] {
  if (images === undefined) return ['Platform images: not available'];
  const lines = [`Platform images: lock ${images.lockId}${images.stub ? ' (stub)' : ''}`];
  for (const image of images.images) {
    const state = image.present === undefined ? '' : image.present ? ' [present]' : ' [missing]';
    lines.push(`  - ${image.name}: ${image.ref}${state}`);
  }
  return lines;
}

/** The text summary. Every line is redacted and session ids are fingerprints. */
export function buildDiagnosticsSummary(input: DiagnosticsInput): string {
  const { app } = input;
  const lines = [
    'TPI Assessment diagnostics',
    `Generated: ${input.generatedAt}`,
    '',
    'App',
    `  Version: ${app.version}`,
    `  Build: ${app.flavour}`,
    `  Electron: ${app.electron}`,
    `  Chrome: ${app.chrome}`,
    `  Node: ${app.node}`,
    `  OS: ${app.os}`,
    `  Arch: ${app.arch}`,
    '',
    ...checksSection(input.checks),
    '',
    ...(input.runtime === 'vm' || input.vm !== undefined
      ? input.vm === undefined
        ? ['MicroVM: unavailable']
        : ['MicroVM:', ...input.vm.map((line) => `  ${line}`)]
      : input.engine === undefined
        ? ['Engine: unavailable']
        : ['Engine:', ...input.engine.map((line) => `  ${line}`)]),
    '',
    ...setupSection(input.setup),
    '',
    ...supervisionSection(input.supervision),
    '',
    ...imagesSection(input.imageLock),
    '',
    `Sessions known to the app: ${
      input.sessionIds.length === 0
        ? 'none'
        : input.sessionIds.map((id) => `session#${fingerprint(id)}`).join(', ')
    }`,
    'Crash dumps: never included (they stay on this computer)',
    `Log lines: ${String(input.logLines.length)} (redacted, see logs/main.log)`,
    '',
  ];
  return redactText(scrubIds(lines.join('\n'), knownIdsOf(input)));
}

export interface ZipOptions {
  /** Deflate level; `0` stores the text uncompressed (tests use it to scan the raw bytes). */
  readonly level?: 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9;
}

/** `summary.txt` and `logs/main.log` (redacted again). Nothing else, crash dumps included. */
export function buildDiagnosticsZip(input: DiagnosticsInput, options: ZipOptions = {}): Uint8Array {
  const level = options.level ?? 6;
  const mtime = new Date(input.generatedAt);
  const known = knownIdsOf(input);
  const log = input.logLines
    .map((line) => sanitizeLogLine(scrubIds(line, known)))
    .map((line) => `${line}\n`)
    .join('');
  const files: Zippable = {
    'summary.txt': [strToU8(buildDiagnosticsSummary(input)), { level, mtime }],
    'logs/main.log': [strToU8(log), { level, mtime }],
  };
  return zipSync(files);
}

export interface DiagnosticsDeps {
  readonly now: () => number;
  readonly app: DiagnosticsAppFacts;
  readonly checks: () => RequirementsReport | undefined;
  readonly engine: () => Promise<readonly string[]>;
  readonly setup: () => DiagnosticsInput['setup'] | Promise<DiagnosticsInput['setup']>;
  readonly imageLock: () =>
    DiagnosticsImageFacts | undefined | Promise<DiagnosticsImageFacts | undefined>;
  /** Optional: the supervisor's per-component state. */
  readonly supervision?: () => DiagnosticsInput['supervision'];
  readonly sessionIds: () => readonly string[];
  /** Optional: the anonymous installation id, so it can be scrubbed from every line. */
  readonly installId?: () => string | undefined | Promise<string | undefined>;
  readonly readLogTail: (count: number) => Promise<readonly string[]>;
}

export interface DiagnosticsService {
  /** The short text for the clipboard. */
  summary(): Promise<string>;
  zip(): Promise<Uint8Array>;
}

async function attempt<T>(read: () => T | Promise<T>): Promise<T | undefined> {
  try {
    return await read();
  } catch {
    // A section that cannot be read is reported as unavailable; the bundle still gets built.
    return undefined;
  }
}

/** Gathers the facts from the ports. A failing section never stops the bundle. */
export function createDiagnosticsService(deps: DiagnosticsDeps): DiagnosticsService {
  async function gather(withLogs: boolean): Promise<DiagnosticsInput> {
    const [checks, engine, setup, imageLock, logLines] = await Promise.all([
      attempt(deps.checks),
      attempt(deps.engine),
      attempt(deps.setup),
      attempt(deps.imageLock),
      withLogs ? attempt(() => deps.readLogTail(DIAGNOSTICS_LOG_LINES)) : Promise.resolve([]),
    ]);
    return {
      generatedAt: new Date(deps.now()).toISOString(),
      app: deps.app,
      checks,
      engine,
      setup,
      imageLock,
      supervision: deps.supervision === undefined ? undefined : await attempt(deps.supervision),
      sessionIds: (await attempt(deps.sessionIds)) ?? [],
      installId: deps.installId === undefined ? undefined : await attempt(deps.installId),
      logLines: logLines ?? [],
    };
  }
  return {
    summary: async () => buildDiagnosticsSummary(await gather(false)),
    zip: async () => buildDiagnosticsZip(await gather(true)),
  };
}
