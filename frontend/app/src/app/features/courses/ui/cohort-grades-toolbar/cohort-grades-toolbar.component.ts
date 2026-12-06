import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
  ViewEncapsulation,
} from '@angular/core';
import { RouterLink, UrlTree } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { SearchableSelectComponent } from '../../../../shared/ui/searchable-select/searchable-select.component';

/**
 * Gradebook toolbar, laid out like the participants one: search, a "Filtros" popover (group and challenge),
 * the button that clears them, the link to the submissions page, export button and the cards/list toggle on
 * the first row.
 */
@Component({
  selector: 'app-cohort-grades-toolbar',
  standalone: true,
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericPopover,
    RouterLink,
    GenericSearchField,
    GenericSelect,
    GenericViewToggle,
    SearchableSelectComponent,
    TPipe,
  ],
  template: `
    <section class="toolbar" [attr.aria-label]="'courses.grades.toolbar.label' | t">
      <div class="primary-row">
        <generic-search-field
          class="search"
          [(value)]="search"
          [label]="'courses.grades.toolbar.searchLabel' | t"
          [placeholder]="'courses.grades.toolbar.searchPlaceholder' | t"
          [clearLabel]="'courses.grades.toolbar.clearSearch' | t"
        />

        <div class="filters-group">
          @if (groupOptions().length > 1 || challengeOptions().length > 1) {
            <generic-popover
              [(open)]="filtersOpen"
              [triggerLabel]="filtersButtonLabel()"
              [panelLabel]="'courses.grades.toolbar.filtersTitle' | t"
              placement="bottom"
              alignment="start"
              [width]="340"
            >
              <span popoverTrigger class="filters-trigger">
                <generic-icon name="sliders" [size]="14" label="" />
                {{ 'courses.grades.toolbar.filtersButton' | t }}
                @if (activeFiltersCount() > 0) {
                  <generic-badge tone="primary" size="sm">{{ activeFiltersCount() }}</generic-badge>
                }
              </span>

              <div
                class="filters-panel filters"
                role="group"
                [attr.aria-label]="'courses.grades.toolbar.filters' | t"
              >
                @if (groupOptions().length > 1) {
                  <generic-select
                    [(value)]="groupId"
                    [label]="'courses.grades.toolbar.group' | t"
                    [options]="groupOptions()"
                  />
                }
                @if (challengeOptions().length > 1) {
                  <app-searchable-select
                    class="challenge-searchable"
                    [label]="'courses.grades.toolbar.challenge' | t"
                    [placeholder]="'courses.grades.toolbar.allChallenges' | t"
                    [options]="challengeOptions()"
                    [value]="challengeId()"
                    (valueChange)="onSelectChallengeFilter($event)"
                  />
                }
                <div class="filters-actions">
                  <generic-button variant="secondary" size="sm" (click)="filtersOpen.set(false)">
                    {{ 'common.actions.close' | t }}
                  </generic-button>
                </div>
              </div>
            </generic-popover>
          }
          @if (anyFiltersCount() > 0) {
            <generic-button variant="ghost" size="sm" (click)="clearAll()">
              {{ 'common.actions.clearFilters' | t }} ({{ anyFiltersCount() }})
            </generic-button>
          }
        </div>

        <div class="actions">
          @if (recalculationLink(); as link) {
            <a
              genericButton
              variant="secondary"
              size="sm"
              class="button-content"
              [routerLink]="link"
            >
              <generic-icon name="calculator" [size]="14" label="" />
              {{ 'courses.grades.toolbar.recalculate' | t }}
            </a>
          }
          <generic-button
            variant="ghost"
            size="sm"
            [disabled]="!canExport() || exporting()"
            (click)="onExportClick()"
          >
            <span class="button-content">
              <generic-icon name="folder" [size]="14" label="" />
              {{
                (exporting() ? 'courses.grades.export.exporting' : 'courses.grades.export.button')
                  | t
              }}
            </span>
          </generic-button>
          <generic-view-toggle
            size="control"
            [(mode)]="viewMode"
            [groupLabel]="'courses.grades.toolbar.viewGroup' | t"
            [cardsLabel]="'courses.grades.toolbar.cards' | t"
            [cardsTitle]="'courses.grades.toolbar.cardsTitle' | t"
            [listLabel]="'courses.grades.toolbar.list' | t"
            [listTitle]="'courses.grades.toolbar.listTitle' | t"
          />
        </div>
      </div>
    </section>
  `,
  styleUrl: './cohort-grades-toolbar.component.css',
})
export class CohortGradesToolbarComponent {
  private readonly i18n = inject(I18nPort);

  /** Group options, the first one meaning "every group"; hidden when the cohort has no groups. */
  readonly groupOptions = input.required<GenericSelectOption[]>();
  /** Challenge options, the first one meaning "every challenge"; hidden when there are no challenges. */
  readonly challengeOptions = input.required<GenericSelectOption[]>();
  /** Link to recalculate the grades of the challenge the toolbar filters; null hides it. */
  readonly recalculationLink = input<string | UrlTree | null>(null);
  /** False when the filters leave no student, so there is nothing to export. */
  readonly canExport = input(true);
  /** True while walking roster pages and generating the CSV. */
  readonly exporting = input(false);

  readonly search = model('');
  /** Selected group id, `''` for every group. */
  readonly groupId = model('');
  /** Selected challenge id, `''` for every challenge. The page owns it: every change is emitted. */
  readonly challengeId = input('');
  readonly viewMode = model<ViewMode>('list');

  /** The CSV of the students the filters leave was requested. */
  readonly exportRequested = output();
  /** The challenge filter changed. */
  readonly challengeChange = output<string>();

  /** Whether the filters panel popover is open. */
  readonly filtersOpen = signal(false);

  /** Filters of the popover that differ from their default; the search has its own field. */
  readonly activeFiltersCount = computed(() => {
    let count = 0;
    if (this.groupId()) count++;
    if (this.challengeId()) count++;
    return count;
  });

  /** Everything that narrows the gradebook, the search included: what "clear filters" counts. */
  readonly anyFiltersCount = computed(
    () => this.activeFiltersCount() + (this.search().trim() ? 1 : 0),
  );

  readonly filtersButtonLabel = computed(() => {
    this.i18n.lang();
    const count = this.activeFiltersCount();
    return count > 0
      ? this.i18n.t('courses.grades.toolbar.filtersButtonActive', { count })
      : this.i18n.t('courses.grades.toolbar.filtersButton');
  });

  onExportClick(): void {
    if (!this.exporting() && this.canExport()) {
      this.exportRequested.emit();
    }
  }

  onSelectChallengeFilter(value: string): void {
    // The page owns the filter and writes it back, so the change only has to reach it.
    this.challengeChange.emit(value);
  }

  clearFilters(): void {
    this.groupId.set('');
    this.challengeChange.emit('');
  }

  /** The button beside the funnel: the search and every filter back to their default. */
  clearAll(): void {
    this.search.set('');
    this.clearFilters();
  }
}
