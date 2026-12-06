/**
 * Runtime supervision policy (DSK-015, DSK-024). Pure: it decides, the caller probes and acts. The
 * clock and the randomness are injected so every rule can be tested with a fake clock.
 *
 * The caller reports each probe result with `report(component, healthy)` and gets a decision back:
 * whether to restart the component now, whether this is the first failure of an outage (the moment to
 * emit `ENV_DEGRADED`, once per outage), whether the restart budget just ran out, and whether an
 * outage just ended. Nothing in here touches Docker.
 */

export const SUPERVISED_COMPONENTS = [
  'engine',
  'ide',
  'editor',
  'editor-gateway',
  'ide-proxy',
  'toolchain-proxy',
] as const;

export type SupervisedComponent = (typeof SUPERVISED_COMPONENTS)[number];

/**
 * `healthy`; `degraded`: down, nothing is being done (the engine, which the app can only wait for, or
 * a restart that is waiting for its backoff); `recovering`: a restart was issued; `failed`: the
 * budget ran out and automatic attempts stopped until a reset.
 */
export type ComponentPhase = 'healthy' | 'degraded' | 'recovering' | 'failed';

/** Components that are recovered by the same action share one budget. */
export type BudgetGroup = 'ide' | 'toolchain-proxy';

export interface RestartBudget {
  readonly maxRestarts: number;
  readonly windowMs: number;
}

export interface SupervisionSettings {
  /** Probes after a resume are not counted for this long (the engine VM wakes up). */
  readonly graceMs: number;
  /** First backoff cap; it doubles per attempt of an outage. */
  readonly backoffBaseMs: number;
  readonly backoffMaxMs: number;
  readonly budgets: Readonly<Record<BudgetGroup, RestartBudget>>;
}

const MINUTE_MS = 60_000;

export const DEFAULT_SUPERVISION: SupervisionSettings = {
  graceMs: 30_000,
  backoffBaseMs: 1_000,
  backoffMaxMs: 60_000,
  budgets: {
    // The IDE, its editor, its gateway and its proxy are all recovered by recreating the IDE: one
    // budget for the four, so a flapping part cannot restart the IDE more often than this.
    ide: { maxRestarts: 3, windowMs: 10 * MINUTE_MS },
    'toolchain-proxy': { maxRestarts: 5, windowMs: 10 * MINUTE_MS },
  },
};

interface ComponentRule {
  /** Failed probes in a row before the component is called down. */
  readonly confirmAfter: number;
  /** Absent: the app cannot restart it and only waits (the Docker engine). */
  readonly group?: BudgetGroup;
}

const RULES: Readonly<Record<SupervisedComponent, ComponentRule>> = {
  // "Two failed pings": a single timeout of a busy daemon is not an outage.
  engine: { confirmAfter: 2 },
  ide: { confirmAfter: 1, group: 'ide' },
  // The container runs but the editor does not answer: a busy editor is not a dead one.
  editor: { confirmAfter: 3, group: 'ide' },
  'editor-gateway': { confirmAfter: 1, group: 'ide' },
  'ide-proxy': { confirmAfter: 1, group: 'ide' },
  'toolchain-proxy': { confirmAfter: 1, group: 'toolchain-proxy' },
};

export interface RecoveredOutage {
  readonly component: SupervisedComponent;
  readonly outageMs: number;
  /** False when the component came back before it was ever called down (nothing was emitted). */
  readonly degradedEmitted: boolean;
}

export interface SupervisionDecision {
  /** `restart`: the caller must recover the component now. */
  readonly action: 'none' | 'restart';
  readonly phase: ComponentPhase;
  /** True on the first confirmed failure of an outage and never again for the same outage. */
  readonly emitDegraded: boolean;
  /** True once, on the failure that exhausted the restart budget. */
  readonly justFailed: boolean;
  /** With `restart`: 1 for the first attempt of the outage. */
  readonly attempt?: number;
  /** With `none` while degraded: how long until another restart is allowed. */
  readonly retryInMs?: number;
  /** Set when this probe ended an outage. */
  readonly recovered?: RecoveredOutage;
}

export interface ComponentSnapshot {
  readonly phase: ComponentPhase;
  readonly restartsInWindow: number;
  readonly consecutiveFailures: number;
}

export interface SupervisionPolicy {
  report(component: SupervisedComponent, healthy: boolean): SupervisionDecision;
  phase(component: SupervisedComponent): ComponentPhase;
  /** The machine is going to sleep: probes mean nothing until it wakes. */
  suspend(): void;
  /** The machine woke up: failures are not counted for the grace period. */
  resume(): void;
  paused(): boolean;
  /** True from a resume until the grace period ends. */
  inGrace(): boolean;
  /** Clears an outage, its failure count and the restart history (the student restarted the environment). */
  reset(component?: SupervisedComponent): void;
  snapshot(): Readonly<Record<SupervisedComponent, ComponentSnapshot>>;
}

export interface SupervisionPolicyDeps {
  readonly now: () => number;
  /** In [0, 1): the jitter source. */
  readonly random: () => number;
  readonly graceMs?: number;
  readonly backoffBaseMs?: number;
  readonly backoffMaxMs?: number;
  readonly budgets?: Partial<Record<BudgetGroup, RestartBudget>>;
}

interface ComponentState {
  phase: ComponentPhase;
  consecutiveFailures: number;
  outageStartedAt: number;
  degradedEmitted: boolean;
  attempts: number;
  nextAttemptAt: number;
}

const fresh = (): ComponentState => ({
  phase: 'healthy',
  consecutiveFailures: 0,
  outageStartedAt: 0,
  degradedEmitted: false,
  attempts: 0,
  nextAttemptAt: 0,
});

export function createSupervisionPolicy(deps: SupervisionPolicyDeps): SupervisionPolicy {
  const settings: SupervisionSettings = {
    graceMs: deps.graceMs ?? DEFAULT_SUPERVISION.graceMs,
    backoffBaseMs: deps.backoffBaseMs ?? DEFAULT_SUPERVISION.backoffBaseMs,
    backoffMaxMs: deps.backoffMaxMs ?? DEFAULT_SUPERVISION.backoffMaxMs,
    budgets: { ...DEFAULT_SUPERVISION.budgets, ...deps.budgets },
  };
  const states = Object.fromEntries(
    SUPERVISED_COMPONENTS.map((component) => [component, fresh()]),
  ) as Record<SupervisedComponent, ComponentState>;
  const restarts: Record<BudgetGroup, number[]> = { ide: [], 'toolchain-proxy': [] };
  let isPaused = false;
  let graceUntil = 0;

  const inWindow = (group: BudgetGroup, nowMs: number): number[] => {
    const { windowMs } = settings.budgets[group];
    restarts[group] = restarts[group].filter((at) => nowMs - at < windowMs);
    return restarts[group];
  };

  /** Full jitter: uniform in [0, min(max, base * 2^attempt)]. */
  const backoff = (attempt: number): number => {
    const cap = Math.min(settings.backoffMaxMs, settings.backoffBaseMs * 2 ** attempt);
    return Math.floor(Math.min(0.999999, Math.max(0, deps.random())) * cap);
  };

  const decision = (
    state: ComponentState,
    extra: Partial<Omit<SupervisionDecision, 'phase'>> = {},
  ): SupervisionDecision => ({
    action: 'none',
    phase: state.phase,
    emitDegraded: false,
    justFailed: false,
    ...extra,
  });

  return {
    report(component, healthy) {
      const state = states[component];
      const nowMs = deps.now();

      if (healthy) {
        state.consecutiveFailures = 0;
        if (state.phase === 'healthy') return decision(state);
        const recovered: RecoveredOutage = {
          component,
          outageMs: Math.max(0, nowMs - state.outageStartedAt),
          degradedEmitted: state.degradedEmitted,
        };
        states[component] = fresh();
        return decision(states[component], { recovered });
      }

      // A probe that ran while the machine slept or just woke up proves nothing about the component.
      if (isPaused || nowMs < graceUntil) return decision(state);

      state.consecutiveFailures += 1;
      if (state.phase === 'failed') return decision(state);

      const rule = RULES[component];
      let emitDegraded = false;
      if (state.phase === 'healthy') {
        if (state.consecutiveFailures < rule.confirmAfter) return decision(state);
        state.phase = 'degraded';
        state.outageStartedAt = nowMs;
        state.degradedEmitted = true;
        state.attempts = 0;
        state.nextAttemptAt = 0;
        emitDegraded = true;
      }

      if (rule.group === undefined) return decision(state, { emitDegraded });

      const history = inWindow(rule.group, nowMs);
      if (history.length >= settings.budgets[rule.group].maxRestarts) {
        state.phase = 'failed';
        return decision(state, { emitDegraded, justFailed: true });
      }
      if (nowMs < state.nextAttemptAt) {
        return decision(state, { emitDegraded, retryInMs: state.nextAttemptAt - nowMs });
      }

      history.push(nowMs);
      state.attempts += 1;
      state.phase = 'recovering';
      state.nextAttemptAt = nowMs + backoff(state.attempts);
      return decision(state, { action: 'restart', emitDegraded, attempt: state.attempts });
    },

    phase: (component) => states[component].phase,

    suspend() {
      isPaused = true;
    },

    resume() {
      isPaused = false;
      graceUntil = deps.now() + settings.graceMs;
      for (const component of SUPERVISED_COMPONENTS) states[component].consecutiveFailures = 0;
    },

    paused: () => isPaused,

    inGrace: () => !isPaused && deps.now() < graceUntil,

    reset(component) {
      for (const name of component === undefined ? SUPERVISED_COMPONENTS : [component]) {
        states[name] = fresh();
        const group = RULES[name].group;
        if (group !== undefined && component !== undefined) {
          // The group's history belongs to every part recovered by the same action.
          restarts[group] = [];
        }
      }
      if (component === undefined) {
        restarts.ide = [];
        restarts['toolchain-proxy'] = [];
      }
    },

    snapshot() {
      const nowMs = deps.now();
      return Object.fromEntries(
        SUPERVISED_COMPONENTS.map((component) => {
          const state = states[component];
          const group = RULES[component].group;
          return [
            component,
            {
              phase: state.phase,
              restartsInWindow: group === undefined ? 0 : inWindow(group, nowMs).length,
              consecutiveFailures: state.consecutiveFailures,
            },
          ];
        }),
      ) as Record<SupervisedComponent, ComponentSnapshot>;
    },
  };
}
