import type { PinnedImage } from '@tpi/contracts';
import type { CancellationToken } from '../cancellation';
import type { ProvisionFailure } from '../repository-provisioning';
import type { ContainerEnginePort } from './container-engine';

/**
 * Repository provisioning port: the one integration point between the setup sequence and whoever
 * puts the attempt's Git repository into the workspace volume (the Git owner's adapter, or the
 * fixture mock of this repository). Design section 6 of `environment-setup`; this file is meant to be
 * read on its own.
 *
 * Purpose: make the repository of this attempt (`repo.url`, `repo.branch`) present in the attempt's
 * workspace volume, idempotently, never touching existing work, reporting progress and failure with
 * typed reasons. "Present" means a working tree of the attempt's repository checked out on
 * `repo.branch`, ready for the student, with whatever local configuration the adapter needs for later
 * Git operations. The orchestrator never inspects that configuration.
 *
 * Where the adapter runs (host, one-shot container, inside the IDE) is its own concern, within A4
 * and A8. This port exposes no Docker detail beyond `ProvisioningContext`: an adapter that needs
 * more asks for a port change, not a side channel.
 *
 * Every adapter MUST pass the shared conformance suite
 * (`packages/core/src/testing/repository-provisioner.contract.ts`,
 * `describeRepositoryProvisionerContract`).
 *
 * Serves: DSK-018 (the port), DSK-005 (the step it belongs to), DSK-012 (resume after a crash),
 * DSK-017 (the attempt workspace), IDE-015 (token boundary), IDE-018 (workspace mount flags),
 * IDE-019 (backoff of retryable failures).
 */
export interface RepositoryProvisioner {
  /** Stable identifier for logs and the setup notice, e.g. `fixture-mock` or `git-proxy`. */
  readonly kind: string;
  /** Images the adapter will run, so setup pulls and verifies them before calling (may be empty). */
  requiredImages(): readonly PinnedImage[];
  /**
   * Resolves for every EXPECTED outcome, failures included (`kind: 'failed'` with one reason of the
   * closed taxonomy): it never rejects for them. It MAY reject only for a programming error; the
   * orchestrator maps a rejection to `internal`.
   *
   * ### Preconditions the orchestrator guarantees (P1 to P8)
   *
   * - **P1** The session is `active` and the requirement checks passed (re-checked in the main
   *   process, never trusting the renderer).
   * - **P2** `repo.url` is `https` (or `http` to a loopback backend in an unpackaged build), has no
   *   userinfo, query or fragment, and has the scheme, host and port of `API_GATEWAY_URL`.
   *   `repo.branch` is a valid branch name (`git check-ref-format --branch` rules) and does not start
   *   with `-`, and uses only `[A-Za-z0-9._/-]`. Reject raw or encoded dot path segments
   *   (`..`, `%2e%2e`), encoded separators and nested encodings. The adapter restricts paths to
   *   backend Git endpoints and sets `http.followRedirects=false`: never send a token to a redirect.
   * - **P3** The images of `requiredImages()` and the IDE image are present and verified by digest.
   * - **P4** The workspace volumes exist with the labels `tpi.role=workspace` and `tpi.attempt`, and
   *   NO container mounts them (the IDE is not running; containers of other app sessions on the same
   *   attempt were removed). Nothing else writes to the volume while a call is in progress.
   * - **P5** The session networks and the IDE egress proxy are up (`context.ideEgress` is set),
   *   unless the egress policy for the backend is empty, in which case setup has already failed.
   * - **P6** `credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS)` resolved once before the call (at
   *   least 10 minutes of validity).
   * - **P7** Single flight: no other `provision` call for the same attempt key is in progress in
   *   this app.
   * - **P8** The call is bounded: `signal` aborts after 15 minutes (`PROVISION_CALL_TIMEOUT_MS`,
   *   configurable) or on cancel, logout, session end or app quit.
   *
   * ### Obligations of every adapter (A1 to A11)
   *
   * - **A1 Never touch existing work.** If the workspace already holds the attempt's repository,
   *   answer `already-present` without modifying the working tree, the index, local branches,
   *   stashes or untracked files. It MAY update repository metadata needed for later Git operations
   *   (for example a remote URL that embeds the session) and MAY fetch remote-tracking refs.
   * - **A2 Never delete what it cannot prove it created.** Unknown content, a repository of another
   *   attempt, or a different checked-out graded branch is `workspace-conflict`; nothing is removed.
   * - **A3 Idempotent and resumable.** Any number of calls, interrupted at any point (abort, kill,
   *   power loss), converge to `provisioned` or `already-present` on a later call, or to
   *   `workspace-conflict` when A2 forbids recovery. Evidence for recovery must not rely only on
   *   files a student could have created.
   * - **A4 Secrets.** The token is obtained through `credentials.token()` at the moment of use. It
   *   MUST be sent only as a Bearer authorization credential and MUST NOT appear in an argument vector (host or container), in an environment variable of any
   *   process the student can list or inherit (the IDE container, the student shell, `docker inspect`
   *   of a long-lived container), in a file in the workspace or in the student's home, or in logs,
   *   `detail` or progress. A short-lived, force-removed one-shot container MAY receive it as a
   *   secret environment variable (`ContainerSpec.secretEnv`, the accepted host boundary of IDE-015).
   * - **A5 Labels and cleanup.** Every container, network or temporary volume it creates carries
   *   `tpi.session=<sessionId>`, `tpi.attempt=<attemptKey>` and `tpi.role=repository-provisioner`
   *   (`repositoryProvisionerLabels`), and is removed before `provision` settles, success or
   *   failure. Session cleanup removes anything left after a crash.
   * - **A6 Cancellation.** On `signal` abort it stops work within 10 seconds
   *   (`PROVISION_ABORT_DEADLINE_MS`), removes what A5 covers, and resolves `failed` with reason
   *   `cancelled`.
   * - **A7 Ownership.** Files in the workspace are owned by `1000:1000` (`WorkspaceRef.owner`).
   *   Workspace mounts are `nosuid,nodev` (the engine guard enforces it, IDE-018).
   * - **A8 Network.** It reaches nothing but the backend origin; it uses the IDE egress path or an
   *   equivalent allowlist. It never contacts GitHub or any host the student could choose.
   * - **A9 Progress.** `onProgress` is called at most 4 times per second
   *   (`PROVISION_PROGRESS_MAX_PER_SECOND`), `percent` never decreases; no URL, path or secret in it.
   * - **A10 Classification.** Every failure maps to exactly one reason of the taxonomy
   *   (`PROVISION_FAILURE_REASONS`) with the `retryable` flag of `PROVISION_FAILURE_INFO` (build it
   *   with `provisionFailure`); `detail` is a short sanitized English string for the log only (it is
   *   never shown to the student).
   * - **A11 Repo-local configuration is hostile.** The student can write `.git/config` of the
   *   workspace (hooks, `core.fsmonitor`, `credential.helper`, `core.sshCommand`, includes). Before
   *   ANY git command that runs with a token in its environment, neutralize it: override
   *   `core.hooksPath`, `core.fsmonitor`, `credential.helper` and `core.sshCommand` on the command
   *   line (`git -c ...`), clear `GIT_CONFIG_*`/`GIT_SSH*` inherited values and set the system and
   *   global configuration off; or run against a git directory OUTSIDE the workspace (`--git-dir`
   *   in the adapter's own storage). The shared suite fails an adapter that runs git on a poisoned
   *   workspace without that.
   *
   * ### What the orchestrator does after the call
   *
   * `provisioned` / `already-present`: records `provisionedAt`, moves on, never calls again in this
   * run. `failed` and retryable: retries inside the step (IDE-019), re-establishing P6 before each
   * attempt. `failed` and not retryable: fails the step (or cancels) and runs the cleanup order of
   * design section 2.5. No settle within 10 seconds after an abort: logs it, proceeds with session
   * cleanup (the A5 labels make that safe) and reports `internal`.
   */
  provision(request: ProvisionRequest, options: ProvisionOptions): Promise<ProvisionOutcome>;
}

export interface ProvisionRequest {
  /** Paired session id; label every container `tpi.session=<sessionId>`. */
  readonly sessionId: string;
  /** `a-<attemptId>` or `s-<sessionId>`; label every container `tpi.attempt=<attemptKey>`. */
  readonly attemptKey: string;
  /**
   * Validated by the orchestrator (P2). The URL embeds the session, so it can change per pairing.
   * `authorLogin`/`authorEmail` are the optional identity delivered at pairing; when present the
   * adapter writes them into the workspace Git config (never derived by the adapter).
   */
  readonly repo: {
    readonly url: string;
    readonly branch: string;
    readonly authorLogin?: string | undefined;
    readonly authorEmail?: string | undefined;
  };
  readonly workspace: WorkspaceRef;
  /** In-memory accessor, never a string: nothing in a request can leak the token (A4). */
  readonly credentials: SessionTokenAccessor;
  readonly context: ProvisioningContext;
}

export interface WorkspaceRef {
  /** `tpi-ws-<attemptKey>`: an overlay volume mounted `nosuid,nodev`. */
  readonly volume: string;
  /** Where the IDE and the toolchains see it. */
  readonly mountPath: '/workspace';
  /** Files must be owned by the student user (A7). */
  readonly owner: { readonly uid: 1000; readonly gid: 1000 };
}

/**
 * The current session token, on demand. (`SessionCredentials` of the design; renamed here because
 * the session API port already exports a type of that name, `{ sessionId, token }`.)
 */
export interface SessionTokenAccessor {
  /**
   * The current session token, renewed first when it expires within `minValidityMs`. Rejects with
   * `SessionEndedError` once the session is no longer `active`. Call it per use; never cache it, and
   * never put the result anywhere P4/A4 forbid.
   */
  token(minValidityMs: number): Promise<string>;
}

export interface ProvisioningContext {
  /** The same guarded engine the app uses (labels, mount rules): never a raw Docker client. */
  readonly engine: ContainerEnginePort;
  /** Verified IDE image (has git, tar, base64 and the student user). */
  readonly ideImage: PinnedImage;
  /** The IDE's only exit: its network and its allowlist proxy (P5). */
  readonly ideEgress?: { readonly network: string; readonly proxyUrl: string };
  /** `scheme://host:port` of `API_GATEWAY_URL`. */
  readonly backendOrigin: string;
  /** The app is a packaged build (the fixture mock refuses to run in one). */
  readonly packaged: boolean;
}

export interface ProvisionOptions {
  /**
   * Cancellation handle (A6). `@tpi/core` is platform-free and has no `AbortSignal`; this is the
   * same primitive `ContainerEnginePort.pullByDigest` takes. It has the same semantics: `aborted`,
   * and `onAbort` that fires once (immediately when already aborted).
   */
  readonly signal: CancellationToken;
  /** At most 4 calls per second, `percent` monotonic, nothing but the phase and a number (A9). */
  readonly onProgress: (progress: ProvisionProgress) => void;
}

export type ProvisionProgress =
  | { readonly phase: 'connecting' }
  /** `percent` is 0..100 and never decreases. */
  | { readonly phase: 'transferring'; readonly percent?: number }
  | { readonly phase: 'finalizing' };

export type ProvisionOutcome =
  /** The repository was put into an empty workspace; `headCommit` is the checked-out commit. */
  | { readonly kind: 'provisioned'; readonly headCommit?: string }
  /** The workspace already held the attempt's repository and was left as it was (A1). */
  | { readonly kind: 'already-present'; readonly headCommit?: string }
  | ProvisionFailure;
