import {
  LeaveConfirmable as CoreLeaveConfirmable,
  unsavedChangesGuard as coreUnsavedChangesGuard,
} from '../../../core/guards/unsaved-changes.guard';

/** @deprecated Import `LeaveConfirmable` from `core/guards/unsaved-changes.guard`. */
export type LeaveConfirmable = CoreLeaveConfirmable;

/**
 * Alias kept only so in-flight branches keep compiling; delete it once none import this path.
 *
 * @deprecated Import `unsavedChangesGuard` from `core/guards/unsaved-changes.guard`.
 */
export const unsavedChangesGuard = coreUnsavedChangesGuard;
