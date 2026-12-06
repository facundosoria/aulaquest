import {
  ChangeDetectionStrategy,
  Component,
  ViewEncapsulation,
  computed,
  inject,
  input,
  model,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCheckbox,
  GenericIcon,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

/** Result of a challenge as the card header states it. */
export type BreakdownResultFilter = 'passed' | 'failed' | 'pendingCorrection';

/** How far the student got in a challenge. */
export type BreakdownProgressFilter = 'notStarted' | 'inProgress' | 'finished';

/**
 * Search and filter bar of the grade breakdown drawer: a search field with a funnel button beside
 * it, and a visible count of the challenges the filters leave. The page that owns the list applies
 * the filters; this component only edits them. Every select uses `''` for "all".
 */
@Component({
  selector: 'app-cohort-grade-breakdown-filters',
  standalone: true,
  // The popover panel lives outside this component's DOM, so its overflow rule has to be global.
  encapsulation: ViewEncapsulation.None,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCheckbox,
    GenericIcon,
    GenericPopover,
    GenericSearchField,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './cohort-grade-breakdown-filters.component.html',
  styleUrl: './cohort-grade-breakdown-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortGradeBreakdownFiltersComponent {
  private readonly i18n = inject(I18nPort);

  /** Free text matched against the challenge title. */
  readonly search = model('');
  /** Whether challenges without attempts are listed; off by default. */
  readonly showUnattempted = model(false);
  /** `PRACTICAL`, `THEORETICAL` or `''` for both. */
  readonly type = model('');
  /** A {@link BreakdownResultFilter} or `''` for any result. */
  readonly result = model('');
  /** A {@link BreakdownProgressFilter} or `''` for any state. */
  readonly progress = model('');
  /** Challenges the filters leave. */
  readonly shown = input.required<number>();
  /** Challenges of the student, before filtering. */
  readonly total = input.required<number>();

  /** Whether the filters popover is open. */
  readonly filtersOpen = signal(false);

  /** Filters of the popover that differ from their default; the search has its own field. */
  readonly popoverFiltersCount = computed(
    () =>
      (this.showUnattempted() ? 1 : 0) +
      (this.type() ? 1 : 0) +
      (this.result() ? 1 : 0) +
      (this.progress() ? 1 : 0),
  );

  /** Everything that narrows the list away from its default, search included. */
  readonly activeFiltersCount = computed(
    () => this.popoverFiltersCount() + (this.search().trim() ? 1 : 0),
  );

  readonly typeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('common.filters.all') },
      { value: 'PRACTICAL', label: this.i18n.t('courses.grades.breakdown.type.PRACTICAL') },
      { value: 'THEORETICAL', label: this.i18n.t('courses.grades.breakdown.type.THEORETICAL') },
    ];
  });

  readonly resultOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const cell = (state: BreakdownResultFilter): string =>
      this.i18n.t('courses.grades.cell.' + state);
    return [
      { value: '', label: this.i18n.t('common.filters.all') },
      { value: 'passed', label: cell('passed') },
      { value: 'failed', label: cell('failed') },
      { value: 'pendingCorrection', label: cell('pendingCorrection') },
    ];
  });

  readonly progressOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('common.filters.all') },
      { value: 'notStarted', label: this.i18n.t('courses.grades.cell.notStarted') },
      { value: 'inProgress', label: this.i18n.t('courses.grades.cell.inProgress') },
      { value: 'finished', label: this.i18n.t('courses.grades.breakdown.filters.finished') },
    ];
  });

  readonly filtersButtonLabel = computed(() => {
    this.i18n.lang();
    const count = this.popoverFiltersCount();
    return count > 0
      ? this.i18n.t('courses.grades.toolbar.filtersButtonActive', { count })
      : this.i18n.t('courses.grades.toolbar.filtersButton');
  });

  readonly countLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courses.grades.breakdown.filters.count', {
      shown: this.shown(),
      total: this.total(),
    });
  });

  /** Back to the default view: no search and only the challenges with attempts. */
  clear(): void {
    this.search.set('');
    this.showUnattempted.set(false);
    this.type.set('');
    this.result.set('');
    this.progress.set('');
    this.filtersOpen.set(false);
  }
}
