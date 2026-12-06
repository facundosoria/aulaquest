/** What the celebration announces: a whole unit, or one node of the open unit. */
export type UnlockKind = 'unit' | 'node';

/**
 * Where the unlock happened, as the screen knows it. A celebration only plays for its own
 * context: another roadmap, another commission, or a node outside the open unit is a change the
 * student is not looking at, so animating it would move the camera away from what they are doing.
 */
export interface UnlockContext {
  /** Roadmap on screen: the selected (non-primary) one, or the course-cohort of the primary one. */
  readonly roadmapId: string;
  /** Commission the roadmap and the progress were read with (HU-44, T-33.1). */
  readonly groupId: string | null;
  /** Unit whose nodes the screen shows; null on a screen that lists units instead. */
  readonly unitId: string | null;
}

/** One thing that can lock and unlock, as the screen sees it right now. */
export interface UnlockEntry {
  readonly id: string;
  readonly locked: boolean;
}

/**
 * State of everything the screen could celebrate at one moment, with the context it belongs to.
 * It is taken when the screen opens, so what was already unlocked then is never celebrated later:
 * only a node or unit that was **locked** and became available while the screen is open animates.
 */
export interface UnlockSnapshot {
  readonly context: UnlockContext;
  readonly locked: ReadonlySet<string>;
  readonly unlocked: ReadonlySet<string>;
}

/** What a celebration shows: the name, the kind and the unit (or course) it belongs to. */
export interface UnlockTarget {
  readonly id: string;
  readonly kind: UnlockKind;
  readonly name: string;
  /**
   * Unit the target belongs to, in words: the unit for a node, the course for a unit. Null when
   * the screen has no name to show.
   */
  readonly unitName: string | null;
}

/** Whether two snapshots describe the same screen: roadmap, commission and open unit. */
export function sameUnlockContext(a: UnlockContext, b: UnlockContext): boolean {
  return a.roadmapId === b.roadmapId && a.groupId === b.groupId && a.unitId === b.unitId;
}

/**
 * Key of a baseline in the session store. The kind separates the screen that lists units from the
 * one that shows a unit's nodes, and the context keeps each roadmap, commission and open unit on
 * its own: what opened in another one is never celebrated here.
 */
export function unlockBaselineKey(kind: UnlockKind, context: UnlockContext): string {
  return [kind, context.roadmapId, context.groupId ?? '-', context.unitId ?? '-'].join('|');
}

/** State of the entries at this moment, as the baseline a later diff compares against. */
export function takeUnlockSnapshot(
  context: UnlockContext,
  entries: readonly UnlockEntry[],
): UnlockSnapshot {
  const locked = new Set<string>();
  const unlocked = new Set<string>();
  for (const entry of entries) {
    (entry.locked ? locked : unlocked).add(entry.id);
  }
  return { context, locked, unlocked };
}

/**
 * Ids that went from locked to available between two snapshots.
 *
 * Nothing is returned when there is no previous snapshot (the screen just opened: never animate on
 * load), when the context changed (another roadmap, commission or open unit), or when the entry was
 * already available or did not exist before (it was never locked in front of the student).
 */
export function unlockedSince(previous: UnlockSnapshot, next: UnlockSnapshot): string[] {
  if (!sameUnlockContext(previous.context, next.context)) return [];
  return [...next.unlocked].filter(id => previous.locked.has(id));
}

/** Targets to celebrate for that diff, keeping only the ones the screen can name. */
export function unlockTargetsOf<T extends UnlockTarget>(
  previous: UnlockSnapshot,
  next: UnlockSnapshot,
  describe: (id: string) => T | null,
): T[] {
  return unlockedSince(previous, next)
    .map(describe)
    .filter((target): target is T => target !== null);
}

/**
 * Queue of celebrations: one at a time, in the order the unlocks were detected. It is plain data
 * on purpose, so the order and the cancellation are tested without a browser.
 */
export class UnlockQueue<T> {
  private readonly waiting: T[] = [];
  private active: T | null = null;

  /** Nothing playing and nothing waiting. */
  get isIdle(): boolean {
    return this.active === null && this.waiting.length === 0;
  }

  /** The celebration playing right now, if any. */
  get current(): T | null {
    return this.active;
  }

  /** How many celebrations are still waiting for their turn. */
  get pending(): number {
    return this.waiting.length;
  }

  /** Adds celebrations to the end of the queue, in the order they are given. */
  enqueue(targets: readonly T[]): void {
    this.waiting.push(...targets);
  }

  /** Takes the next celebration and marks it as playing; null when the queue is empty. */
  start(): T | null {
    if (this.active !== null) return this.active;
    this.active = this.waiting.shift() ?? null;
    return this.active;
  }

  /** The playing celebration finished: the next one may start. */
  finish(): void {
    this.active = null;
  }

  /** Drops the playing celebration and every waiting one (Escape, another unit, another roadmap). */
  cancel(): void {
    this.waiting.length = 0;
    this.active = null;
  }
}

/** What a screen has to give the runner to play and stop one celebration. */
export interface UnlockCelebrationHooks<T> {
  /**
   * Plays one celebration and calls `done` once, when it is over (or when the student closes it).
   * Returns false when it cannot be played (e.g. the target has no place in the world yet).
   */
  play(target: T, done: () => void): boolean;
  /** Stops whatever is playing, without calling `done` (the runner is the one moving on). */
  cancel(): void;
  /**
   * Baseline of the last time this screen was open in this session, for this context. Null on a
   * fresh load: what is already open is never celebrated.
   */
  readBaseline(context: UnlockContext): UnlockSnapshot | null;
  /** Keeps the current state, so returning to the screen still sees what opened while away. */
  writeBaseline(snapshot: UnlockSnapshot): void;
}

/**
 * Detects unlocks and plays them one after another.
 *
 * It owns the baseline snapshot and the queue, so both screens (the archipelago of units and the
 * hex world of a unit) share the same rules: nothing on a fresh load, nothing from another context,
 * one celebration at a time, and Escape or a change of screen drops the rest. The baseline is read
 * from the hooks when the screen opens, so leaving to a node and coming back still celebrates what
 * opened meanwhile; while the tab is hidden the queue is held, and `resume()` plays it when the
 * student comes back.
 */
export class UnlockCelebrationRunner<T extends UnlockTarget> {
  private snapshot: UnlockSnapshot | null = null;
  private baselineLoaded = false;
  private readonly queue = new UnlockQueue<T>();
  private suspended = false;

  constructor(private readonly hooks: UnlockCelebrationHooks<T>) {}

  /** Whether a celebration is on screen right now. */
  get isCelebrating(): boolean {
    return this.queue.current !== null;
  }

  /** Whether something is playing or waiting for its turn. */
  get isBusy(): boolean {
    return !this.queue.isIdle;
  }

  /**
   * Feeds the current state and plays what went from locked to available in this context.
   * Returns the targets it queued, for the caller to test or log.
   */
  update(
    context: UnlockContext,
    entries: readonly UnlockEntry[],
    describe: (id: string) => T | null,
  ): T[] {
    const next = takeUnlockSnapshot(context, entries);
    // The first state of this visit is compared against the last one this screen saw, never
    // against "everything is new": a fresh load has no baseline and celebrates nothing.
    if (!this.baselineLoaded) {
      this.snapshot = this.hooks.readBaseline(context);
      this.baselineLoaded = true;
    }
    const previous = this.snapshot;
    this.snapshot = next;
    this.hooks.writeBaseline(next);
    // Another roadmap, commission or open unit: the baseline starts again and nothing plays.
    if (!previous) return [];
    if (!sameUnlockContext(previous.context, next.context)) {
      this.cancel();
      return [];
    }
    const targets = unlockTargetsOf(previous, next, describe);
    if (targets.length === 0) return [];
    this.queue.enqueue(targets);
    this.pump();
    return targets;
  }

  /** Holds the queue while the tab is hidden, so nothing plays where the student cannot see it. */
  suspend(): void {
    this.suspended = true;
  }

  /** The screen is back: plays what arrived meanwhile (and what the previous tab held). */
  resume(): void {
    this.suspended = false;
    this.pump();
  }

  /** Drops the playing celebration and every waiting one. */
  cancel(): void {
    const wasBusy = this.isBusy;
    this.queue.cancel();
    if (wasBusy) this.hooks.cancel();
  }

  /**
   * Queues one celebration the ordinary diff in `update()` would not detect on its own (e.g. the
   * next objective right after a reading closes, when the backend still reports it as pending
   * instead of locked). Sharing the queue, instead of calling the hooks' `play` straight away, is
   * what keeps this from racing `update()`: without it, two celebrations could both believe they
   * are the only one playing, and the second would cancel the first's camera trip mid-flight.
   * Returns whether it is playing now (or only queued, behind one already on screen).
   */
  enqueueDirect(target: T): boolean {
    this.queue.enqueue([target]);
    return this.startNext();
  }

  /** Starts the next celebration, one at a time. */
  private pump(): void {
    this.startNext();
  }

  /** Starts the next queued celebration if the runner is idle; reports whether one started now. */
  private startNext(): boolean {
    if (this.suspended || this.queue.current !== null) return false;
    const next = this.queue.start();
    if (next === null) return false;
    const done = (): void => {
      // A cancelled celebration also calls this: only the one still playing may move the queue.
      if (this.queue.current !== next) return;
      this.queue.finish();
      this.pump();
    };
    const started = this.hooks.play(next, done);
    if (!started) done();
    return started;
  }
}
