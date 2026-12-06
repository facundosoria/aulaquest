import { CanDeactivateFn } from '@angular/router';
import { LeaveConfirmable, unsavedChangesGuard } from '../../../core/guards/unsaved-changes.guard';

/** A page that can hold an unsaved form and knows how to ask before losing it. */
export type FormLeaveConfirmable = LeaveConfirmable;

/**
 * Backward-compatible alias for the unified unsavedChangesGuard (T-10).
 */
export const unsavedFormGuard: CanDeactivateFn<FormLeaveConfirmable> = unsavedChangesGuard;
