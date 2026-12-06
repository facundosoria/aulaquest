import { inject, Injectable } from '@angular/core';

import { ToastService } from '../../../../core/services/toast.service';

export type FeedbackType = 'ok' | 'error';

/**
 * Explicit save feedback for the teacher's view (05-design-system.md §6/§7): "no invisible
 * autosave" — every create/edit/remove shows a brief message that dismisses itself.
 *
 * Delegates to the application `ToastService` (which wraps the institutional UI kit
 * `ToastService` and is rendered by the global `<generic-toast />`), so the roadmap shows no
 * bespoke toast of its own.
 *
 * Only one success message is on screen at a time: a new one replaces the previous, so a run of
 * quick saves (moving a node several times) does not stack a toast per click, and a success never
 * closes an error. Errors are not deduplicated here: {@link ToastService#show} shows a message once
 * while it is on screen and keeps at most two toasts, so a third one drops the oldest, an error
 * included.
 */
@Injectable({ providedIn: 'root' })
export class SaveFeedbackService {
  private readonly toast = inject(ToastService);

  /** Id of the success toast on screen, closed when the next one arrives. */
  private lastOkId: string | null = null;

  ok(message: string): void {
    if (this.lastOkId) this.toast.dismiss(this.lastOkId);
    this.lastOkId = this.toast.success(message);
  }

  error(message: string): void {
    this.toast.error(message);
  }
}
