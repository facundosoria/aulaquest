import { Injectable, signal } from '@angular/core';

import type { LaunchOs } from '../ui/launch-short-command/launch-short-command.component';
import { ChallengeType } from './practical-challenges.models';

/** Types solved in the browser or in their own screen, never with the launch wizard. */
const NOT_LAUNCHED: ReadonlySet<string> = new Set([
  ChallengeType.BugHunting,
  ChallengeType.CodeCompletion,
  ChallengeType.SqlQuery,
  ChallengeType.SokobanCodeGates,
]);

/**
 * Whether a challenge type opens the launch wizard (the desktop or macOS app).
 * @param type challenge type, as the practical service names it
 * @returns true when the attempt is launched in the app
 */
export const opensLaunchWizard = (type: string | null | undefined): boolean =>
  !!type && !NOT_LAUNCHED.has(type);

/**
 * The level of the launch wizard each challenge was left on, so one flow (the introduction, the
 * screen shown while the attempt is created and the attempt itself) reads as a single wizard: the
 * next screen opens where the student was. It lives in memory only; a reload starts over, which
 * is harmless because every level can be reached again from the wizard.
 */
@Injectable({ providedIn: 'root' })
export class LaunchWizardProgressService {
  private readonly stages = new Map<string, number>();
  private readonly systems = new Map<string, LaunchOs>();
  /** What the preparing screen read about each challenge: launched in the app or not. */
  private readonly launched = signal<ReadonlyMap<string, boolean>>(new Map());

  /**
   * Remembers whether a challenge opens the launch wizard, read by its preparing screen.
   * @param challengeId challenge the preparing screen read
   * @param opens whether its type is launched in the app
   */
  markType(challengeId: string, opens: boolean): void {
    if (this.launched().get(challengeId) !== opens) {
      this.launched.update(known => new Map(known).set(challengeId, opens));
    }
  }

  /**
   * Whether the attempt screen of a challenge started from the preparing screen shows the wizard
   * at once. It does unless the challenge is known to be solved elsewhere: the Motor can answer
   * before the preparing screen read the type, and the attempt screen still reads it and moves to
   * the right screen if it turns out to be another kind.
   * @param challengeId challenge the preparing screen started, or null for any other attempt
   * @returns true to show the wizard without a loading screen
   */
  showsWizardAtOnce(challengeId: string | null | undefined): boolean {
    return !!challengeId && this.launched().get(challengeId) !== false;
  }

  /**
   * The level a challenge was left on.
   * @param challengeId challenge of the flow
   * @returns the stage, or null when the student did not move in this session
   */
  stage(challengeId: string | null | undefined): number | null {
    return challengeId ? (this.stages.get(challengeId) ?? null) : null;
  }

  /**
   * Remembers the level the student moved to.
   * @param challengeId challenge of the flow
   * @param stage stage the wizard shows now
   */
  save(challengeId: string | null | undefined, stage: number): void {
    if (challengeId) {
      this.stages.set(challengeId, stage);
    }
  }

  /**
   * The operating system the student picked for a challenge, so the attempt screen keeps it.
   * @param challengeId challenge of the flow
   * @returns the system, or null when the student did not pick one in this session
   */
  os(challengeId: string | null | undefined): LaunchOs | null {
    return challengeId ? (this.systems.get(challengeId) ?? null) : null;
  }

  /**
   * Remembers the operating system the student picked.
   * @param challengeId challenge of the flow
   * @param os system picked in the wizard
   */
  saveOs(challengeId: string | null | undefined, os: LaunchOs): void {
    if (challengeId) {
      this.systems.set(challengeId, os);
    }
  }
}
