import {
  createCancellationToken,
  estimatedImageSizeBytes,
  type CancellationToken,
  type ImageProgress,
  type ImageProvisionerPort,
  type ImageRole,
  type ProvisionOptions,
  type ProvisionOutcome,
} from '@tpi/core';
import type { RunEvent } from '@tpi/contracts';
import type { IdeController, IdeLaunchResult, IdePrepareResult } from '../ide-controller';
import type { TutorialCleaner } from './tutorial-cleanup';
import {
  isTutorialAttemptKey,
  isTutorialSessionId,
  isTutorialWorkspaceVolume,
  type TutorialIds,
} from './tutorial-ids';
import { buildTutorialPlan, type TutorialPlan, type TutorialPlanInput } from './tutorial-plan';
import { ToolchainCatalogError, type ToolchainCatalogResult } from './toolchain-catalog';
import { buildTutorialStack } from './tutorial-stack';
import type {
  TutorialOutcomeSummary,
  TutorialReviewPlan,
  TutorialView,
} from '../../shared/tutorial';

/**
 * The local controller of the "prepare my equipment" tutorial. A state machine with every effect
 * injected: no Electron, no telemetry, no tutor, no session token, no backend call.
 *
 * Exclusion with a real assessment session is the central rule. `open` and `accept` only proceed
 * while the session is `unpaired`; while it is not, the tutorial dismantles what it created (only
 * its own session id, and the IDE only when it launched it) and then goes quiet.
 */

export type TutorialSessionKind = 'unpaired' | 'pairing' | 'blocked' | 'active' | 'lost';

export interface TutorialSessionPort {
  /** Resolves once the saved session, if any, has been read back at start-up. */
  restored(): Promise<void>;
  kind(): TutorialSessionKind;
}

export interface TutorialSampleArgs {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly workspaceVolume: string;
  readonly signal: CancellationToken;
  readonly onProgress: ProvisionOptions['onProgress'];
}

export interface TutorialControllerDeps {
  readonly session: TutorialSessionPort;
  readonly catalog: () => Promise<ToolchainCatalogResult>;
  readonly lock: TutorialPlanInput['lock'];
  readonly imageProvisioner: ImageProvisionerPort;
  readonly ide: Pick<IdeController, 'prepare' | 'launch' | 'close'>;
  /** Closes over the real context; the controller never sees contexts. */
  readonly provisionSample: (args: TutorialSampleArgs) => Promise<ProvisionOutcome>;
  readonly cleaner: TutorialCleaner;
  readonly newIds: () => TutorialIds;
  readonly publish: (view: TutorialView) => void;
  /** A line for the developer log; never shown to the student. */
  readonly log: (message: string) => void;
  /** Quits the app (`app.quit()`); the controller only asks for it from the finished screen. */
  readonly quit: () => void;
}

export interface TutorialController {
  view(): TutorialView;
  open(): Promise<void>;
  setIncludeNodeAndCsharp(include: boolean): Promise<void>;
  accept(): Promise<void>;
  cancel(): Promise<void>;
  finishEditor(): Promise<void>;
  /** Tries again to close the IDE and remove what a failed cleanup left behind. */
  retryCleanup(): Promise<void>;
  leave(): Promise<void>;
  /** Quits the app; only from the finished screen, where the cleanup is already done. */
  quit(): Promise<void>;
  /** A run event of the tutorial's own runtime: ticks the checklist when the sample's tests pass. */
  onRunEvent(event: RunEvent): void;
  onSessionChanged(): Promise<void>;
  /** Resolves once no tutorial work is in progress (downloads, preparing, teardown). */
  whenIdle(): Promise<void>;
  /**
   * Like `whenIdle`, but also holds while a failed cleanup is pending: it retries the cleanup and
   * resolves only once the tutorial IDE and its resources are gone (or the student leaves).
   */
  whenReadyForSession(): Promise<void>;
  recover(): Promise<void>;
}

/** Failures the student may retry. Anything else asks for a change outside the tutorial. */
const RETRYABLE_FAILURES: ReadonlySet<string> = new Set([
  'network',
  'pull-timeout',
  'registry-unavailable',
  'daemon-unavailable',
  'disk-full',
  'timeout',
  'unavailable',
  'ide-prepare-failed',
  'ide-launch-failed',
]);

type Outcome =
  | { readonly kind: 'completed' }
  /** The images are down but Java is not declared: there is no editor to open. */
  | { readonly kind: 'images-only' }
  | { readonly kind: 'stopped' }
  | { readonly kind: 'failed'; readonly reason: string; readonly retry: boolean };

const COMPLETED: Outcome = { kind: 'completed' };
const IMAGES_ONLY: Outcome = { kind: 'images-only' };
const STOPPED: Outcome = { kind: 'stopped' };
const failedWith = (reason: string): Outcome => ({
  kind: 'failed',
  reason,
  retry: RETRYABLE_FAILURES.has(reason),
});

interface DownloadProgress {
  readonly done: number;
  readonly total: number;
  readonly current?: ImageRole;
}

/** One run of the tutorial, from the download to the moment its resources are gone. */
interface Flight {
  readonly ids: TutorialIds;
  readonly token: CancellationToken;
  readonly plan: TutorialPlan;
  /** Absent when the backend does not declare Java: the images are downloaded and nothing is run. */
  readonly javaImageRef: string | undefined;
  /** The sample's tests passed in this tutorial IDE (a TEST run of this flight, exit code 0). */
  testsPassed: boolean;
  /** Runs started in this flight; only their end can tick the checklist. */
  readonly testRuns: Set<string>;
  /** `running` until the IDE is up; `editor` while the student works; `closing` once torn down. */
  phase: 'running' | 'editor' | 'closing';
  /** Set just before this tutorial calls `ide.launch`; only then may it close the IDE. */
  ownsIde: boolean;
  cancelling: boolean;
  reason?: 'cancel' | 'session';
  progress: DownloadProgress;
  running?: Promise<void>;
  closing?: Promise<void>;
}

interface ReviewState {
  readonly catalog: ToolchainCatalogResult;
  readonly include: boolean;
  readonly plan: TutorialPlan;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

const progressOf = (progress: ImageProgress): DownloadProgress =>
  progress.current === undefined
    ? { done: progress.done, total: progress.total }
    : { done: progress.done, total: progress.total, current: progress.current };

function downloadingView(flight: Flight): TutorialView {
  const { done, total, current } = flight.progress;
  return {
    kind: 'downloading',
    done,
    total,
    cancelling: flight.cancelling,
    ...(current === undefined ? {} : { current }),
  };
}

function reviewPlanView(
  plan: TutorialPlan,
  catalog: ToolchainCatalogResult,
  include: boolean,
): TutorialReviewPlan {
  // The toolchain images were added in the order of `plan.families`: the n-th one is the n-th family.
  let toolchains = 0;
  return {
    images: plan.images.map((image) => {
      const family = image.role === 'toolchain' ? plan.families[toolchains++] : undefined;
      return {
        role: image.role,
        ...(family === undefined ? {} : { family }),
        sizeBytes: estimatedImageSizeBytes(image),
      };
    }),
    totalBytes: plan.totalBytes,
    omitted: [...plan.omitted],
    includeNodeAndCsharp: include,
    javaAvailable: plan.javaAvailable,
  };
}

function javaImageOf(catalog: ToolchainCatalogResult): string | undefined {
  const java = catalog.entries.java;
  return java.status === 'ready' ? java.imageRef : undefined;
}

const sessionUnavailable = (): TutorialView => ({ kind: 'unavailable', reason: 'session' });

export function createTutorialController(deps: TutorialControllerDeps): TutorialController {
  let view: TutorialView = { kind: 'idle' };
  let review: ReviewState | undefined;
  let flight: Flight | undefined;
  /** True while `open`, `accept` or `recover` are between their first step and their hand-off. */
  let busy = false;
  const pending = new Set<Promise<void>>();

  function note(message: string): void {
    try {
      deps.log(message);
    } catch {
      // Logging is best effort.
    }
  }

  function show(next: TutorialView): void {
    view = next;
    try {
      deps.publish(next);
    } catch (error) {
      note(`tutorial view could not be published: ${messageOf(error)}`);
    }
  }

  function track<T>(work: Promise<T>): Promise<T> {
    const settled = work.then(
      () => undefined,
      () => undefined,
    );
    pending.add(settled);
    void settled.then(() => {
      pending.delete(settled);
    });
    return work;
  }

  /** Synchronous, so an abort is visible to the next check at once. */
  const sessionAllows = (): boolean => deps.session.kind() === 'unpaired';

  async function sessionReady(): Promise<boolean> {
    const restored = await deps.session.restored().then(
      () => true,
      () => false,
    );
    return restored && sessionAllows();
  }

  async function recoverLeftovers(): Promise<void> {
    try {
      const report = await deps.cleaner.recoverLeftovers();
      if (report.failures.length > 0) {
        note(`tutorial recovery left ${report.failures.length} failure(s) behind`);
      }
    } catch (error) {
      note(`tutorial recovery failed: ${messageOf(error)}`);
    }
  }

  /** True when nothing of the session is left behind. */
  async function cleanSession(sessionId: string): Promise<boolean> {
    try {
      const report = await deps.cleaner.cleanup(sessionId);
      if (report.failures.length > 0) {
        note(`tutorial cleanup of ${sessionId} left ${report.failures.length} failure(s)`);
        return false;
      }
      return true;
    } catch (error) {
      note(`tutorial cleanup of ${sessionId} failed: ${messageOf(error)}`);
      return false;
    }
  }

  /** Closes the tutorial's own IDE; true when it closed cleanly. */
  async function closeIde(): Promise<boolean> {
    try {
      const status = await deps.ide.close();
      if (status.state === 'error') {
        note('tutorial: the IDE did not close cleanly');
        return false;
      }
      return true;
    } catch (error) {
      note(`tutorial: closing the IDE failed: ${messageOf(error)}`);
      return false;
    }
  }

  /** Puts the review screen up, or the plan's failure, for the given catalog and checkbox. */
  function presentReview(catalog: ToolchainCatalogResult, include: boolean): void {
    const built = buildTutorialPlan({
      lock: deps.lock,
      catalog: catalog.entries,
      includeNodeAndCsharp: include,
    });
    if (!built.ok) {
      review = undefined;
      show({ kind: 'failed', reason: built.reason, retry: false });
      return;
    }
    review = { catalog, include, plan: built };
    show({ kind: 'review', plan: reviewPlanView(built, catalog, include) });
  }

  async function runRecover(): Promise<void> {
    busy = true;
    try {
      await recoverLeftovers();
    } finally {
      busy = false;
    }
  }

  async function runOpen(): Promise<void> {
    busy = true;
    review = undefined;
    // The startup recovery below sweeps whatever an earlier cleanup left behind.
    clearPendingCleanup();
    show({ kind: 'unavailable', reason: 'restoring' });
    try {
      if (!(await sessionReady())) {
        show(sessionUnavailable());
        return;
      }
      await recoverLeftovers();
      if (!sessionAllows()) {
        show(sessionUnavailable());
        return;
      }
      let catalog: ToolchainCatalogResult;
      try {
        catalog = await deps.catalog();
      } catch (error) {
        const code = error instanceof ToolchainCatalogError ? ` (${error.code})` : '';
        note(`tutorial could not read the toolchain catalog${code}: ${messageOf(error)}`);
        show({ kind: 'failed', reason: 'catalog-unavailable', retry: true });
        return;
      }
      if (!sessionAllows()) {
        show(sessionUnavailable());
        return;
      }
      presentReview(catalog, true);
    } finally {
      busy = false;
    }
  }

  /** The steps of one run. Each stage re-checks the session and the abort token before it goes on. */
  async function execute(current: Flight): Promise<Outcome> {
    const { ids, token, plan } = current;
    /** False once the run must stop: an abort happened, or the session is no longer unpaired. */
    const usable = (): boolean => {
      if (token.aborted) return false;
      if (!sessionAllows()) {
        current.reason = 'session';
        token.abort();
        return false;
      }
      return true;
    };

    try {
      show(downloadingView(current));
      const downloaded = await deps.imageProvisioner.ensure(plan.images, {
        signal: token,
        onProgress: (progress) => {
          current.progress = progressOf(progress);
          if (!token.aborted) show(downloadingView(current));
        },
      });
      if (!usable()) return STOPPED;
      if (downloaded.kind === 'failed') return failedWith(downloaded.failure.reason);
      // Without Java there is no hello-world to run: the images are all this run can leave.
      if (current.javaImageRef === undefined) return IMAGES_ONLY;

      const stack = buildTutorialStack(current.javaImageRef);
      show({ kind: 'preparing', step: 'workspace' });
      // `deps.ide` is the tutorial's private IDE controller (never the real session's), so what it
      // prepares is ours to close even when the run stops before the launch.
      current.ownsIde = true;
      const prepared: IdePrepareResult = await deps.ide.prepare({
        sessionId: ids.sessionId,
        attemptKey: ids.attemptKey,
        stack,
      });
      if (!usable()) return STOPPED;
      if (prepared.workspace === undefined) {
        note(`tutorial: the workspace could not be prepared: ${messageOf(prepared.error)}`);
        return failedWith('ide-prepare-failed');
      }

      show({ kind: 'preparing', step: 'sample' });
      const sample = await deps.provisionSample({
        sessionId: ids.sessionId,
        attemptKey: ids.attemptKey,
        workspaceVolume: ids.workspaceVolume,
        signal: token,
        onProgress: () => undefined,
      });
      if (!usable()) return STOPPED;
      if (sample.kind === 'failed') return failedWith(sample.reason);

      // The dependency prefetch runs inside the IDE when it opens; IdeStartStep reports no such step.
      show({ kind: 'preparing', step: 'editor' });
      const launched: IdeLaunchResult = await deps.ide.launch({
        sessionId: ids.sessionId,
        attemptKey: ids.attemptKey,
        stack,
      });
      if (!usable()) return STOPPED;
      if (launched.status.state !== 'running') {
        note(
          `tutorial: the editor did not start: ${JSON.stringify(launched.status)} ${messageOf(launched.error)}`,
        );
        return failedWith('ide-launch-failed');
      }
      return COMPLETED;
    } catch (error) {
      if (!usable()) return STOPPED;
      note(`tutorial stopped on an unexpected error: ${messageOf(error)}`);
      return { kind: 'failed', reason: 'internal', retry: false };
    }
  }

  function summaryOf(current: Flight): TutorialOutcomeSummary {
    return {
      families: [...current.plan.families],
      omitted: [...current.plan.omitted],
      javaAvailable: current.plan.javaAvailable,
      testsVerified: current.testsPassed,
    };
  }

  function terminalOf(current: Flight, outcome: Outcome): TutorialView {
    if (current.reason === 'session') return sessionUnavailable();
    if (current.reason === 'cancel') return { kind: 'idle' };
    if (outcome.kind === 'failed') {
      return { kind: 'failed', reason: outcome.reason, retry: outcome.retry };
    }
    if (outcome.kind === 'images-only') return { kind: 'finished', ...summaryOf(current) };
    return { kind: 'idle' };
  }

  /** What is left to clean after a failed closing, and what to show once it is clean. */
  let pendingCleanup: { sessionId: string; ownsIde: boolean; next: TutorialView } | undefined;
  /** Callers of `whenReadyForSession` parked until no cleanup is pending. */
  const cleanupWaiters: Array<() => void> = [];

  const cleanupIsPending = (): boolean => pendingCleanup !== undefined;

  function clearPendingCleanup(): void {
    pendingCleanup = undefined;
    for (const wake of cleanupWaiters.splice(0)) wake();
  }

  const cleanupPendingView = (next: TutorialView, current: Flight | undefined): TutorialView =>
    next.kind === 'finished' && current !== undefined
      ? { kind: 'cleanup-pending', summary: summaryOf(current) }
      : { kind: 'cleanup-pending' };

  /**
   * Closes the IDE only when this tutorial launched it, removes this session's resources, then
   * publishes the terminal view. Never calls `ide.close` for an IDE it did not start. When the IDE
   * does not close or the cleanup leaves something behind, the terminal view is NOT shown: the
   * student sees "cleanup pending", with a retry, instead of a success that is not one.
   */
  function dismantle(current: Flight, terminal: () => TutorialView): Promise<void> {
    current.phase = 'closing';
    const closing = (async (): Promise<void> => {
      show({ kind: 'cleaning' });
      const ideClosed = current.ownsIde ? await closeIde() : true;
      const clean = await cleanSession(current.ids.sessionId);
      if (flight === current) flight = undefined;
      const next = terminal();
      if (ideClosed && clean) {
        clearPendingCleanup();
        show(next);
        return;
      }
      pendingCleanup = { sessionId: current.ids.sessionId, ownsIde: !ideClosed, next };
      show(cleanupPendingView(next, current));
    })();
    current.closing = closing;
    return closing;
  }

  async function finalize(current: Flight, outcome: Outcome): Promise<void> {
    if (outcome.kind === 'completed' && !current.token.aborted) {
      current.phase = 'editor';
      show({ kind: 'editor', testsPassed: current.testsPassed });
      return;
    }
    await dismantle(current, () => terminalOf(current, outcome));
  }

  async function run(current: Flight): Promise<void> {
    const outcome = await execute(current);
    await finalize(current, outcome);
  }

  /** Stops a run. A run in progress is torn down by its own `finalize`; an open IDE here. */
  function abortFlight(current: Flight, reason: 'cancel' | 'session'): Promise<void> {
    if (reason === 'session') current.reason = 'session';
    else current.reason ??= 'cancel';
    if (current.phase === 'closing') return current.closing ?? Promise.resolve();
    current.token.abort();
    if (current.phase === 'editor') {
      return dismantle(current, () => terminalOf(current, STOPPED));
    }
    return current.running ?? Promise.resolve();
  }

  async function runAccept(reviewed: ReviewState): Promise<void> {
    busy = true;
    review = undefined;
    show({ kind: 'unavailable', reason: 'restoring' });
    try {
      if (!(await sessionReady())) {
        show(sessionUnavailable());
        return;
      }
      const javaImageRef = javaImageOf(reviewed.catalog);
      let ids: TutorialIds;
      try {
        ids = deps.newIds();
      } catch (error) {
        note(`tutorial could not create its ids: ${messageOf(error)}`);
        show({ kind: 'failed', reason: 'internal', retry: false });
        return;
      }
      // A foreign id never reaches a port or the cleaner.
      if (
        !isTutorialSessionId(ids.sessionId) ||
        !isTutorialAttemptKey(ids.attemptKey) ||
        !isTutorialWorkspaceVolume(ids.workspaceVolume)
      ) {
        note('tutorial refused ids that are not its own');
        show({ kind: 'failed', reason: 'internal', retry: false });
        return;
      }

      const distinct = new Set(reviewed.plan.images.map((image) => image.reference)).size;
      const current: Flight = {
        ids,
        token: createCancellationToken(),
        plan: reviewed.plan,
        javaImageRef,
        testsPassed: false,
        testRuns: new Set<string>(),
        phase: 'running',
        ownsIde: false,
        cancelling: false,
        progress: { done: 0, total: distinct },
      };
      flight = current;
      busy = false;
      current.running = run(current);
      await current.running;
    } finally {
      busy = false;
    }
  }

  return {
    view: () => view,

    open() {
      if (busy || flight !== undefined) return Promise.resolve();
      return track(runOpen());
    },

    setIncludeNodeAndCsharp(include) {
      if (view.kind !== 'review' || review === undefined) return Promise.resolve();
      presentReview(review.catalog, include);
      return Promise.resolve();
    },

    accept() {
      const reviewed = review;
      if (busy || flight !== undefined || view.kind !== 'review' || reviewed === undefined) {
        return Promise.resolve();
      }
      return track(runAccept(reviewed));
    },

    cancel() {
      const current = flight;
      if (current === undefined || current.phase !== 'running') return Promise.resolve();
      if (view.kind !== 'downloading' && view.kind !== 'preparing') return Promise.resolve();
      current.cancelling = true;
      if (view.kind === 'downloading') show(downloadingView(current));
      return track(abortFlight(current, 'cancel'));
    },

    finishEditor() {
      const current = flight;
      if (current === undefined || current.phase !== 'editor') return Promise.resolve();
      const finished: TutorialView = { kind: 'finished', ...summaryOf(current) };
      return track(dismantle(current, () => finished));
    },

    retryCleanup() {
      const pending = pendingCleanup;
      if (
        busy ||
        flight !== undefined ||
        view.kind !== 'cleanup-pending' ||
        pending === undefined
      ) {
        return Promise.resolve();
      }
      const summary = view.summary;
      return track(
        (async (): Promise<void> => {
          busy = true;
          try {
            show({ kind: 'cleaning' });
            const ideClosed = pending.ownsIde ? await closeIde() : true;
            const clean = await cleanSession(pending.sessionId);
            if (ideClosed && clean) {
              clearPendingCleanup();
              show(pending.next);
              return;
            }
            pendingCleanup = { ...pending, ownsIde: !ideClosed };
            show(
              summary === undefined
                ? { kind: 'cleanup-pending' }
                : { kind: 'cleanup-pending', summary },
            );
          } finally {
            busy = false;
          }
        })(),
      );
    },

    quit() {
      if (view.kind === 'finished') deps.quit();
      return Promise.resolve();
    },

    onRunEvent(event) {
      const current = flight;
      if (current === undefined || current.phase !== 'editor') return;
      if (event.type === 'RUN_STARTED') {
        if (event.payload.kind === 'TEST') current.testRuns.add(event.payload.runId);
        return;
      }
      if (event.type !== 'RUN_FINISHED') return;
      const { payload } = event;
      if (
        payload.kind !== 'TEST' ||
        payload.exitCode !== 0 ||
        payload.terminatedBy !== 'EXIT' ||
        !current.testRuns.has(payload.runId) ||
        current.testsPassed
      ) {
        return;
      }
      current.testsPassed = true;
      show({ kind: 'editor', testsPassed: true });
    },

    leave() {
      if (busy || flight !== undefined) return Promise.resolve();
      if (view.kind === 'cleanup-pending' && pendingCleanup?.ownsIde === true) {
        // The tutorial IDE is still open: leaving would let a real session start beside it. Try to
        // close it first and leave only once it is closed; otherwise the student stays on this screen.
        return track(
          (async (): Promise<void> => {
            busy = true;
            try {
              if (!(await closeIde())) return;
              review = undefined;
              clearPendingCleanup();
              show({ kind: 'idle' });
            } finally {
              busy = false;
            }
          })(),
        );
      }
      if (
        view.kind === 'review' ||
        view.kind === 'finished' ||
        view.kind === 'cleanup-pending' ||
        view.kind === 'failed' ||
        view.kind === 'unavailable'
      ) {
        review = undefined;
        clearPendingCleanup();
        show({ kind: 'idle' });
      }
      return Promise.resolve();
    },

    onSessionChanged() {
      if (sessionAllows()) return Promise.resolve();
      if (flight !== undefined) return track(abortFlight(flight, 'session'));
      if (view.kind === 'review') {
        review = undefined;
        show(sessionUnavailable());
      }
      return Promise.resolve();
    },

    async whenIdle() {
      while (pending.size > 0) await Promise.all([...pending]);
    },

    async whenReadyForSession() {
      for (;;) {
        await this.whenIdle();
        if (!cleanupIsPending()) return;
        await this.retryCleanup();
        await this.whenIdle();
        if (!cleanupIsPending()) return;
        await new Promise<void>((resolve) => {
          cleanupWaiters.push(resolve);
        });
      }
    },

    recover() {
      if (busy || flight !== undefined) return Promise.resolve();
      return track(runRecover());
    },
  };
}
