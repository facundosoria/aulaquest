import { InjectionToken, Signal, inject } from '@angular/core';

import { HelpMascotSourceService } from './mascot/help-mascot-source.service';
import type { PetVariant } from './mascot/help-mascot.catalog';

/**
 * Translation keys of the steps of a help: from one to three, one sentence each.
 * More than that stops being a brief help (see el equipo del módulo-HU109).
 */
export type HelpStepKeys =
  readonly [string] | readonly [string, string] | readonly [string, string, string];

/**
 * Where the text comes from, e.g. `tpi-accounting@1a2b3c4:docs/accounting-modelo.md` or
 * `defined by <person>, <date>`. At least one is required. Each feature keeps them in its own
 * `help-sources.ts`, typed with one entry per topic: a help without a source does not compile, and
 * the file is read only by the spec, so the evidence does not travel in the bundle.
 */
export type HelpSources = readonly [string, ...string[]];

/** One help: the concept it explains and its steps. */
export interface HelpTopic {
  /** Stable identifier of the topic inside its feature, e.g. `coins`. */
  readonly id: string;
  /** Translation key of the concept's name (title of the pop and name of the button). */
  readonly titleKey: string;
  /** Translation keys of the steps (1 to 3). */
  readonly stepKeys: HelpStepKeys;
  /**
   * Translation key of a short text for staff (professor, manager, admin), who read the help in one
   * tooltip instead of step by step. Optional: without it, staff reads every step joined in order.
   * It says the same as the steps, only shorter; the students never see it.
   */
  readonly staffKey?: string;
}

/** Equipped pet mascot of the student, normalized against the 20-pet catalog. */
export interface HelpMascot {
  /** Lowercase pet identifier from the closed catalog (e.g. `'fox'`, `'owl'`, `'chicken'`). */
  readonly kind: string;
  /** Optional color variant (`'A'` or `'B'`, used by `'chicken'` and `'robot'`). */
  readonly variant?: PetVariant;
}

/**
 * Source of the student's equipped mascot (`GET /api/roadmap/students/me/pet`).
 * Asked for when a help is first shown, so the mascot is ready when it opens; only once per user.
 */
export interface HelpMascotSource {
  /** Equipped mascot of the student, or `null` when none is equipped or the user is not a student. */
  readonly mascot: Signal<HelpMascot | null>;
  /** Asks for the student's mascot; every help calls it, the source asks the server only once. */
  load?(): void;
}

/** Injection token for the help mascot source; defaults to `HelpMascotSourceService`. */
export const HELP_MASCOT_SOURCE = new InjectionToken<HelpMascotSource>('HELP_MASCOT_SOURCE', {
  providedIn: 'root',
  factory: (): HelpMascotSource => inject(HelpMascotSourceService),
});
