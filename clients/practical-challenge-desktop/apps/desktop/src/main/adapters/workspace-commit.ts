import { randomBytes } from 'node:crypto';
import type { AttachedProcess, AttachRequest, WorkingTreeCommitOutcome } from '@tpi/core';

/** The student's repository inside the IDE container. */
export const WORKSPACE_PATH = '/workspace';

/** Fixed and non-personal: the commit message never carries the student's data. */
export const AUTOMATIC_COMMIT_MESSAGE = 'chore: automatic submission snapshot';

/** Bounds of the hand-over to the Sandbox (the server answers `submission-too-large` beyond them). */
export const SUBMISSION_MAX_FILES = 500;
export const SUBMISSION_MAX_BYTES = 5 * 1024 * 1024;

/** `assertAttachAllowed` refuses a command with more than this many arguments after the program. */
export const MAX_ATTACH_COMMAND_ARGS = 32;

/** The user that owns /workspace: the agent (uid 1001) cannot write there, so the student does. */
const STUDENT_USER = '1000:1000';
const TIMEOUT_BINARY = '/usr/bin/timeout';
const ENV_BINARY = '/usr/bin/env';
const GIT_BINARY = '/usr/bin/git';
const RM_BINARY = '/bin/rm';
const SH_BINARY = '/bin/sh';
const EMPTY_TREE = '4b825dc642cb6eb9a060e54bf8d69288fbee4904';
const NO_COMMIT = '0'.repeat(40);
const OID = /^[0-9a-f]{40}$/;
const GITLINK_MODE = '160000';

/** Container-side deadline of one command, in seconds (the host-side timeout is a little longer). */
export const DEFAULT_COMMAND_DEADLINE_SECONDS = 55;
/** `timeout` escalates from TERM to KILL after this many seconds (less on a very short host timeout). */
const KILL_AFTER_SECONDS = 2;
/** The real index is resynced this many times at most, and only while the failure is a quick one. */
const RESYNC_ATTEMPTS = 3;
const DEFAULT_RESYNC_DELAY_MS = 250;
/** `timeout` exits with 124 when the deadline hit and with 137 when it had to KILL. */
const TIMED_OUT_CODES: readonly (number | null)[] = [124, 137];

export interface GitInvocation {
  /** The whole environment of the process: nothing is inherited from the container. */
  readonly env: Readonly<Record<string, string>>;
  readonly args: readonly string[];
  /** Absolute executable to run instead of git (the cleanup and the process check only). */
  readonly program?: string;
}

export interface GitRunResult {
  readonly code: number | null;
  readonly stdout: string;
  readonly stderr: string;
  /** The output went over the cap and was dropped. */
  readonly truncated: boolean;
}

/** Runs one git invocation. Rejects when the process cannot run or times out. */
export type GitRun = (invocation: GitInvocation) => Promise<GitRunResult>;

/**
 * Something that did not fail the submit but leaves the container in a state worth a log line:
 * - `index-resync-failed`: HEAD is the new commit but the student's index still holds the old tree, so
 *   `git status` shows the submission as staged reversals until the student runs `git reset`.
 * - `process-left-behind`: after a timeout a process of this submission was still alive when the
 *   check gave up; the deadline inside the container is the only thing that was meant to end it.
 */
export type CommitWarning = 'index-resync-failed' | 'process-left-behind';

export interface CommitOptions {
  readonly workspace?: string;
  /** Where the throw-away index of the submission lives (inside the container). */
  readonly tempDir?: string;
  /** Called with a short fixed code, never with git output. */
  readonly onWarning?: (warning: CommitWarning) => void;
  /** Pause before the second resync attempt (doubles on the third); tests set it to 0. */
  readonly resyncDelayMs?: number;
  /**
   * Reports the exact commit the delivery is pinned to: the new commit, or the existing HEAD when the
   * tree is clean. Without it the outcome keeps its original shape. A repository with no commit at all
   * is clean but has no commit to pin, so it carries no sha.
   */
  readonly captureSha?: boolean;
}

/**
 * The environment of every git run: no inherited variables (so no GIT_DIR / GIT_WORK_TREE / GIT_EXEC
 * and friends), no system or global configuration, and a fixed identity that is not the student's.
 */
export const FIXED_ENV: Readonly<Record<string, string>> = {
  HOME: '/tmp',
  PATH: '/usr/bin:/bin',
  GIT_CONFIG_GLOBAL: '/dev/null',
  GIT_CONFIG_SYSTEM: '/dev/null',
  GIT_AUTHOR_NAME: 'TPI Assessment',
  GIT_AUTHOR_EMAIL: 'assessment@tpi.invalid',
  GIT_COMMITTER_NAME: 'TPI Assessment',
  GIT_COMMITTER_EMAIL: 'assessment@tpi.invalid',
};

/** `-c` overrides beat the untrusted `.git/config` of the student. */
export const HARDENING = [
  'core.hooksPath=/dev/null',
  'commit.gpgsign=false',
  'core.fsmonitor=false',
  'core.autocrlf=false',
  // GIT_CONFIG_GLOBAL does not switch off the default excludes file ($HOME/.config/git/ignore). The
  // student's own .gitignore and .git/info/exclude still apply: that is what they expect. (There is
  // no gc.auto here: none of the plumbing commands run starts a gc, and the attach guard allows at
  // most 32 arguments, which the longest call, commit-tree, now uses in full.)
  'core.excludesFile=/dev/null',
].flatMap((setting) => ['-c', setting]);

/**
 * Default local excludes of a delivery. Challenge templates do not always ship a `.gitignore`, and
 * `npm ci` (or a build) leaves this generated output in the working tree. Writing them to
 * `.git/info/exclude` is a safety net: the file is local, is never committed, and `git add -A`
 * already honours it, so the 500 files / 5 MiB bound is measured AFTER these exclusions. The
 * trailing slash matches DIRECTORIES only: a legitimate file such as `src/dist-utils.ts` survives.
 */
export const GENERATED_OUTPUT_DIRECTORIES: readonly string[] = [
  'node_modules',
  '.angular',
  'dist',
  'bin',
  'obj',
  'target',
  'TestResults',
  '.vs',
];
export const GENERATED_OUTPUT_PATTERNS: readonly string[] = GENERATED_OUTPUT_DIRECTORIES.map(
  (name) => `${name}/`,
);

/** How many of the biggest folders the too-large student text names. */
export const LARGEST_FOLDERS_IN_MESSAGE = 3;

/** Glob pathspecs matching the CONTENTS of those directories at any depth, never a plain file. */
const GENERATED_PATHSPECS = GENERATED_OUTPUT_DIRECTORIES.map((name) => `:(glob)**/${name}/**`);
const QUOTED_PATHSPECS = GENERATED_PATHSPECS.map((spec) => `'${spec}'`).join(' ');
const GIT_HARDENING = HARDENING.join(' ');

/**
 * Best-effort preparation of a workspace, run before a delivery/sync and again over the submission's
 * throw-away index. One `/bin/sh` call in the workspace (in production inside the IDE container), so
 * it works even though the student has no real console. Never throws and never deletes a disk file.
 *
 * 1. Appends the default patterns to the local `info/exclude`, resolved with
 *    `git rev-parse --git-path` so a `.git` that is a gitfile or a linked worktree is respected.
 *    Existing lines are kept and a pattern already present is not added again.
 * 2. Removes those directories from the ACTIVE index (`git rm -r --cached --ignore-unmatch`): the
 *    student's real index on the first call, the submission's throw-away index on the second. This
 *    unblocks deliveries that had those folders staged by an earlier sync. Only directory pathspecs
 *    are used, so `src/dist-utils.ts` is never removed; `--cached` keeps every file on disk.
 */
const ENSURE_EXCLUSIONS_SCRIPT = `w=$1; shift
cd "$w" || exit 0
f=$(git ${GIT_HARDENING} rev-parse --git-path info/exclude) || exit 0
[ -n "$f" ] || exit 0
mkdir -p "$(dirname -- "$f")" || exit 0
[ -f "$f" ] || : > "$f"
if [ -s "$f" ] && [ "$(tail -c 1 -- "$f" | od -An -tu1 | tr -d ' \\n')" != "10" ]; then printf '\\n' >> "$f"; fi
for p in "$@"; do
  grep -qxF -- "$p" "$f" 2>/dev/null || printf '%s\\n' "$p" >> "$f"
done
git ${GIT_HARDENING} rm -r --cached --ignore-unmatch -- ${QUOTED_PATHSPECS} >/dev/null 2>&1 || true
`;

async function prepareExclusions(
  run: GitRun,
  workspace: string,
  env: Readonly<Record<string, string>>,
): Promise<void> {
  try {
    await run({
      env,
      program: SH_BINARY,
      args: ['-c', ENSURE_EXCLUSIONS_SCRIPT, 'sh', workspace, ...GENERATED_OUTPUT_PATTERNS],
    });
  } catch {
    // A safety net must never stop a submit: a failure just leaves the previous behaviour.
  }
}

/** Writes the default excludes to `.git/info/exclude` and cleans the real index of the workspace. */
export async function ensureGeneratedOutputExcluded(
  run: GitRun,
  workspace: string = WORKSPACE_PATH,
): Promise<void> {
  await prepareExclusions(run, workspace, FIXED_ENV);
}

function invocation(
  workspace: string,
  args: readonly string[],
  env: Readonly<Record<string, string>> = FIXED_ENV,
): GitInvocation {
  return {
    env,
    args: [`--git-dir=${workspace}/.git`, `--work-tree=${workspace}`, ...HARDENING, ...args],
  };
}

const seconds = (value: number): string => String(Number(value.toFixed(3)));

/**
 * What `docker exec` receives: an absolute executable, never a shell string. `timeout` runs the whole
 * thing as its own process group and terminates the group at the deadline, so a hung git (and any
 * filter it spawned) dies inside the container instead of outliving the `docker exec` client. It is
 * a request to the kernel, not a guarantee: a process that leaves the group survives it.
 */
export function containerCommand(
  call: GitInvocation,
  deadlineSeconds: number = DEFAULT_COMMAND_DEADLINE_SECONDS,
  killAfterSeconds: number = KILL_AFTER_SECONDS,
): readonly string[] {
  return [
    TIMEOUT_BINARY,
    `--kill-after=${seconds(killAfterSeconds)}`,
    seconds(deadlineSeconds),
    ENV_BINARY,
    '-i',
    ...Object.entries(call.env).map(([key, value]) => `${key}=${value}`),
    call.program ?? GIT_BINARY,
    ...call.args,
  ];
}

const FAILED: WorkingTreeCommitOutcome = { kind: 'failed', reason: 'commit-failed' };
const NESTED_REPOSITORY: WorkingTreeCommitOutcome = {
  kind: 'failed',
  reason: 'nested-repository',
};

/**
 * Sums `git ls-tree -r -l -z`: `<mode> <type> <oid> <size>\t<path>\0` per entry. Also groups the
 * bytes by top-level folder so a delivery that is still too large can name its biggest folders.
 * Root-level files have no folder and are left out of that ranking.
 */
function measure(listing: string): {
  files: number;
  bytes: number;
  gitlinks: number;
  largestFolders: string[];
} {
  let files = 0;
  let bytes = 0;
  let gitlinks = 0;
  const folderBytes = new Map<string, number>();
  for (const entry of listing.split('\0')) {
    if (entry === '') continue;
    files += 1;
    // A gitlink (a nested repository staged as one entry) has size `-` and holds none of its files.
    if (entry.startsWith(`${GITLINK_MODE} `)) gitlinks += 1;
    const parsed = /^\S+ \S+ \S+\s+(\d+|-)\t([\s\S]*)$/.exec(entry);
    const size = Number(parsed?.[1]);
    if (Number.isFinite(size)) bytes += size;
    const path = parsed?.[2] ?? '';
    const slash = path.indexOf('/');
    if (slash > 0 && Number.isFinite(size)) {
      const folder = `${path.slice(0, slash)}/`;
      folderBytes.set(folder, (folderBytes.get(folder) ?? 0) + size);
    }
  }
  const largestFolders = [...folderBytes.entries()]
    .sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]))
    .slice(0, LARGEST_FOLDERS_IN_MESSAGE)
    .map(([name]) => name);
  return { files, bytes, gitlinks, largestFolders };
}

/**
 * Exits 0 once no process of this submission is left (every one of them carries the per-run `HOME=`
 * marker in its environment, the check itself does not), 1 if one is still there after ~10 s.
 */
/**
 * Lists the paths of the student's REAL index and adds them (and removes the ones gone from disk) in
 * the throw-away index. `$1` is the throw-away index, `$2` git, the rest the pinned git arguments.
 * The first git runs without GIT_INDEX_FILE (the real index), the second with it.
 */
const TRACKED_PATHS_SCRIPT =
  'idx=$1; git=$2; shift 2; ' +
  '"$git" "$@" ls-files -z | GIT_INDEX_FILE="$idx" "$git" "$@" update-index --add --remove -z --stdin';

const PROCESS_CHECK_SCRIPT = `
tries=0
while [ "$tries" -lt 10 ]; do
  alive=0
  for environ in /proc/[0-9]*/environ; do
    if /bin/grep -qaF -- "$1" "$environ" 2>/dev/null; then alive=1; break; fi
  done
  [ "$alive" = 0 ] && exit 0
  tries=$((tries + 1))
  /bin/sleep 1
done
exit 1
`;

/**
 * Saves everything in the workspace in ONE commit on top of the student's HEAD, so the submit
 * delivers what is in the working directory now (HU-25).
 *
 * The student controls `.git`, so: pinned git dir and work tree (and the git dir must really be
 * `<workspace>/.git`, not a gitfile or symlink to elsewhere), no hooks or fsmonitor, no signing,
 * fixed identity, empty environment. The tree is built in a THROW-AWAY index seeded from HEAD: it
 * carries none of the student's `assume-unchanged` / `skip-worktree` flags, so every file of the
 * working directory is read, and the student's real index is never touched (it is only brought in
 * line with the new HEAD after a successful commit). The tree that is measured against the Sandbox
 * bounds is the exact tree that is committed (`commit-tree`), and the ref moves only if HEAD is still
 * where it was read. A nested repository (a gitlink in the tree) holds none of its files, so it is
 * refused instead of delivered (an empty one fails `git add` and is refused the same way). Nothing is
 * deleted, and only the student's own ignore rules apply (`.gitignore`, `.git/info/exclude`): no
 * global or default excludes file.
 *
 * Never rejects and never exposes git output: every problem is a typed outcome.
 */
export async function commitWorkingTree(
  run: GitRun,
  options: CommitOptions = {},
): Promise<WorkingTreeCommitOutcome> {
  const workspace = options.workspace ?? WORKSPACE_PATH;
  const tempDir = options.tempDir ?? '/tmp';
  const id = randomBytes(8).toString('hex');
  const indexFile = `${tempDir}/tpi-submit-${id}.index`;
  // A HOME that is unique to this run and never created: no default config or ignore file can be
  // found under it, and every git process of the run carries it, which is what the process check
  // after a timeout looks for. The helper programs (check, cleanup) run with the plain HOME instead.
  const runHome = `${tempDir}/tpi-submit-${id}.home`;
  const runEnv = { ...FIXED_ENV, HOME: runHome };
  const indexEnv = { ...runEnv, GIT_INDEX_FILE: indexFile };
  let possiblyRunning = false;
  const exec = async (call: GitInvocation): Promise<GitRunResult> => {
    try {
      const result = await run(call);
      if (TIMED_OUT_CODES.includes(result.code)) possiblyRunning = true;
      return result;
    } catch (error) {
      possiblyRunning = true;
      throw error;
    }
  };
  const git = (...args: string[]): Promise<GitRunResult> =>
    exec(invocation(workspace, args, indexEnv));
  const helper = (program: string, args: readonly string[]): Promise<GitRunResult> =>
    run({ env: FIXED_ENV, program, args });

  /**
   * Brings the student's real index to the new HEAD (what `git reset -q` does). Quick failures (the
   * IDE holds `index.lock`) are retried with a short backoff; a timeout is not, since it already used
   * the deadline. Returns whether the index is in line.
   */
  const resyncRealIndex = async (): Promise<boolean> => {
    const delay = options.resyncDelayMs ?? DEFAULT_RESYNC_DELAY_MS;
    for (let attempt = 0; attempt < RESYNC_ATTEMPTS; attempt += 1) {
      if (attempt > 0) await new Promise((resolve) => setTimeout(resolve, delay * attempt));
      try {
        const result = await exec(invocation(workspace, ['reset', '-q'], runEnv));
        if (result.code === 0) return true;
        if (TIMED_OUT_CODES.includes(result.code)) return false;
      } catch {
        return false;
      }
    }
    return false;
  };

  /**
   * The throw-away index goes on every path. After a timeout, first check that no process of this
   * submission is left in the container (the deadline inside it should have killed them); if one is,
   * that is reported as a warning, not hidden. Only files of the throw-away index are removed: the
   * student's real `.git` is never cleaned up here, so a stale `index.lock` left by a killed `reset`
   * is only reported (`index-resync-failed`), never deleted (it could be a live lock of the IDE).
   * Never throws.
   */
  const cleanUp = async (): Promise<void> => {
    if (possiblyRunning) {
      const check = await helper(SH_BINARY, [
        '-c',
        PROCESS_CHECK_SCRIPT,
        'sh',
        `HOME=${runHome}`,
      ]).catch(() => undefined);
      if (check?.code !== 0) options.onWarning?.('process-left-behind');
    }
    await helper(RM_BINARY, ['-f', '--', indexFile, `${indexFile}.lock`]).catch(() => undefined);
  };
  try {
    // The safety net is applied when the workspace is prepared, before anything is measured: the
    // local excludes stop `git add -A` from staging untracked generated output, and the real index
    // loses any such folder an earlier sync had tracked. Best effort, never fatal (see helper).
    await prepareExclusions(run, workspace, FIXED_ENV);

    const gitDir = await git('rev-parse', '--absolute-git-dir');
    if (gitDir.code !== 0 || gitDir.stdout.trim() !== `${workspace}/.git`) return FAILED;

    const head = await git('rev-parse', '--verify', '-q', 'HEAD^{commit}');
    if (head.code !== 0 && head.code !== 1) return FAILED;
    const parent = head.code === 0 ? head.stdout.trim() : undefined;
    if (parent !== undefined && !OID.test(parent)) return FAILED;

    let currentTree = EMPTY_TREE;
    if (parent !== undefined) {
      const headTree = await git('rev-parse', '--verify', '-q', 'HEAD^{tree}');
      if (headTree.code !== 0 || !OID.test(headTree.stdout.trim())) return FAILED;
      currentTree = headTree.stdout.trim();
      // A missing index file is an empty one, so a repository without commits skips the seed.
      if ((await git('read-tree', currentTree)).code !== 0) return FAILED;
    }

    // Carry over which paths the student tracks (a file added with `git add -f` is tracked even when
    // an ignore rule matches it), but none of the index flags and none of its stale contents:
    // `update-index --add --remove` re-reads each path from disk and ignores the ignore rules.
    const tracked = await exec({
      env: runEnv,
      program: SH_BINARY,
      args: [
        '-c',
        TRACKED_PATHS_SCRIPT,
        'sh',
        indexFile,
        GIT_BINARY,
        ...invocation(workspace, [], runEnv).args,
      ],
    });
    if (tracked.code !== 0) return FAILED;

    const added = await git('add', '-A');
    if (added.code !== 0) {
      // An empty nested repository cannot be staged at all (not even as a gitlink). The message is
      // stable (git 2.39 in the image) and English (empty environment); no extra exec is needed. If
      // it ever changes, the student gets the generic failure instead.
      return /does not have a commit checked out/.test(added.stderr) ? NESTED_REPOSITORY : FAILED;
    }

    // HEAD itself (and the throw-away index seeded from it) can carry a generated folder from an
    // earlier snapshot: `git add -A` does not untrack a file that is merely ignored now. Remove it
    // from the index that is about to be committed, so the measured tree never carries generated
    // output. Re-running the helper here is idempotent on the exclude file.
    await prepareExclusions(run, workspace, indexEnv);

    const written = await git('write-tree');
    const tree = written.stdout.trim();
    if (written.code !== 0 || !OID.test(tree)) return FAILED;

    const listing = await git('ls-tree', '-r', '-l', '-z', tree);
    if (listing.code !== 0) return FAILED;
    const { files, bytes, gitlinks, largestFolders } = measure(listing.stdout);
    if (gitlinks > 0) return NESTED_REPOSITORY;
    if (tree === currentTree) {
      // A clean tree delivers what HEAD already holds; a repository with no commit delivers nothing.
      return options.captureSha === true && parent !== undefined
        ? { kind: 'clean', commitSha: parent }
        : { kind: 'clean' };
    }
    // The bound is evaluated AFTER the generated-output exclusions. When it is still exceeded, carry
    // the biggest folders so the student text can name what to clean up.
    if (listing.truncated || files > SUBMISSION_MAX_FILES || bytes > SUBMISSION_MAX_BYTES) {
      return {
        kind: 'failed',
        reason: 'too-large',
        ...(largestFolders.length > 0 ? { largestFolders } : {}),
      };
    }

    const created = await git(
      'commit-tree',
      tree,
      ...(parent === undefined ? [] : ['-p', parent]),
      '-m',
      AUTOMATIC_COMMIT_MESSAGE,
    );
    const commit = created.stdout.trim();
    if (created.code !== 0 || !OID.test(commit)) return FAILED;

    const moved = await git(
      'update-ref',
      '-m',
      AUTOMATIC_COMMIT_MESSAGE,
      'HEAD',
      commit,
      parent ?? NO_COMMIT,
    );
    if (moved.code !== 0) return FAILED;

    // Everything in the working directory is committed now. The commit stands even if the real index
    // cannot be brought to it, but then a later `git commit` would revert the work: say so.
    if (!(await resyncRealIndex())) options.onWarning?.('index-resync-failed');
    return options.captureSha === true
      ? { kind: 'committed', commitSha: commit }
      : { kind: 'committed' };
  } catch {
    return FAILED;
  } finally {
    await cleanUp();
  }
}

export interface ContainerGitRunnerOptions {
  readonly engine: { attachProcess(request: AttachRequest): Promise<AttachedProcess> };
  readonly containerId: string;
  readonly sessionId: string;
  readonly timeoutMs?: number;
  readonly maxStdoutBytes?: number;
}

/** Runs git inside the IDE container as the student (the only user that can write /workspace). */
export function createContainerGitRunner(options: ContainerGitRunnerOptions): GitRun {
  const timeoutMs = options.timeoutMs ?? 60_000;
  const cap = options.maxStdoutBytes ?? 16 * 1024 * 1024;
  // The deadline inside the container fires first, so the process tree is gone by the time the host
  // gives up on the `docker exec` client (which, alone, would leave git running under the daemon).
  // deadline + kill-after always fits in the host timeout (GNU timeout takes fractional seconds).
  const hostSeconds = timeoutMs / 1000;
  const deadlineSeconds = Math.max(0.001, hostSeconds * 0.9);
  const killAfterSeconds = Math.min(KILL_AFTER_SECONDS, hostSeconds * 0.05);
  return async (call) => {
    let stdout = '';
    let stderr = '';
    let truncated = false;
    const process = await options.engine.attachProcess({
      containerId: options.containerId,
      sessionId: options.sessionId,
      user: STUDENT_USER,
      command: containerCommand(call, deadlineSeconds, killAfterSeconds),
      onStdout: (text) => {
        if (stdout.length + text.length > cap) truncated = true;
        else stdout += text;
      },
      onStderr: (text) => {
        if (stderr.length < 4096) stderr += text;
      },
    });
    process.endInput();
    let timer: ReturnType<typeof setTimeout> | undefined;
    try {
      const exit = await Promise.race([
        process.done,
        new Promise<never>((_resolve, reject) => {
          timer = setTimeout(() => {
            process.stop();
            reject(new Error('git timed out'));
          }, timeoutMs);
        }),
      ]);
      return { code: exit.exitCode, stdout, stderr, truncated };
    } finally {
      clearTimeout(timer);
    }
  };
}
