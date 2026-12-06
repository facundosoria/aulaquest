import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';

import { GenericButton, GenericConfirmModal, GenericDrawer } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CoursesService } from '../../data-access/courses.service';
import { EnrollmentResponse, FinalAcademicStatusItem } from '../../data-access/enrollment.models';
import { missingFinalStatusCount } from '../../data-access/final-academic-status.models';
import { courseErrorMessage } from '../../data-access/http-error.utils';
import { CohortFinalStatusCardComponent } from '../../ui/cohort-final-status-card/cohort-final-status-card.component';
import { FinalStatusSummaryComponent } from '../../ui/final-status-summary/final-status-summary.component';

/** Query parameter that opens the panel when the grades page is reached from elsewhere. */
export const FINAL_STATUS_QUERY_PARAM = 'finalStatus';

/**
 * Final academic status of the cohort in context, which the archive requires on every validated
 * enrollment. Shown only while it can be set (an ACTIVE cohort and write access).
 *
 * In `panel` mode (the grades page, where the professor decides it next to the grades) it shows
 * how many students still lack it and opens a side panel to set it. In `link` mode (the settings
 * page, next to the archive) it shows the same count with a link to the grades page.
 */
@Component({
  selector: 'app-final-status-section',
  standalone: true,
  imports: [
    CohortFinalStatusCardComponent,
    FinalStatusSummaryComponent,
    GenericButton,
    GenericConfirmModal,
    GenericDrawer,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './final-status-section.component.html',
  styleUrl: './final-status-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FinalStatusSectionComponent {
  private readonly facade = inject(CohortContextFacade);
  private readonly service = inject(CoursesService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  /** Whether the action opens the panel here or links to the grades page. */
  readonly mode = input<'panel' | 'link'>('panel');
  /** Opens the panel on arrival, when the page was reached to set the status. */
  readonly openOnArrival = input(false);

  /** Emitted after a save, so the host can drop a stale archive refusal. */
  readonly saved = output<void>();

  readonly panelOpen = linkedSignal(() => this.openOnArrival());

  readonly card = viewChild(CohortFinalStatusCardComponent);
  /** Whether the professor picked statuses and did not save them. They live in the card, so they survive a closed panel. */
  readonly hasUnsaved = computed(() => (this.card()?.changes().length ?? 0) > 0);
  /** The question "discard the changes?", asked before closing the panel or leaving the page. */
  readonly discardOpen = signal(false);
  /** Answer to a pending "leave the page" question, resolved when the professor decides. */
  private leaveDecision: ((leave: boolean) => void) | null = null;

  /** X, Escape or the backdrop of the panel: closes at once, or asks first when it would lose work. */
  requestClose(): void {
    if (this.hasUnsaved()) {
      this.discardOpen.set(true);
      return;
    }
    this.panelOpen.set(false);
  }

  /**
   * For the page to ask before it is left: true at once when nothing is unsaved, otherwise the
   * answer of the question "discard the changes?".
   */
  confirmLeave(): boolean | Promise<boolean> {
    if (!this.hasUnsaved()) return true;
    return new Promise<boolean>(resolve => {
      this.leaveDecision?.(false);
      this.leaveDecision = resolve;
      this.discardOpen.set(true);
    });
  }

  /** The professor chose to lose the unsaved statuses. */
  discardChanges(): void {
    this.card()?.discard();
    this.discardOpen.set(false);
    this.panelOpen.set(false);
    this.resolveLeave(true);
  }

  /** The professor chose to keep editing: the panel and the page stay as they are. */
  keepEditing(): void {
    this.discardOpen.set(false);
    this.resolveLeave(false);
  }

  private resolveLeave(leave: boolean): void {
    this.leaveDecision?.(leave);
    this.leaveDecision = null;
  }

  /** The cohort while the status can be set; undefined otherwise, which reads nothing. */
  readonly cohortId = computed<string | undefined>(() => {
    const cohort = this.facade.cohort();
    return cohort?.status === 'ACTIVE' && this.facade.canWrite() ? cohort.id : undefined;
  });

  readonly enrollments = rxResource({
    params: () => this.cohortId(),
    stream: ({ params: cohortId }) => this.service.getValidatedEnrollments(cohortId),
  });

  readonly rows = computed<readonly EnrollmentResponse[]>(() =>
    this.enrollments.hasValue() ? this.enrollments.value() : [],
  );
  readonly total = computed(() => this.rows().length);
  /** Students without a status; null while unknown, so the line never claims a wrong count. */
  readonly missing = computed<number | null>(() =>
    this.enrollments.hasValue() ? missingFinalStatusCount(this.rows()) : null,
  );
  readonly loadError = computed(() => {
    const error = this.enrollments.error();
    return error
      ? courseErrorMessage(error, this.i18n, { fallbackKey: 'courses.finalStatus.loadError' })
      : '';
  });
  /** The line shows once the read settled: with students, or with a failure to tell. */
  readonly showSummary = computed(
    () => (this.enrollments.hasValue() && this.total() > 0) || !!this.enrollments.error(),
  );

  readonly link = computed<readonly string[] | null>(() => {
    const cohortId = this.cohortId();
    return this.mode() === 'link' && cohortId ? ['/courses', cohortId, 'grades'] : null;
  });
  protected readonly linkQueryParams = { [FINAL_STATUS_QUERY_PARAM]: 'open' };

  readonly saving = signal(false);
  readonly saveError = signal('');

  /**
   * Saves the chosen statuses. The answer carries the updated enrollments, so the list is patched
   * in place instead of read again; a refusal stays next to the list.
   */
  save(items: FinalAcademicStatusItem[]): void {
    const cohortId = this.cohortId();
    if (!cohortId || items.length === 0 || this.saving()) return;
    this.saving.set(true);
    this.saveError.set('');

    this.service
      .setFinalAcademicStatuses(cohortId, items)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: updated => {
          const byId = new Map(updated.map(enrollment => [enrollment.id, enrollment]));
          this.enrollments.update(rows =>
            rows?.map(enrollment => byId.get(enrollment.id) ?? enrollment),
          );
          this.toast.success(this.i18n.t('courses.finalStatus.saved'));
          this.saved.emit();
        },
        error: (error: unknown) =>
          this.saveError.set(
            courseErrorMessage(error, this.i18n, { fallbackKey: 'courses.finalStatus.saveError' }),
          ),
      });
  }
}
