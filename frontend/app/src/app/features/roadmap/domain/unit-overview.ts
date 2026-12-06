import type { Progress, Roadmap, Section } from '../data-access/roadmap/roadmap.models';
import { isEditableActivity } from '../data-access/roadmap/roadmap.models';
import {
  sectionLockState,
  unitComplete,
  unitLockMessage,
  unitLockNextStep,
  unitLockOf,
  unitLockReasonKey,
  type UnitLock,
} from './unlock-rules';

/** How a unit looks to the student in the course order. */
export type UnitState = 'open' | 'locked' | 'complete';

/** Dictionary key with its params, as the domain hands the text to the views. */
export interface MessageKey {
  readonly key: string;
  readonly params: Record<string, string>;
}

/**
 * One unit of the course, in the order the course list edits (`Section.order`, 1-based and kept by
 * the backend), with what the student sees: whether it is open, complete or locked, why it is
 * locked and what to do next. The archipelago and the unit page show this order so the student
 * knows which unit comes before which, instead of guessing it from the islands.
 */
export interface UnitOverview {
  readonly id: string;
  readonly name: string;
  /** `Section.order` as the course list edits it: the position, not the array index. */
  readonly position: number;
  readonly state: UnitState;
  /** What the unit waits for when it has rules of its own; null when it waits for nothing. */
  readonly lock: UnitLock | null;
  /** Why the unit cannot be entered yet, in words; null while it is open or complete. */
  readonly reason: MessageKey | null;
  /** What the student has to do next; null while it is open or complete. */
  readonly nextStep: MessageKey | null;
}

/**
 * Units of the course in their explicit order, with the state the student sees. Lock, reason and
 * next step are derived exactly like the unit's own card: `sectionLockState` says whether there is
 * a way in, `unitLockOf` says which units and XP it waits for and `unitLockNextStep` what to do.
 * A unit is complete once every mandatory node is passed, but only when it has something to pass:
 * an empty unit is not "complete".
 */
export function unitOverviewsOf(
  sections: readonly Section[],
  roadmap: Roadmap,
  progress: Progress,
): UnitOverview[] {
  const completed = new Set(
    progress.nodes.filter(node => node.status === 'completed').map(node => node.nodeId),
  );
  return sections
    .map((section, index) => ({ section, position: section.order ?? index + 1 }))
    .sort((a, b) => a.position - b.position)
    .map(({ section, position }): UnitOverview => {
      const state = sectionLockState(section, roadmap, progress);
      const hasNodes = section.activities.some(isEditableActivity);
      const done = hasNodes && unitComplete(section, completed);
      const lock = state.locked ? unitLockOf(sections, progress, section.id) : null;
      const reason: MessageKey | null = state.locked
        ? lock
          ? unitLockMessage(lock)
          : { key: unitLockReasonKey(state.reason), params: {} }
        : null;
      return {
        id: section.id,
        name: section.name,
        position,
        state: state.locked ? 'locked' : done ? 'complete' : 'open',
        lock,
        reason,
        nextStep: state.locked ? unitLockNextStep(lock, state.reason) : null,
      };
    });
}
