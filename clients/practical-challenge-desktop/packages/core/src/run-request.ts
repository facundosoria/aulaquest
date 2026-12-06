import {
  RUN_LAUNCHERS,
  RUN_KINDS,
  RUNNER_PROFILES,
  parseRunLauncher,
  err,
  ok,
  type Result,
  type RunKind,
  type RunLauncher,
  type RunnerProfile,
  type Stack,
  type Toolchain,
} from '@tpi/contracts';
import { agentRunCommandAllowed } from './agent-run-command';

/** The request model of the Runner (RUN-002). Nothing else may travel in a request. */
export interface RunRequest {
  readonly alias: string;
  readonly kind: RunKind;
  /** Full argv for the toolchain image. Never passed to a shell. */
  readonly command: readonly string[];
  /** Working directory as the IDE sees it; must be inside the workspace. */
  readonly cwd: string;
  /**
   * Who started the run (contract 3.8 `RUN_STARTED.launchedBy`). A client hint set by `tpi-run` from
   * the environment of the agent terminal; absent means the student's own terminal.
   */
  readonly launchedBy?: RunLauncher;
}

export type RunRejectionCode =
  | 'invalid-request'
  | 'unknown-field'
  | 'raw-image'
  | 'unknown-alias'
  | 'kind-not-allowed'
  | 'cwd-outside-workspace'
  | 'too-many-runs'
  | 'server-already-running'
  | 'dependency-not-running'
  | 'shutting-down';

export interface RunRejection {
  readonly code: RunRejectionCode;
  readonly message: string;
}

/** A validated request resolved against the stack. */
export interface ResolvedRunRequest {
  readonly request: RunRequest;
  readonly toolchain: Toolchain;
  /** `cwd` translated to the toolchain container (under `toolchain.workdir`). */
  readonly workdir: string;
}

export const MAX_COMMAND_ARGS = 64;
export const MAX_ARG_LENGTH = 4096;

const ALLOWED_FIELDS: ReadonlySet<string> = new Set([
  'alias',
  'kind',
  'command',
  'cwd',
  'launchedBy',
]);
/** Anything that looks like `repo/name`, `name:tag` or `name@sha256:...` is an image, not an alias. */
const IMAGE_LIKE = /[/:@]/;

const reject = (code: RunRejectionCode, message: string): Result<never, RunRejection> =>
  err({ code, message });

/** POSIX normalisation without touching the host filesystem (the IDE side is always POSIX). */
function normalizePosix(path: string): string {
  const out: string[] = [];
  for (const part of path.split('/')) {
    if (part === '' || part === '.') continue;
    if (part === '..') out.pop();
    else out.push(part);
  }
  return `/${out.join('/')}`;
}

/**
 * True when the toolchain runs in a folder of the shared workspace volume: a v2 component, or a v1
 * toolchain whose workdir is a sub-folder of the workspace root (`/workspace/components/api`). The
 * volume is then mounted at the workspace root and the run starts in that folder; mounting it at the
 * folder itself would nest the whole workspace inside it (`components/api/components/api`).
 */
export function sharesWorkspaceVolume(toolchain: Toolchain, workspaceRoot = '/workspace'): boolean {
  if (toolchain.component !== undefined) return true;
  const root = normalizePosix(workspaceRoot);
  return normalizePosix(toolchain.workdir).startsWith(`${root}/`);
}

/** Command-line spellings of a runner profile: `tpi-run mvn` is `tpi-run maven`. */
const ALIAS_SPELLINGS: Readonly<Record<string, RunnerProfile>> = {
  mvn: 'maven',
  npm: 'node',
  npx: 'node',
};

/** The runner profile of the build tool an agent run starts (`mvn` is `maven`, `npm` is `node`). */
const PROFILE_TOOL: Readonly<Record<RunnerProfile, string>> = {
  maven: 'mvn',
  node: 'npm',
  dotnet: 'dotnet',
};
const TOOL_PROFILE: Readonly<Record<string, RunnerProfile>> = {
  mvn: 'maven',
  npm: 'node',
  dotnet: 'dotnet',
};

/** The aliases the IDE shims hardcode (`mvn`, `npm`/`npx`, `dotnet`). Nothing else may fall back. */
const SHIM_ALIASES: ReadonlySet<string> = new Set(RUNNER_PROFILES);

type ToolchainLookup =
  | { readonly kind: 'declared'; readonly toolchain: Toolchain }
  | { readonly kind: 'shim'; readonly toolchain: Toolchain }
  | { readonly kind: 'ambiguous'; readonly candidates: readonly string[] }
  | { readonly kind: 'missing' };

/**
 * Resolves a request alias to a toolchain declared in the stack (RUN-002). A declared alias always
 * wins. A v2 composition names each toolchain after its component (`api`, `web`), so a shim alias
 * falls back to the only declared component that runs that runner profile. With two or more, the
 * component whose folder holds the requested cwd wins (component folders never nest, so at most one
 * does); otherwise the alias stays ambiguous and is never guessed.
 */
function lookupToolchain(stack: Stack, alias: string, cwd: string): ToolchainLookup {
  const declared = stack.toolchains.find((toolchain) => toolchain.alias === alias);
  if (declared !== undefined) return { kind: 'declared', toolchain: declared };
  const lowered = alias.toLowerCase();
  const profile = Object.hasOwn(ALIAS_SPELLINGS, lowered) ? ALIAS_SPELLINGS[lowered] : lowered;
  const spelled = stack.toolchains.find((toolchain) => toolchain.alias === profile);
  if (spelled !== undefined) return { kind: 'declared', toolchain: spelled };
  if (profile === undefined || !SHIM_ALIASES.has(profile)) return { kind: 'missing' };
  const candidates = stack.toolchains.filter(
    (toolchain) => toolchain.runnerProfile === (profile as RunnerProfile),
  );
  const only = candidates.length === 1 ? candidates[0] : undefined;
  if (only !== undefined) return { kind: 'shim', toolchain: only };
  if (candidates.length > 1) {
    const requested = normalizePosix(cwd);
    const holding = candidates.filter((toolchain) => {
      const workdir = normalizePosix(toolchain.workdir).replace(/\/$/, '');
      return requested === workdir || requested.startsWith(`${workdir}/`);
    });
    const holder = holding.length === 1 ? holding[0] : undefined;
    if (holder !== undefined) return { kind: 'shim', toolchain: holder };
    return {
      kind: 'ambiguous',
      candidates: candidates.map(
        (toolchain) => `${toolchain.alias} (${normalizePosix(toolchain.workdir)})`,
      ),
    };
  }
  return { kind: 'missing' };
}

/**
 * Validates an untrusted request (RUN-002, RUN-003). Pure: it neither starts nor touches anything.
 * Unknown fields and image references are rejected, never ignored.
 */
export function resolveRunRequest(
  input: unknown,
  stack: Stack,
  workspaceRoot: string,
): Result<ResolvedRunRequest, RunRejection> {
  if (input === null || typeof input !== 'object' || Array.isArray(input)) {
    return reject('invalid-request', 'The request must be an object.');
  }
  const record = input as Record<string, unknown>;

  if ('image' in record) {
    return reject(
      'raw-image',
      'Requests cannot name an image: use a toolchain alias declared in the stack.',
    );
  }
  const unknown = Object.keys(record).filter((key) => !ALLOWED_FIELDS.has(key));
  if (unknown.length > 0) {
    return reject('unknown-field', `Unknown request field(s): ${unknown.join(', ')}.`);
  }

  const { alias, kind, command, cwd } = record;
  if (
    record['launchedBy'] !== undefined &&
    !(RUN_LAUNCHERS as readonly unknown[]).includes(record['launchedBy'])
  ) {
    return reject('invalid-request', '"launchedBy" must be STUDENT or AGENT.');
  }
  const launchedBy = parseRunLauncher(record['launchedBy']);
  const requestOf = (resolved: string, dir: string): RunRequest => ({
    alias: resolved,
    kind: kind as RunKind,
    command: command as readonly string[],
    cwd: dir,
    ...(launchedBy === 'AGENT' ? { launchedBy } : {}),
  });
  if (typeof alias !== 'string' || alias === '') {
    return reject('invalid-request', '"alias" must be a non-empty string.');
  }
  if (IMAGE_LIKE.test(alias)) {
    return reject(
      'raw-image',
      `"${alias}" looks like an image reference: use a toolchain alias declared in the stack.`,
    );
  }
  if (typeof kind !== 'string' || !(RUN_KINDS as readonly string[]).includes(kind)) {
    return reject('invalid-request', `"kind" must be one of ${RUN_KINDS.join(', ')}.`);
  }
  if (
    !Array.isArray(command) ||
    command.length === 0 ||
    command.length > MAX_COMMAND_ARGS ||
    !command.every(
      (arg): arg is string =>
        typeof arg === 'string' && arg.length <= MAX_ARG_LENGTH && !arg.includes('\0'),
    ) ||
    command[0] === ''
  ) {
    return reject(
      'invalid-request',
      `"command" must be 1 to ${String(MAX_COMMAND_ARGS)} strings (argv); the first one cannot be empty.`,
    );
  }
  if (launchedBy === 'AGENT' && !agentRunCommandAllowed(command)) {
    return reject(
      'invalid-request',
      'A run launched by the assistant must be a build, test or run task of the toolchain (for example "mvn test" or "npm run build"), not an exact command.',
    );
  }
  if (typeof cwd !== 'string' || !cwd.startsWith('/') || cwd.includes('\0')) {
    return reject('invalid-request', '"cwd" must be an absolute path.');
  }

  const lookup = lookupToolchain(stack, alias, cwd);
  if (lookup.kind === 'ambiguous') {
    return reject(
      'unknown-alias',
      `Toolchain "${alias}" is not declared and ${String(lookup.candidates.length)} components run that profile: run it inside the folder of one of ${lookup.candidates.join(', ')}.`,
    );
  }
  if (lookup.kind === 'missing') {
    const components = stack.toolchains
      .filter((toolchain) => toolchain.component !== undefined)
      .map((toolchain) => toolchain.alias);
    return reject(
      'unknown-alias',
      `Toolchain "${alias}" is not declared in this session's stack.${
        components.length > 0 ? ` Components: ${components.join(', ')}.` : ''
      }`,
    );
  }
  const toolchain = lookup.toolchain;
  // A run of the assistant addressed to a v2 component must use that component's own build tool: the
  // component id is only a target, never a way to run `mvn` inside the Node component's container.
  const profile = toolchain.runnerProfile;
  if (
    launchedBy === 'AGENT' &&
    profile !== undefined &&
    TOOL_PROFILE[command[0] ?? ''] !== profile
  ) {
    return reject(
      'invalid-request',
      `Component "${toolchain.alias}" runs the "${profile}" toolchain: use "tpi-run ${toolchain.alias} -- <${PROFILE_TOOL[profile]} command>".`,
    );
  }
  /** A shim alias resolves to the component it names, so run events and the run log agree with it. */
  const resolvedAlias = toolchain.alias;
  if (!toolchain.kinds.includes(kind as RunKind)) {
    return reject('kind-not-allowed', `Toolchain "${alias}" does not allow ${kind} runs.`);
  }

  const root = normalizePosix(workspaceRoot);
  const requestedCwd = normalizePosix(cwd);
  const componentRoot = sharesWorkspaceVolume(toolchain, root)
    ? normalizePosix(toolchain.workdir).replace(/\/$/, '')
    : undefined;
  // A v2 component mounts the shared volume at the workspace root but runs in its own folder: a run
  // requested exactly at the root starts there. Any other cwd outside the folder is still refused.
  const resolvedCwd =
    componentRoot !== undefined && requestedCwd === root ? componentRoot : requestedCwd;

  if (resolvedCwd !== root && !resolvedCwd.startsWith(`${root}/`)) {
    return reject('cwd-outside-workspace', `The working directory must be inside ${root}.`);
  }
  if (componentRoot !== undefined) {
    // A v2 component owns one folder of the shared workspace and cannot leave it (the volume is
    // mounted at the workspace root, not at the folder).
    if (resolvedCwd !== componentRoot && !resolvedCwd.startsWith(`${componentRoot}/`)) {
      return reject(
        'cwd-outside-workspace',
        `The working directory of "${resolvedAlias}" must be inside ${componentRoot}.`,
      );
    }
    return ok({
      request: requestOf(resolvedAlias, resolvedCwd),
      toolchain,
      workdir: resolvedCwd,
    });
  }
  const relative = resolvedCwd.slice(root.length);
  const workdir = `${normalizePosix(toolchain.workdir).replace(/\/$/, '')}${relative}` || '/';

  return ok({
    request: requestOf(resolvedAlias, resolvedCwd),
    toolchain,
    workdir,
  });
}
