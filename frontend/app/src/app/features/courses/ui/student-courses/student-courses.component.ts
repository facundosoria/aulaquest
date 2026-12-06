import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericCourseCard,
  GenericEmptyState,
  GenericIcon,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
  GenericTabItem,
  GenericTabs,
  GenericText,
  GenericTitle,
  GenericViewToggle,
  type ViewMode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { courseTermLabel } from '../../data-access/course-term';
import {
  getCourseAccessTimestamps,
  recordCourseAccess,
} from '../../data-access/course-access.util';
import {
  StudentCourse,
  StudentCourseSort,
  StudentCourseTab,
  courseCategoryOf,
  filterStudentCourses,
  hasXpMetrics,
  xpPercent,
} from '../../data-access/student-courses.models';

/**
 * Student "Mis Cursos" screen section.
 *
 * Presentational: owns only toolbar UI state (tab, sort, search) and renders
 * the matching course cards (`screen-cursos-alumno` mock). Emits the picked
 * course cohort id; anything else stays in the container.
 */
@Component({
  selector: 'app-student-courses',
  standalone: true,
  imports: [
    VisionColorPipe,
    GenericEmptyState,
    GenericIcon,
    GenericSearchField,
    GenericTabs,
    GenericText,
    GenericTitle,
    GenericSelect,
    GenericViewToggle,
    HelpHintComponent,
    GenericCourseCard,
    TPipe,
  ],
  template: `
    <div class="page-head">
      <div>
        <div class="title-row">
          <generic-title [level]="1">{{ 'courses.list.title' | t }}</generic-title>
          <app-help-hint [topic]="help.studentCourses" />
        </div>
        <generic-text [muted]="true">{{ 'courses.student.subtitles.' + tab() | t }}</generic-text>
      </div>
    </div>

    <nav class="tabs-nav" [attr.aria-label]="'courses.student.tabsAria' | t">
      <generic-tabs [tabs]="tabs()" [activeId]="tab()" (activeIdChange)="onTabChange($event)" />
    </nav>

    <div class="toolbar">
      <div class="toolbar-left">
        <generic-search-field
          class="toolbar-search"
          [label]="'courses.student.searchLabel' | t"
          [placeholder]="'courses.student.searchPlaceholder' | t"
          [clearLabel]="'courses.list.searchClear' | t"
          [(value)]="search"
        />
        <div class="toolbar-sort">
          <generic-select
            [label]="'courses.list.sortAria' | t"
            [options]="sortOptions()"
            [value]="sort()"
            (valueChange)="onSortChange($event)"
          />
        </div>
      </div>
      <generic-view-toggle
        [groupLabel]="'courses.list.view.group' | t"
        [cardsLabel]="'courses.list.view.cards' | t"
        [cardsTitle]="'courses.list.view.cardsTitle' | t"
        [listLabel]="'courses.list.view.list' | t"
        [listTitle]="'courses.list.view.listTitle' | t"
        [(mode)]="view"
      />
    </div>

    @if (visible().length === 0) {
      <generic-empty-state
        [title]="'courses.student.emptyTitle' | t"
        [description]="'courses.student.emptyDescription' | t"
      />
    } @else if (view() === 'list') {
      <div class="courses-rows" aria-live="polite">
        @for (card of cards(); track card.course.id) {
          <div
            class="student-course-row"
            [style.--accent-primary-fill]="(card.course.color | visionColor) ?? card.fallbackColor"
          >
            @if (card.course.stats; as stats) {
              @if (stats.level !== undefined && stats.level !== null) {
                <div class="row-level">
                  <span class="row-level-label">{{ 'courses.student.card.level' | t }}</span>
                  <span class="row-level-number">{{ stats.level }}</span>
                </div>
              }
            }

            <div class="row-main">
              <h2 class="course-name">
                <a
                  class="course-link"
                  [href]="'/courses/' + card.course.id"
                  (click)="openCard($event, card.course.id)"
                >
                  {{ card.course.name }}
                </a>
              </h2>
              <p class="dates">{{ periodOf(card.course.startDate, card.course.endDate) }}</p>
            </div>

            @if (card.progress !== null && card.progressLabel) {
              <div class="row-progress">
                <div
                  class="bar"
                  role="progressbar"
                  [attr.aria-valuenow]="card.progress"
                  aria-valuemin="0"
                  aria-valuemax="100"
                  [attr.aria-valuetext]="card.progressLabel"
                  [attr.aria-label]="
                    'courses.student.card.progressAria' | t: { course: card.course.name }
                  "
                >
                  <span class="track" aria-hidden="true">
                    <span class="fill" [style.width.%]="card.progress"></span>
                  </span>
                </div>
                <p class="caption">{{ card.progressLabel }}</p>
              </div>
            }

            @if (card.course.stats; as stats) {
              @if (
                stats.lives !== null &&
                stats.lives !== undefined &&
                stats.maxLives !== null &&
                stats.maxLives !== undefined
              ) {
                <span
                  class="row-lives"
                  role="img"
                  [attr.aria-label]="
                    ('courses.courseCard.lives' | t) + ': ' + stats.lives + '/' + stats.maxLives
                  "
                >
                  <generic-icon class="heart" name="heart" [size]="16" />
                  <span aria-hidden="true">{{ stats.lives }}/{{ stats.maxLives }}</span>
                </span>
              }
            }

            <generic-icon name="chevron" [size]="16" class="row-chevron" />
          </div>
        }
      </div>
    } @else {
      <div class="courses-grid" aria-live="polite">
        @for (card of cards(); track card.course.id) {
          <!-- Same card as the home: the course colour, or a kit category fixed by the course id.
               ui-kit#425: level is required, so a course without stats shows level 0 until the
               card accepts null. -->
          <generic-course-card
            [style.--accent-primary-fill]="(card.course.color | visionColor) ?? card.fallbackColor"
            [headingLevel]="2"
            [title]="card.course.name"
            [dates]="periodOf(card.course.startDate, card.course.endDate)"
            [level]="card.course.stats?.level ?? 0"
            [progress]="card.progress"
            [progressLabel]="card.progressLabel"
            [lives]="card.course.stats?.lives ?? null"
            [maxLives]="card.course.stats?.maxLives ?? null"
            [href]="'/courses/' + card.course.id"
            [levelLabel]="'courses.student.card.level' | t"
            [progressAriaLabel]="
              'courses.student.card.progressAria' | t: { course: card.course.name }
            "
            [livesLabel]="'courses.courseCard.lives' | t"
            (opened)="openCard($event, card.course.id)"
          />
        }
      </div>
    }
  `,
  styles: `
    :host {
      display: block;
    }

    .page-head {
      display: flex;
      align-items: flex-end;
      justify-content: space-between;
      gap: 1.5rem;
      flex-wrap: wrap;
      margin: 1rem 0 1.25rem;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }

    .tabs-nav {
      margin-bottom: 1rem;
    }

    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      justify-content: space-between;
      gap: 0.75rem;
      padding: 0.75rem 1rem;
      margin-bottom: 1.75rem;
      background: var(--tpi-surface);
      border: var(--border-width) solid var(--tpi-border);
      border-radius: var(--radius-card);
    }

    .toolbar-left {
      display: flex;
      flex: 1 1 auto;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: 0.75rem;
      min-width: 0;
    }

    .toolbar-search {
      flex: 1 1 15rem;
      max-width: 20rem;
    }

    .toolbar-sort {
      flex: 0 1 14rem;
    }

    /* Kit grid for course cards; every row is as tall as its tallest card, so all match. */
    .courses-grid {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(min(22rem, 100%), 1fr));
      grid-auto-rows: 1fr;
      gap: var(--space-4);
      min-width: 0;
    }

    /* TODO(ui-kit#425): the grid host stretches the kit's inner card to the row height until the
       card fills its container itself. The level text takes the course colour too (public card
       tokens). */
    .courses-grid generic-course-card {
      --accent-primary-text: var(--accent-primary-fill);

      display: grid;
      min-width: 0;
      overflow-wrap: anywhere;
    }

    .courses-rows {
      display: grid;
      gap: 0.75rem;
      min-width: 0;
    }

    .student-course-row {
      box-sizing: border-box;
      position: relative;
      display: flex;
      align-items: center;
      gap: 1.25rem;
      padding: 1rem 1.25rem;
      border-radius: var(--radius-card);
      background-color: color-mix(in srgb, var(--accent-primary-fill) 16%, var(--bg-surface));
      border: 1px solid color-mix(in srgb, var(--accent-primary-fill) 35%, var(--border-subtle));
      box-shadow: var(--shadow-card);
      font-family: var(--font-ui);
      transition: box-shadow var(--duration-fast) ease;
      cursor: pointer;
    }

    .student-course-row:hover,
    .student-course-row:focus-within {
      box-shadow:
        var(--shadow-card),
        0 0 0 3px var(--focus-glow);
    }

    .row-level {
      flex: none;
      box-sizing: border-box;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      width: 52px;
      height: 52px;
      border: 2px solid var(--accent-primary-fill);
      border-radius: 0;
      background: var(--bg-surface);
      color: var(--accent-primary-fill);
    }

    :host-context([data-appearance='sober']) .row-level {
      border-radius: var(--radius-card);
    }

    .row-level-label {
      font-size: var(--fs-micro);
      font-weight: 500;
      line-height: 1.2;
      text-transform: uppercase;
    }

    .row-level-number {
      font-size: var(--fs-title-2);
      font-weight: 700;
      line-height: 1.2;
      text-align: center;
    }

    .row-main {
      flex: 1 1 14rem;
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: 4px;
    }

    .course-link {
      color: inherit;
      text-decoration: none;
    }

    .course-link::after {
      content: '';
      position: absolute;
      inset: 0;
      border-radius: var(--radius-card);
    }

    .course-link:focus-visible {
      outline: none;
    }

    .student-course-row .course-name {
      margin: 0;
      font-size: var(--fs-title-3);
      font-weight: 600;
      color: var(--text-primary);
    }

    .student-course-row .dates {
      margin: 0;
      font-size: var(--fs-small);
      color: var(--text-secondary);
    }

    .row-progress {
      flex: 1 1 12rem;
      max-width: 16rem;
      display: flex;
      flex-direction: column;
      gap: 4px;
    }

    .row-progress .bar {
      display: block;
    }

    .row-progress .track {
      display: block;
      height: 6px;
      border-radius: 3px;
      background: var(--bg-surface);
      overflow: hidden;
    }

    .row-progress .fill {
      display: block;
      height: 100%;
      background: var(--accent-primary-fill);
    }

    .row-progress .caption {
      margin: 0;
      font-size: var(--fs-micro);
      font-weight: 500;
      color: var(--text-secondary);
    }

    .row-lives {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      font-size: var(--fs-small);
      font-weight: 600;
      color: var(--text-primary);
      flex-shrink: 0;
    }

    .row-lives .heart {
      color: var(--urgent);
    }

    .row-chevron {
      color: var(--text-secondary);
      flex-shrink: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentCoursesComponent {
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly i18n = inject(I18nPort);

  readonly courses = input.required<readonly StudentCourse[]>();
  readonly enterLabel = input.required<string>();
  readonly opened = output<string>();

  readonly tab = model<StudentCourseTab>('active');
  readonly sort = model<StudentCourseSort>('recent');
  readonly search = model('');
  readonly view = model<ViewMode>('cards');

  readonly sortOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'recent', label: this.i18n.t('courses.list.sortRecent') },
      { value: 'name', label: this.i18n.t('courses.list.sortName') },
    ];
  });

  onSortChange(value: string): void {
    if (value === 'recent' || value === 'name') {
      this.sort.set(value);
    }
  }

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return (['active', 'history', 'all'] as const).map(id => ({
      id,
      label: this.i18n.t(`courses.student.tabs.${id}`),
    }));
  });

  readonly visible = computed(() =>
    filterStudentCourses(
      this.courses(),
      this.tab(),
      this.sort(),
      getCourseAccessTimestamps(),
      this.i18n.locale(),
    ),
  );

  /** What each course card shows, worked out once per change of the list or the language. */
  protected readonly cards = computed(() =>
    this.visible().map(course => {
      const stats = course.stats;
      const metrics = stats && hasXpMetrics(stats) ? stats : null;
      return {
        course,
        fallbackColor: `var(--category-${courseCategoryOf(course.id)})`,
        progress: metrics ? xpPercent(metrics) : 0,
        progressLabel: metrics
          ? this.i18n.t('courses.student.card.progress', {
              percent: xpPercent(metrics),
              xp: Math.max(0, (metrics.levelXp ?? 0) - (metrics.currentXp ?? 0)),
            })
          : '',
      };
    }),
  );

  protected periodOf(startDate: string, endDate: string): string {
    return courseTermLabel(startDate, endDate, this.i18n);
  }

  protected openCard(event: MouseEvent, courseId: string): void {
    if (!this.isPlainClick(event)) {
      // A new tab still counts as a visit, so the "recent" order sees it.
      recordCourseAccess(courseId);
      return;
    }
    event.preventDefault();
    this.opened.emit(courseId);
  }

  /** A plain click stays in the app; a click with a modifier key keeps the browser behaviour. */
  private isPlainClick(event: MouseEvent): boolean {
    return !(
      event.button !== 0 ||
      event.ctrlKey ||
      event.metaKey ||
      event.shiftKey ||
      event.altKey
    );
  }

  onTabChange(value: string): void {
    if (value === 'active' || value === 'history' || value === 'all') {
      this.tab.set(value);
    }
  }
}
