import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import { GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  EvaluatorChangeNoticeService,
  EvaluatorNoticeDecision,
  noticeFailureOf,
} from '../../data-access/evaluator-change-notice-api';
import { EvaluatorChangeNoticeComponent } from '../../ui/evaluator-change-notice/evaluator-change-notice.component';

/**
 * Shows the notice that the admin changed the evaluator model while the course has one pending,
 * and saves the teacher's answer: keeping hides it, switching opens the calibration launch.
 */
@Component({
  selector: 'app-evaluator-change-notice-host',
  imports: [EvaluatorChangeNoticeComponent, GenericCallout, TPipe],
  templateUrl: './evaluator-change-notice-host.component.html',
  styleUrl: './evaluator-change-notice-host.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluatorChangeNoticeHostComponent {
  private readonly service = inject(EvaluatorChangeNoticeService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();

  /** Read-only teachers (and the admin visiting the course) see the notice without buttons. */
  readonly canDecide = this.facade.canWrite;

  // error-toast-exempt: an optional notice; a failed read just leaves it out of the page.
  private readonly read = this.service.noticeResource(() => this.courseId());

  /** Answered or closed by the server: the notice stays hidden for this course. */
  private readonly closed = linkedSignal(() => (this.courseId(), false));

  readonly notice = computed(() => (this.closed() ? null : (this.read.value() ?? null)));
  readonly busy = signal<EvaluatorNoticeDecision | null>(null);
  /** i18n key of a refusal told next to the notice, which stays up. */
  readonly error = linkedSignal<string, string | null>({
    source: this.courseId,
    computation: () => null,
  });
  /** i18n key of why the server closed the notice, told in its place; per course, like `closed`. */
  readonly closedReason = linkedSignal<string, string | null>({
    source: this.courseId,
    computation: () => null,
  });

  decide(decision: EvaluatorNoticeDecision): void {
    const courseId = this.courseId();
    if (this.busy() || !this.canDecide()) return;
    this.busy.set(decision);
    this.error.set(null);
    this.service
      .decide(courseId, decision)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(null);
          this.closed.set(true);
          if (decision === 'SWITCH') {
            void this.router.navigate([
              '/courses',
              courseId,
              'ai-consumption',
              'calibration',
              'launch',
            ]);
          }
        },
        error: (failure: unknown) => {
          this.busy.set(null);
          this.refused(noticeFailureOf(failure));
        },
      });
  }

  private refused(failure: ReturnType<typeof noticeFailureOf>): void {
    switch (failure) {
      case 'gone':
        this.closed.set(true);
        return;
      case 'changed':
        // Answered elsewhere or the offer changed: the read tells which (204, or the new offer).
        this.read.reload();
        return;
      case 'notActivatable':
        this.closed.set(true);
        this.closedReason.set('calibrationFlow.notice.errors.notActivatable');
        return;
      default:
        this.error.set(`calibrationFlow.notice.errors.${failure}`);
    }
  }
}
