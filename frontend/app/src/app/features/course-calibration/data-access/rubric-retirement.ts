import { computed, inject, signal } from '@angular/core';
import { finalize } from 'rxjs';

import { userErrorMessage } from '../../../core/http/user-error-message';
import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';
import { CALIBRATION_SCOPE } from './authoring-scope';
import { failureAnswer } from './calibration.models';

/** Code of the 409 when the rubric is calibrating, active in the course or assigned. */
export const RESOURCE_IN_USE_CODE = 'LLM_RESOURCE_IN_USE';

/** The rubric the person asked to retire. */
export interface RetireTarget {
  id: string;
  /** "Entrega TP1 · v2". */
  label: string;
}

/**
 * "Dar de baja" a published rubric of the scope, from the hub's list or the launch's picker: it
 * asks first, then retires it and reloads the rubrics. A rubric in use (409) is explained next to
 * where it was asked, in the screen's words; any other failure goes to the error toast, once.
 * Build it in the injection context of a screen that has `CALIBRATION_SCOPE`.
 */
export class RubricRetirement {
  private readonly scope = inject(CALIBRATION_SCOPE);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  readonly target = signal<RetireTarget | null>(null);
  /** The confirmation is open. */
  readonly open = signal(false);
  readonly busy = signal(false);
  /** Why the last rubric could not be retired, when it was in use; empty otherwise. */
  readonly conflict = signal('');

  readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t('calibrationFlow.retire.title', { name: this.target()?.label ?? '' });
  });

  /** @param target the rubric to retire, once confirmed */
  ask(target: RetireTarget): void {
    if (this.busy() || !this.scope.canAuthor()) return;
    this.target.set(target);
    this.conflict.set('');
    this.open.set(true);
  }

  /** @param retired called with the id of the rubric once it is gone */
  confirm(retired?: (id: string) => void): void {
    const target = this.target();
    if (!target || this.busy()) return;
    this.busy.set(true);
    this.scope
      .retireRubric(target.id)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: () => {
          this.open.set(false);
          this.target.set(null);
          this.toast.success(this.i18n.t('calibrationFlow.retire.done', { name: target.label }));
          this.scope.rubrics.reload();
          this.scope.cases.reload();
          retired?.(target.id);
        },
        error: (failure: unknown) => {
          this.open.set(false);
          if (failureAnswer(failure)?.status === 404) {
            // Already retired (or gone): the list was stale, so refresh it without an error.
            this.target.set(null);
            this.scope.rubrics.reload();
            this.scope.cases.reload();
            retired?.(target.id);
            return;
          }
          const answer = failureAnswer(failure);
          if (answer?.status === 409 && answer.body?.['code'] === RESOURCE_IN_USE_CODE) {
            this.conflict.set(
              this.i18n.t(
                this.scope.platform
                  ? 'calibrationFlow.retire.inUsePlatform'
                  : 'calibrationFlow.retire.inUse',
              ),
            );
            return;
          }
          // The request is quiet: this toast is the only notice of the failure.
          this.toast.error(userErrorMessage(failure, this.i18n));
        },
      });
  }
}
