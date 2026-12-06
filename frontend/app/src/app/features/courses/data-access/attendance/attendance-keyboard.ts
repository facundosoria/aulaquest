import { AttendanceStatus } from './attendance.models';

/** What a key press does in the manual list while it is in keyboard mode. */
export type ManualKeyAction =
  | { type: 'mark'; statusId: string }
  | { type: 'next' }
  | { type: 'previous' }
  | { type: 'clear' }
  | { type: 'ignore' };

/** The part of a keyboard event the manual list reads. */
export interface ManualKeyEvent {
  key: string;
  ctrlKey: boolean;
  metaKey: boolean;
  altKey: boolean;
}

const IGNORED: ManualKeyAction = { type: 'ignore' };

/**
 * Decides what a key does in the manual attendance list (`KEYS` mode).
 *
 * - A letter of an active status marks the selected student.
 * - The configurable next key and `ArrowDown` move to the next student without marking.
 * - `ArrowUp` and `Backspace` move to the previous student without clearing anything.
 * - `Delete` clears the mark of the selected student.
 * - Combinations with Ctrl, Meta or Alt are left to the browser.
 */
export function resolveManualKey(
  event: ManualKeyEvent,
  activeStatuses: readonly Pick<AttendanceStatus, 'id' | 'letter'>[],
  nextStudentKey: string,
): ManualKeyAction {
  if (event.ctrlKey || event.metaKey || event.altKey) return IGNORED;

  if (event.key === 'ArrowUp' || event.key === 'Backspace') return { type: 'previous' };
  if (event.key === 'Delete') return { type: 'clear' };
  if (event.key === nextStudentKey || event.key === 'ArrowDown') return { type: 'next' };

  if (event.key.length === 1) {
    const typed = event.key.toUpperCase();
    const status = activeStatuses.find(candidate => candidate.letter.toUpperCase() === typed);
    if (status) return { type: 'mark', statusId: status.id };
  }
  return IGNORED;
}
