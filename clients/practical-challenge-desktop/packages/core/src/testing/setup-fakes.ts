/**
 * Fakes for the setup sequence: scripted steps, an in-memory state store, a recording cleanup and a
 * harness that wires them to a real session state machine and a fake clock. Used by the unit tests
 * of the orchestrator and by the headless `demo:setup`. Not part of the production build.
 */
import type { SessionState } from '../session-state';
import { createSessionStateStore, type SessionStateStore } from '../session-state';
import {
  createSetupOrchestrator,
  type SetupOrchestrator,
  type SetupOrchestratorDeps,
} from '../setup/orchestrator';
import type {
  SetupCleanupPort,
  SetupContext,
  SetupRecord,
  SetupStateStorePort,
  SetupStepOptions,
  SetupStepPort,
  SetupSteps,
  SetupView,
  StepOutcome,
} from '../setup/types';
import type { StoredSession } from '../ports/secure-storage';
import {
  createFakeTime,
  exchangeResponse,
  flushPromises,
  storedSession,
  type FakeTime,
} from './fakes';

export const SETUP_SESSION_ID = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';

export type StepBehavior =
  | StepOutcome
  | ((context: SetupContext, options: SetupStepOptions) => StepOutcome | Promise<StepOutcome>);

export interface ScriptedStep extends SetupStepPort {
  /** Behaviors are consumed in order; the last one repeats. Without a script the step is `done`. */
  script(...behaviors: StepBehavior[]): ScriptedStep;
  readonly calls: SetupContext[];
  readonly options: SetupStepOptions[];
}

export function createScriptedStep(onCall?: () => void): ScriptedStep {
  let queue: StepBehavior[] = [];
  const calls: SetupContext[] = [];
  const options: SetupStepOptions[] = [];
  const step: ScriptedStep = {
    calls,
    options,
    script(...behaviors) {
      queue = behaviors;
      return step;
    },
    async run(context, stepOptions) {
      calls.push(context);
      options.push(stepOptions);
      onCall?.();
      const behavior = queue.length > 1 ? queue.shift() : queue[0];
      if (behavior === undefined) return { kind: 'done' };
      return typeof behavior === 'function' ? behavior(context, stepOptions) : behavior;
    },
  };
  return step;
}

export interface Deferred<T> {
  readonly promise: Promise<T>;
  resolve(value: T): void;
}

export function deferred<T>(): Deferred<T> {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}

/** A promise that is resolved by calling `resolve()`: for "this happened" signals. */
export function signal(): { readonly promise: Promise<unknown>; resolve(): void } {
  const gate = deferred<undefined>();
  return {
    promise: gate.promise,
    resolve: () => {
      gate.resolve(undefined);
    },
  };
}

/** A behavior that stays pending until `release` is called or the step is aborted (then it settles `failed: cancelled`). */
export function holdUntilAbort(): {
  readonly behavior: StepBehavior;
  /** Finish the step with `outcome` without an abort. */
  release(outcome: StepOutcome): void;
  readonly started: Promise<unknown>;
} {
  const gate = deferred<StepOutcome>();
  const started = signal();
  return {
    started: started.promise,
    release: (outcome) => {
      gate.resolve(outcome);
    },
    behavior: (_context, options) => {
      started.resolve();
      options.signal.onAbort(() => {
        gate.resolve({
          kind: 'failed',
          failure: { reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
        });
      });
      return gate.promise;
    },
  };
}

/** A behavior that ignores the abort: it settles only when `release` is called (a stuck adapter). */
export function stuck(): { readonly behavior: StepBehavior; release(outcome: StepOutcome): void } {
  const gate = deferred<StepOutcome>();
  return {
    behavior: () => gate.promise,
    release: (outcome) => {
      gate.resolve(outcome);
    },
  };
}

export interface MemorySetupStore extends SetupStateStorePort {
  /** Every record saved, oldest first. */
  readonly saves: SetupRecord[];
  current(): SetupRecord | undefined;
  /** Makes `save` reject, like a read-only disk. */
  failSaves: boolean;
  clears: number;
}

export function createMemorySetupStore(initial?: SetupRecord): MemorySetupStore {
  let record = initial;
  const store: MemorySetupStore = {
    saves: [],
    failSaves: false,
    clears: 0,
    current: () => record,
    load: () => Promise.resolve(record),
    save: (next) => {
      if (store.failSaves) return Promise.reject(new Error('disk is read-only'));
      store.saves.push(next);
      record = next;
      return Promise.resolve();
    },
    clear: () => {
      store.clears += 1;
      record = undefined;
      return Promise.resolve();
    },
  };
  return store;
}

export interface RecordingCleanup extends SetupCleanupPort {
  readonly calls: string[];
  /** Makes every call reject. */
  failing: boolean;
}

export function createRecordingCleanup(onCall?: (sessionId: string) => void): RecordingCleanup {
  const cleanup: RecordingCleanup = {
    calls: [],
    failing: false,
    shutdown: (sessionId) => {
      cleanup.calls.push(sessionId);
      onCall?.(sessionId);
      return cleanup.failing ? Promise.reject(new Error('docker is down')) : Promise.resolve();
    },
  };
  return cleanup;
}

/** The `stack` of the shared exchange fixture, as delivered (snake_case). */
export function fixtureStackWire(): Record<string, unknown> {
  return JSON.parse(JSON.stringify(exchangeResponse().stackWire)) as Record<string, unknown>;
}

export interface SetupHarness {
  readonly orchestrator: SetupOrchestrator;
  readonly session: SessionStateStore;
  readonly time: FakeTime;
  readonly store: MemorySetupStore;
  readonly cleanup: RecordingCleanup;
  readonly steps: {
    readonly images: ScriptedStep;
    readonly workspace: ScriptedStep;
    readonly repository: ScriptedStep;
    readonly editor: ScriptedStep;
    readonly report: ScriptedStep;
  };
  /** Order in which steps and the cleanup were reached, e.g. `images`, `cleanup`. */
  readonly order: string[];
  readonly checks: { passed: boolean };
  /** The views the orchestrator published, oldest first. */
  readonly views: SetupView[];
  readonly warnings: string[];
  /** What `paired.load()` answers. Replace to simulate a wiped or older session. */
  paired: StoredSession | undefined;
  /** Waits until the orchestrator has no run in flight. */
  settled(): Promise<void>;
  flush(): Promise<void>;
  activate(sessionId?: string): void;
}

export interface SetupHarnessOptions {
  readonly session?: SessionState;
  readonly paired?: StoredSession | undefined;
  readonly store?: MemorySetupStore;
  readonly checksPassed?: boolean;
  readonly startupReady?: () => Promise<unknown>;
  readonly time?: FakeTime;
  readonly deps?: Partial<SetupOrchestratorDeps>;
}

const activeState = (sessionId: string): SessionState => ({
  kind: 'active',
  sessionId,
  expiresAt: '2026-10-03T12:30:00.000Z',
  renewal: 'ok',
});

/** A real session state machine, a fake clock and scripted steps around a real orchestrator. */
export function createSetupHarness(options: SetupHarnessOptions = {}): SetupHarness {
  const time = options.time ?? createFakeTime();
  const session = createSessionStateStore(options.session ?? activeState(SETUP_SESSION_ID));
  const order: string[] = [];
  const mark = (name: string) => () => {
    order.push(name);
  };
  const steps = {
    images: createScriptedStep(mark('images')),
    workspace: createScriptedStep(mark('workspace')),
    repository: createScriptedStep(mark('repository')),
    editor: createScriptedStep(mark('editor')),
    report: createScriptedStep(mark('report')),
  };
  const store = options.store ?? createMemorySetupStore();
  const cleanup = createRecordingCleanup(mark('cleanup'));
  const checks = { passed: options.checksPassed ?? true };
  const warnings: string[] = [];
  const views: SetupView[] = [];
  const harness: { paired: StoredSession | undefined } = {
    paired: 'paired' in options ? options.paired : storedSession({ sessionId: SETUP_SESSION_ID }),
  };
  const orchestrator = createSetupOrchestrator({
    session,
    paired: { load: () => Promise.resolve(harness.paired) },
    checksPassed: () => checks.passed,
    ...(options.startupReady === undefined ? {} : { startupReady: options.startupReady }),
    steps: steps satisfies SetupSteps,
    cleanup,
    store,
    hashText: (text) => `hash(${text.length})`,
    now: () => time.clock.nowMs(),
    schedule: time.schedule,
    random: () => 0.5,
    onWarning: (message) => {
      warnings.push(message);
    },
    ...options.deps,
  });
  orchestrator.subscribe((view) => views.push(view));
  return {
    orchestrator,
    session,
    time,
    store,
    cleanup,
    steps,
    order,
    checks,
    views,
    warnings,
    get paired() {
      return harness.paired;
    },
    set paired(value) {
      harness.paired = value;
    },
    settled: () => orchestrator.whenSettled(),
    flush: flushPromises,
    activate: (sessionId = SETUP_SESSION_ID) => {
      session.set(activeState(sessionId));
    },
  };
}
