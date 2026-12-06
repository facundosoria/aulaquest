import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericEmptyState,
  GenericSearchField,
  GenericSelect,
  GenericTitle,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  TimelineActivity,
  TimelineFilter,
  TimelineSort,
  TimelineStatus,
  filterTimelineActivities,
} from '../../data-access/dashboard-home.models';

const STATUS_TONE: Record<TimelineStatus, Extract<Tone, 'danger' | 'gold' | 'neutral'>> = {
  overdue: 'danger',
  urgent: 'gold',
  open: 'neutral',
};

/**
 * Deadline timeline of the student home.
 *
 * Presentational: owns only toolbar UI state (filter, sort, search) and
 * renders the matching activities (mock `student-timeline-list`). Without
 * activities it shows only an empty state. Deadline actions navigate to the
 * challenges list; deep links arrive with the real backend contract.
 */
@Component({
  selector: 'app-home-timeline',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericEmptyState,
    GenericSearchField,
    GenericSelect,
    GenericTitle,
    TPipe,
  ],
  template: `
    <section class="timeline" aria-labelledby="timeline-heading">
      <div class="timeline-head">
        <generic-title [level]="3" id="timeline-heading">
          {{ 'dashboard.timeline.title' | t }}
        </generic-title>
        @if (activities().length > 0) {
          <div class="timeline-toolbar">
            <generic-search-field
              [label]="'dashboard.timeline.searchLabel' | t"
              [placeholder]="'dashboard.timeline.searchPlaceholder' | t"
              [clearLabel]="'dashboard.timeline.clearSearch' | t"
              size="sm"
              [(value)]="search"
            />
            <generic-select
              [label]="'dashboard.timeline.filterLabel' | t"
              [options]="filterOptions()"
              [value]="filter()"
              (valueChange)="onFilterChange($event)"
            />
            <generic-select
              [label]="'dashboard.timeline.sortLabel' | t"
              [options]="sortOptions()"
              [value]="sort()"
              (valueChange)="onSortChange($event)"
            />
          </div>
        }
      </div>

      @if (activities().length === 0) {
        <generic-empty-state
          [title]="'dashboard.timeline.emptyTitle' | t"
          [description]="'dashboard.timeline.emptyDescription' | t"
        />
      } @else if (visible().length === 0) {
        <generic-empty-state
          [title]="'dashboard.timeline.noMatchTitle' | t"
          [description]="'dashboard.timeline.noMatchDescription' | t"
        >
          <generic-button action variant="ghost" size="sm" (click)="clearFilters()">
            {{ 'dashboard.timeline.clearFilters' | t }}
          </generic-button>
        </generic-empty-state>
      } @else {
        <ol class="timeline-list">
          @for (activity of visible(); track activity.id) {
            <li>
              <generic-card padding="md">
                <article class="timeline-item">
                  <p class="timeline-date">{{ activity.dateLabel }}</p>
                  <div class="timeline-badges">
                    <generic-badge [tone]="statusTone(activity.status)" size="sm">
                      {{ activity.statusLabel }}
                    </generic-badge>
                    <generic-badge tone="neutral" size="sm">{{ activity.kind }}</generic-badge>
                  </div>
                  <h3 class="timeline-title">{{ activity.title }}</h3>
                  <p class="timeline-course">{{ activity.courseName }}</p>
                  <p class="timeline-reward">{{ activity.reward }}</p>
                  <div class="timeline-foot">
                    <a genericButton variant="primary" size="sm" routerLink="/courses">
                      {{ activity.actionLabel }}
                    </a>
                  </div>
                </article>
              </generic-card>
            </li>
          }
        </ol>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }

    .timeline-head {
      display: grid;
      gap: 0.75rem;
      margin-bottom: 0.75rem;
    }

    .timeline-toolbar {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
      align-items: flex-end;
    }

    .timeline-list {
      display: grid;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .timeline-item {
      display: grid;
      gap: 0.35rem;
    }

    .timeline-date,
    .timeline-course,
    .timeline-reward {
      margin: 0;
      font-size: 0.875rem;
    }

    .timeline-date {
      color: var(--tpi-text-secondary);
    }

    .timeline-badges {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .timeline-title {
      margin: 0;
      font-size: 1rem;
    }

    .timeline-course {
      color: var(--tpi-text-secondary);
    }

    .timeline-foot {
      display: flex;
      justify-content: flex-end;
      margin-top: 0.25rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeTimelineComponent {
  readonly activities = input.required<readonly TimelineActivity[]>();

  readonly filter = signal<TimelineFilter>('');
  readonly sort = signal<TimelineSort>('date');
  readonly search = signal('');

  private readonly i18n = inject(I18nPort);

  readonly filterOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('dashboard.timeline.filterAll') },
      { value: 'overdue', label: this.i18n.t('dashboard.timeline.filterOverdue') },
      { value: 'upcoming', label: this.i18n.t('dashboard.timeline.filterUpcoming') },
    ];
  });

  readonly sortOptions = computed(() => {
    this.i18n.lang();
    return [
      { value: 'date', label: this.i18n.t('dashboard.timeline.sortDate') },
      { value: 'course', label: this.i18n.t('dashboard.timeline.sortCourse') },
    ];
  });

  readonly visible = computed(() =>
    filterTimelineActivities(
      this.activities(),
      this.filter(),
      this.sort(),
      this.search(),
      this.i18n.locale(),
    ),
  );

  onFilterChange(value: string): void {
    if (value === '' || value === 'overdue' || value === 'upcoming') {
      this.filter.set(value);
    }
  }

  /** Back to every activity: no deadline filter and an empty search. */
  clearFilters(): void {
    this.filter.set('');
    this.search.set('');
  }

  onSortChange(value: string): void {
    if (value === 'date' || value === 'course') {
      this.sort.set(value);
    }
  }

  statusTone(status: TimelineStatus): Extract<Tone, 'danger' | 'gold' | 'neutral'> {
    return STATUS_TONE[status];
  }
}
