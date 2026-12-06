import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, map } from 'rxjs';
import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { gradeScaleOf, formatInScale } from '../../data-access/grade-scale';
import {
  TotalGradeChoice,
  TotalGradeConflict,
} from '../../data-access/recalculation-conflicts.models';
import { RecalculationConflictsService } from '../../data-access/recalculation-conflicts.service';
import { TheoryNavComponent } from '../../ui/theory-nav/theory-nav.component';

/** Characters of an id shown on screen: enough to tell attempts apart, never a student. */
const SHORT_ID_LENGTH = 8;

/** The decision waiting for the professor's confirmation. */
interface PendingChoice {
  readonly attemptId: string;
  readonly choice: TotalGradeChoice;
}

/** The i18n keys that word the confirmation of one decision. */
interface ChoiceCopy {
  readonly title: string;
  readonly message: string;
}

/**
 * The professor's recalculation conflicts (O-6 and HU53). A recalculation of a question can
 * contradict a grade the professor set by hand: this screen lists those conflicts and lets the
 * professor keep the manual grade or move it to the calculated one, always with a confirmation.
 * Nothing here shows who the student is: an attempt is named only by its shortened id.
 */
@Component({
  selector: 'app-recalculation-conflicts-page',
  imports: [
    RouterLink,
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    TheoryNavComponent,
    TPipe,
  ],
  templateUrl: './recalculation-conflicts-page.component.html',
  styleUrl: './recalculation-conflicts-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecalculationConflictsPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly service = inject(RecalculationConflictsService);
  private readonly cohortContext = inject(CohortContextFacade);
  /** The course of the link (`?cohortId=`); empty when the page is opened on its own. */
  private readonly cohortFromUrl = toSignal(
    inject(ActivatedRoute).queryParamMap.pipe(map(params => params.get('cohortId') ?? '')),
    { initialValue: '' },
  );
  /**
   * QA H-02: the course the conflicts are read from, as the integrity review picks it: the one in
   * the URL, else the active course of the context (the last one the professor opened), else none.
   */
  protected readonly activeCourseId = computed(() => {
    const fromUrl = this.cohortFromUrl();
    return fromUrl !== '' ? fromUrl : (this.cohortContext.cohort()?.id ?? '');
  });

  protected readonly totals = this.service.totalGradesFor(this.activeCourseId);
  protected readonly points = this.service.pointsConflictsFor(this.activeCourseId);

  /** The decision the professor is confirming, if any. */
  protected readonly choosing = signal<PendingChoice | null>(null);
  /** A decision is being sent. */
  protected readonly busy = signal(false);
  /** The confirmation of the last decision, as an i18n key. */
  protected readonly notice = signal<string | null>(null);
  /** The last decision failed; the professor can try again. */
  protected readonly failed = signal(false);

  /** Both lists are loaded and both are empty. */
  protected readonly nothingPending = computed(
    () =>
      !this.totals.isLoading() &&
      !this.points.isLoading() &&
      !this.totals.error() &&
      !this.points.error() &&
      (this.totals.value()?.length ?? 0) === 0 &&
      (this.points.value()?.length ?? 0) === 0,
  );

  /** The confirmation texts of the decision being confirmed. */
  protected readonly copy = computed<ChoiceCopy | null>(() => {
    this.i18n.lang();
    const pick = this.choosing();
    if (!pick) return null;
    return pick.choice === 'KEEP_MANUAL'
      ? {
          title: this.i18n.t('recalculationConflicts.totalGrades.keepTitle'),
          message: this.i18n.t('recalculationConflicts.totalGrades.keepMessage'),
        }
      : {
          title: this.i18n.t('recalculationConflicts.totalGrades.useCalculatedTitle'),
          message: this.i18n.t('recalculationConflicts.totalGrades.useCalculatedMessage'),
        };
  });

  /**
   * A grade or score in the scale of its quiz, with the locale of the active language.
   * @param valueOn100 the value, as the back sends it (on 100)
   * @param gradeScale the scale of the quiz, as the back sends it
   * @returns the value to show, e.g. "8,76"
   */
  protected format(valueOn100: number, gradeScale: number): string {
    return formatInScale(valueOn100, gradeScaleOf(gradeScale), this.i18n.locale());
  }

  /**
   * The shortened id of an attempt or content, the only way the screen names them.
   * @param id the full id
   * @returns the first characters of the id
   */
  protected shortId(id: string): string {
    return id.slice(0, SHORT_ID_LENGTH);
  }

  /**
   * Names the decision the professor picked and asks for its confirmation.
   * @param conflict the attempt in conflict
   * @param choice the decision picked
   */
  protected choose(conflict: TotalGradeConflict, choice: TotalGradeChoice): void {
    this.notice.set(null);
    this.failed.set(false);
    this.choosing.set({ attemptId: conflict.attemptId, choice });
  }

  /** The professor cancelled: nothing is sent. */
  protected cancelChoice(): void {
    this.choosing.set(null);
  }

  /** Reads both lists again after a decision. */
  protected reloadLists(): void {
    this.totals.reload();
    this.points.reload();
  }

  /** The professor confirmed: sends the decision and reloads both lists. */
  protected confirmChoice(): void {
    const pick = this.choosing();
    if (!pick || this.busy()) return;
    this.busy.set(true);
    this.service
      .resolveTotalGrade(pick.attemptId, pick.choice)
      .pipe(
        finalize(() => this.busy.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.choosing.set(null);
          this.notice.set(
            pick.choice === 'KEEP_MANUAL'
              ? 'recalculationConflicts.keptNotice'
              : 'recalculationConflicts.usedCalculatedNotice',
          );
          this.reloadLists();
        },
        error: () => {
          this.choosing.set(null);
          this.failed.set(true);
          this.reloadLists();
        },
      });
  }
}
