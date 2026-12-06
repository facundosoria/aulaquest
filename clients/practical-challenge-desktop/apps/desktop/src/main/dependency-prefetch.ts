import { randomBytes } from 'node:crypto';
import type { Stack } from '@tpi/contracts';
import {
  deriveEgressPolicy,
  describeError,
  toolchainFamily,
  type ToolchainExecutorPort,
  type ToolchainFamily,
} from '@tpi/core';

/**
 * Downloads the libraries of a session before the student opens the editor, so that code completion
 * knows them from the first moment instead of after the student's first build.
 *
 * It runs one command per toolchain of a known family, in a toolchain container like any run (same
 * image, limits, isolation and egress), right after the IDE started. It downloads (or, for C#,
 * restores from the image's own NuGet cache) without compiling the project or running its tests. It
 * is NOT a guarantee that nothing of the project runs: the workspace may already hold the attempt's
 * work (the prefetch runs on every launch, also when the repository step found it `already-present`),
 * so the commands below are chosen to run as little project code as possible, and all of it stays in
 * the toolchain container (same isolation and egress as any run).
 *
 * - **Maven**: `mvn dependency:go-offline` fills the session's Maven repository volume (the IDE gave
 *   it its owner, see MAVEN_REPOSITORY_DIR), the dependencies AND the plugins of the build: the Java
 *   language server imports the project offline and, without the plugins (`dependency:resolve` alone),
 *   it cannot configure it and completes nothing, not even the JDK. Surefire's test providers are
 *   resolved only when a build runs, so the first `mvn test` may still download a little. Residual
 *   risk: Maven loads the build extensions and plugins the `pom.xml` declares to resolve them, which
 *   is code of the project (inside the container).
 * - **Node**: `npm ci` puts `node_modules` in the workspace (ignored by the telemetry watcher and, in
 *   the templates, by Git), exactly what the student's own first `npm ci` does. It needs the
 *   `package-lock.json`; without one it fails and nothing is written. `--ignore-scripts`: the
 *   lifecycle scripts (preinstall/install/postinstall/prepare) of the workspace package and of its
 *   dependencies would run project code outside the Runner's run events. The student's own `npm ci`
 *   (through the Runner) still runs them, so packages with native builds are completed then.
 * - **.NET**: `dotnet restore` writes `obj/project.assets.json` (ignored like `node_modules`), which
 *   the C# language server needs to know the NuGet packages. Egress stays NONE: the packages come
 *   from the image. Residual risk: MSBuild evaluates the project to restore it, which may run
 *   targets and imports the project declares (inside the container, without network).
 *
 * The project is often not at the toolchain's workdir (`/workspace`) but in a folder of it
 * (`components/api/Exercise.slnx`): the command runs through a fixed `sh` script that finds the
 * shallowest level of the workdir with project files (up to three levels down, skipping `node_modules`,
 * `target`, `bin`, `obj` and hidden folders) and runs the tool there, once per project found there. A
 * root Maven aggregator is therefore built once, not once per module. File names are only ever passed
 * as quoted arguments, never interpreted by the shell.
 *
 * It goes straight to the executor, not through the Runner: it is not a run of the student, so it emits
 * no RUN_STARTED/RUN_FINISHED and does not show in the Runner panel. It never fails the start: without
 * network, without a project file or past `timeoutMs` the student still gets completion for the
 * language and the project, and the libraries arrive with their first build.
 */

/** Argv of the prefetch of each family: batch mode, quiet output (nobody reads it). */
export const PREFETCH_COMMANDS: Readonly<Partial<Record<ToolchainFamily, readonly string[]>>> = {
  maven: ['mvn', '--batch-mode', '--quiet', 'dependency:go-offline'],
  node: ['npm', 'ci', '--ignore-scripts', '--no-audit', '--no-fund', '--loglevel=error'],
  dotnet: ['dotnet', 'restore', '--verbosity', 'quiet'],
};

/**
 * Where each family's project is, in order of preference (`find -name` patterns), and whether the tool
 * takes the project file as its last argument (`dotnet restore Exercise.slnx`: a folder with two
 * projects needs it) or just runs in its folder (`mvn`, `npm ci`). .NET prefers solutions, which
 * restore every project they list, and falls back to the projects themselves.
 */
const PROJECT_FILES: Readonly<
  Partial<
    Record<
      ToolchainFamily,
      { readonly patterns: readonly (readonly string[])[]; readonly passFile: boolean }
    >
  >
> = {
  maven: { patterns: [['pom.xml']], passFile: false },
  node: { patterns: [['package-lock.json']], passFile: false },
  dotnet: { patterns: [['*.sln', '*.slnx'], ['*.csproj']], passFile: true },
};

/** Quotes a fixed pattern for the script; the patterns are constants of this file, never input. */
const shellQuote = (value: string): string => `'${value.replaceAll("'", `'\\''`)}'`;

/**
 * Prints the project files of the shallowest level that has any (up to three levels down, at most 8),
 * matching the `find` tests given as arguments. Dependency, build and hidden folders are not entered.
 */
const SHALLOWEST = String.raw`shallowest() {
  find . -maxdepth 3 \( -name node_modules -o -name target -o -name bin -o -name obj -o \( -name '.*' ! -name . \) \) -prune -o -type f \( "$@" \) -print \
    | awk -F/ '{ print NF - 1 "\t" $0 }' | LC_ALL=C sort -n \
    | awk -F'\t' 'NR == 1 { depth = $1 } $1 == depth { print $2 }' | head -n 8
}`;

/**
 * The `sh -c` script of a family: the tool's argv comes in as `"$@"`, so the script never builds a
 * command line from file names. Exits 0 when the workdir has no project (nothing to fetch), 1 when a
 * project's fetch failed (after trying the others).
 */
export function prefetchScript(family: ToolchainFamily): string | undefined {
  const files = PROJECT_FILES[family];
  if (files === undefined) return undefined;
  const lookups = files.patterns.map((patterns) =>
    patterns.map((pattern) => `-name ${shellQuote(pattern)}`).join(' -o '),
  );
  const run = files.passFile
    ? '( cd "${file%/*}" && "$@" "${file##*/}" ) || status=1'
    : '( cd "${file%/*}" && "$@" ) || status=1';
  return [
    'set -u',
    SHALLOWEST,
    `files=$(shallowest ${lookups[0] ?? ''})`,
    ...lookups.slice(1).map((lookup) => `[ -n "$files" ] || files=$(shallowest ${lookup})`),
    '[ -n "$files" ] || exit 0',
    'status=0',
    'while IFS= read -r file; do',
    `  ${run}`,
    'done <<EOF',
    '$files',
    'EOF',
    'exit "$status"',
  ].join('\n');
}

export interface DependencyPrefetchDeps {
  readonly executor: ToolchainExecutorPort;
  /** Runs `callback` once after `delayMs`; returns the function that cancels it. */
  readonly schedule: (callback: () => void, delayMs: number) => () => void;
  /** Longest wait for each toolchain; the container is killed past it. */
  readonly timeoutMs: number;
  /** A line for the developer log; never shown to the student. */
  readonly onWarning?: (message: string) => void;
}

export interface DependencyPrefetchTarget {
  readonly sessionId: string;
  readonly attemptKey?: string;
  readonly stack: Stack;
}

export type DependencyPrefetchResult = 'resolved' | 'failed' | 'timeout';

/**
 * Fetches the libraries of every toolchain of a known family, all toolchains at the same time (each
 * has its own timeout, so the wait is the longest one, not the sum). Results keep the stack order.
 */
export async function prefetchDependencies(
  deps: DependencyPrefetchDeps,
  target: DependencyPrefetchTarget,
): Promise<readonly DependencyPrefetchResult[]> {
  const runs: Promise<DependencyPrefetchResult>[] = [];
  for (const [index, toolchain] of target.stack.toolchains.entries()) {
    const family = toolchainFamily(toolchain);
    const tool = PREFETCH_COMMANDS[family];
    const script = prefetchScript(family);
    if (tool === undefined || script === undefined) continue;
    const command = ['sh', '-c', script, `tpi-prefetch-${family}`, ...tool];
    runs.push(prefetchOne(deps, target, toolchain, family, command, index));
  }
  return Promise.all(runs);
}

async function prefetchOne(
  deps: DependencyPrefetchDeps,
  target: DependencyPrefetchTarget,
  toolchain: Stack['toolchains'][number],
  family: ToolchainFamily,
  command: readonly string[],
  index: number,
): Promise<DependencyPrefetchResult> {
  const warn = (message: string): void => {
    try {
      deps.onWarning?.(message);
    } catch {
      // Logging is best effort.
    }
  };
  const label = `the ${family} libraries of "${toolchain.alias}"`;
  try {
    const execution = await deps.executor.start(
      {
        sessionId: target.sessionId,
        ...(target.attemptKey === undefined ? {} : { attemptKey: target.attemptKey }),
        // The suffix keeps a retried start from colliding with a previous container still being removed.
        runId: `prefetch-${family}-${String(index)}-${randomBytes(3).toString('hex')}`,
        // Fetching libraries runs nothing of the student's.
        kind: 'BUILD',
        toolchain,
        command,
        workdir: toolchain.workdir,
        egress: deriveEgressPolicy(target.stack.network),
        // No service is needed to fetch libraries, and none has been started yet.
        services: [],
        ports: [],
      },
      () => undefined,
    );
    // An object, not a `let`: the timer sets it from a callback.
    const run = { timedOut: false };
    const cancelTimer = deps.schedule(() => {
      run.timedOut = true;
      void execution.kill();
    }, deps.timeoutMs);
    try {
      const outcome = await execution.finished;
      if (run.timedOut) {
        warn(`Prefetching ${label} took too long and was stopped.`);
        return 'timeout';
      }
      if (outcome.exitCode !== 0) {
        warn(`Prefetching ${label} ended with exit code ${String(outcome.exitCode)}.`);
        return 'failed';
      }
      return 'resolved';
    } finally {
      cancelTimer();
    }
  } catch (error) {
    warn(`Prefetching ${label} could not run (${String(describeError(error).errorName)}).`);
    return 'failed';
  }
}
