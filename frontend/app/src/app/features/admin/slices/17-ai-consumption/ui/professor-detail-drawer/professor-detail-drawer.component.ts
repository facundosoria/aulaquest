import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericDataItem, GenericDataList, GenericDrawer, GenericEmptyState } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';

import { courseLabelOf, moneyOf } from '../../data-access/ai-consumption-format';
import { ConsumptionProblem } from '../../data-access/consumption-error';
import { formatPercent } from '../../data-access/decimal-usd';
import { ProfessorDetail } from '../../data-access/professor-detail';
import { ConsumptionStateComponent } from '../consumption-state/consumption-state.component';

/** Prefix of the translation keys of the drawer. */
const KEYS = 'admin.aiConsumption.users.professors.drawer';

/** One course of the breakdown, with every label already written. */
interface CourseLine {
  courseCohortId: string;
  name: string;
  cost: string;
  /** Share of the professor's cost; empty when it cannot be told (a zero total). */
  share: string;
  usage: string;
}

/**
 * Detail of one professor ("Ver detalle" of the Profesores tab), in a right drawer so the table
 * stays in sight. It shows the professor's totals and what each course took of them. llm-service
 * only brings totals per user and course, so the monthly history section is hidden
 * (`showMonthlyHistory`) until there is a month-by-month breakdown to show. The
 * page fetches the rows; this component only lays them out (loading and failures go through the
 * shared consumption state, with its retry).
 */
@Component({
  selector: 'app-professor-detail-drawer',
  standalone: true,
  imports: [
    ConsumptionStateComponent,
    GenericDataList,
    GenericDrawer,
    GenericEmptyState,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-drawer
      [open]="open()"
      side="right"
      size="md"
      [title]="professorName()"
      [subtitle]="'admin.aiConsumption.users.professors.drawer.subtitle' | t"
      [closeLabel]="'admin.aiConsumption.users.professors.drawer.close' | t"
      (closed)="closed.emit()"
    >
      <app-consumption-state
        [loading]="loading()"
        [problem]="problem()"
        [empty]="!detail()"
        [emptyTitleKey]="'admin.aiConsumption.users.professors.drawer.emptyTitle'"
        [emptyDescriptionKey]="'admin.aiConsumption.users.professors.drawer.emptyDescription'"
        (retry)="retry.emit()"
      >
        @if (detail(); as current) {
          <div class="detail">
            <section class="block" aria-labelledby="professor-detail-totals">
              <h3 id="professor-detail-totals" class="block-title">
                {{ 'admin.aiConsumption.users.professors.drawer.totals' | t }}
              </h3>
              <generic-data-list [items]="totals()" />
            </section>

            <section class="block" aria-labelledby="professor-detail-courses">
              <h3 id="professor-detail-courses" class="block-title">
                {{ 'admin.aiConsumption.users.professors.drawer.byCourse' | t }}
              </h3>
              <ul class="courses">
                @for (line of courseLines(); track line.courseCohortId) {
                  <li class="course">
                    <div class="course-head">
                      <span class="course-name">
                        {{ line.name }}
                      </span>
                      <span class="course-cost">{{ line.cost }}</span>
                    </div>
                    <p class="course-meta">
                      @if (line.share) {
                        <span>{{ line.share }}</span>
                        <span aria-hidden="true">·</span>
                      }
                      <span>{{ line.usage }}</span>
                    </p>
                  </li>
                }
              </ul>
            </section>

            <!-- Off until llm-service has a month-by-month breakdown: see showMonthlyHistory. -->
            @if (showMonthlyHistory()) {
              <section class="block" aria-labelledby="professor-detail-history">
                <h3 id="professor-detail-history" class="block-title">
                  {{ 'admin.aiConsumption.users.professors.drawer.history' | t }}
                </h3>
                <generic-empty-state
                  [title]="'admin.aiConsumption.users.professors.drawer.historyPendingTitle' | t"
                  [description]="
                    'admin.aiConsumption.users.professors.drawer.historyPendingDescription' | t
                  "
                />
              </section>
            }
          </div>
        }
      </app-consumption-state>
    </generic-drawer>
  `,
  styleUrl: './professor-detail-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProfessorDetailDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  /**
   * Whether the "Historial mensual" section is shown. Off by default: llm-service has no monthly
   * endpoint per professor, so the section was only a placeholder in plain sight. Bind it to true
   * from the page once that data exists.
   */
  readonly showMonthlyHistory = input(false);

  /** Whether the drawer is on display. */
  readonly open = input(false);

  /** Name of the professor (or the "unnamed" text); also the drawer's accessible name. */
  readonly professorName = input('');

  /** Totals and breakdown of the professor; null while nothing answered or when no row matched. */
  readonly detail = input<ProfessorDetail | null>(null);

  /** Whether the rows of the professor are still loading. */
  readonly loading = input(false);

  /** Failure of the request of the rows, when there is one. */
  readonly problem = input<ConsumptionProblem | null>(null);

  /** Resolved course names by id, when the caller has them. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Emits when the drawer closes (close button, Esc or backdrop). */
  readonly closed = output<void>();

  /** Emits when the admin retries a failed request. */
  readonly retry = output<void>();

  /** Totals of the professor as label and value pairs. */
  readonly totals = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const detail = this.detail();
    if (!detail) {
      return [];
    }
    const locale = this.i18n.locale();
    const numbers = { format: (n: number): string => this.regionalFormat.number(n) };
    return [
      {
        label: this.t('cost'),
        value: detail.consumedUsd === null ? null : moneyOf(detail.consumedUsd, locale),
      },
      { label: this.t('calls'), value: numbers.format(detail.calls) },
      { label: this.t('tokens'), value: numbers.format(detail.tokens) },
      { label: this.t('courses'), value: numbers.format(detail.courses.length) },
    ];
  });

  /** One line per course, with its share of the professor's total. */
  readonly courseLines = computed<CourseLine[]>(() => {
    this.i18n.lang();
    const locale = this.i18n.locale();
    const numbers = { format: (n: number): string => this.regionalFormat.number(n) };
    const names = this.courseNames();
    const unnamed = this.i18n.t('admin.aiConsumption.users.courseUnnamed');
    return (this.detail()?.courses ?? []).map(course => ({
      courseCohortId: course.courseCohortId,
      name: courseLabelOf(course.courseCohortId, names, unnamed),
      cost: moneyOf(course.consumedUsd, locale),
      // With a zero total there is no share to tell; an empty label hides it.
      share:
        course.sharePct === null
          ? ''
          : this.i18n.t(`${KEYS}.share`, { percent: formatPercent(course.sharePct, locale) }),
      usage: this.i18n.t(`${KEYS}.usage`, {
        calls: numbers.format(course.calls),
        tokens: numbers.format(course.tokens),
      }),
    }));
  });

  private t(key: string): string {
    return this.i18n.t(`${KEYS}.${key}`);
  }
}
