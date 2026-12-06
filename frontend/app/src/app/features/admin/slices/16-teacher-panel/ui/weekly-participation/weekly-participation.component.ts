import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericChartPoint,
  GenericStat,
  GenericTableColumn,
  GenericTableRow,
  GenericText,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { StaffHintComponent } from '../../../../../../core/ui/help-hint/staff-hint.component';

import { DashboardAccessibleChartComponent } from '../../../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import {
  InsightStatus,
  WeekRowView,
  WeeklyFigureKey,
  lastFullWeeks,
  lastWeekParticipation,
  toWeeklyChartPoints,
  toWeeklyFigures,
  weeklyChartCaption,
  weeklyChartName,
  weeklyChartScaleMax,
  weeklyStudentsText,
} from '../../data-access/course-insights';
import { TeacherPanelInsightBlockComponent } from '../insight-block/insight-block.component';

/** Dictionary prefix of the block. */
const KEY = 'admin.teacherPanel.insights.weekly';

/**
 * Height in pixels of the line, of the donut beside it and of every other view of them: the
 * drawing is 239 px tall (the rest is the card of the kit chart and room for a caption of two
 * lines), and the horizontal bars and the tables take the same height and scroll inside it, so
 * neither changing the view nor the two charts side by side move the blocks under them.
 *
 * The text of the kit chart is set in units of its drawing (viewBox 300 x 160, 11 units), so it
 * scales with the drawing: at 239 px the scale stops at 239 / 160 (about 1.49, some 16 px of
 * text) from a drawing about 448 px wide on, and below that width it follows the width (some
 * 10 px on the narrowest column of 18rem).
 */
const WEEKLY_CHART_HEIGHT = 313;

/** Ids of the visible name of each list of cards, one per block on the page. */
let nextLabelId = 0;

/** Fill of the students who took part: the accent the kit draws its series with, like the line. */
const ACTIVE_COLOR = 'var(--accent-primary-fill)';

/** Fill of the students who did not take part: a neutral of the theme, no tone of severity. */
const INACTIVE_COLOR = 'var(--text-muted)';

/** One card of the last full week: a figure, how it moved and what it means. */
interface FigureCard {
  key: WeeklyFigureKey;
  label: string;
  /** The figure, or the "no data" text. */
  value: string;
  /** How it moved against the full week before; empty when it cannot be compared. */
  change: string;
  /** What the figure means, in one sentence: the tooltip of the help button. */
  help: string;
  /** Accessible name of the help button, which names the card. */
  helpLabel: string;
}

/** The donut of the last full week: its slices and its caption. */
interface ParticipationDonut {
  slices: GenericChartPoint[];
  caption: string;
}

/**
 * "Weekly participation". With data it has no card around it, like the summary of the course
 * above: three loose cards with the figures of the last full week (active students, attempts and
 * resolution pace), each against the full week before, and beside them two charts with nothing
 * around them either, each with the view selector of the dashboards (the drawing, other drawings
 * of the same data and an accessible table). A line with the active students of every week, each
 * under a short label, and a donut with how much of the course took part in the last full week:
 * who had activity and who had not, the course in its centre. The donut needs the size of the
 * course, which the page knows; without it, or without a full week, the line takes its room.
 *
 * Which week the cards are about is written above them, a short line that is also the name of
 * their list. A week the period only holds a part of is drawn and labelled like the others under
 * its point, is said partial in words in the caption of the line, in its table and in the name it
 * is announced with, and is never the week of the cards nor of the donut. The line always starts
 * as a line: the platform default view (SYS-09) is categorical and would add up the weeks. Without
 * data (loading, empty, denied, failed) the block is one card as wide as the row that says so.
 */
@Component({
  selector: 'app-teacher-panel-weekly-participation',
  imports: [
    DashboardAccessibleChartComponent,
    GenericStat,
    GenericText,
    StaffHintComponent,
    TeacherPanelInsightBlockComponent,
    TPipe,
  ],
  templateUrl: './weekly-participation.component.html',
  styleUrl: './weekly-participation.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelWeeklyParticipationComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the block has data to draw, or why it has none. */
  readonly status = input.required<InsightStatus>();

  /** Weeks of the period, oldest first. */
  readonly weeks = input<readonly WeekRowView[]>([]);

  /**
   * Students of the course, as the panel lists them: what the active students of a week are a
   * part of. Null when it is not known, and then the donut is not drawn.
   */
  readonly totalStudents = input<number | null>(null);

  /** The teacher asked to read the block again after a failure. */
  readonly retry = output<void>();

  protected readonly chartHeight = WEEKLY_CHART_HEIGHT;

  /** Id of the visible line that names the list of cards. */
  protected readonly lastWeekLabelId = `weekly-last-week-${nextLabelId++}`;

  protected readonly points = computed(() => toWeeklyChartPoints(this.weeks()));

  /** Top of the scale of the line: whole ticks, the busiest week at or under the top one. */
  protected readonly scaleMax = computed(() => weeklyChartScaleMax(this.points()));

  /**
   * How the line writes a count: "20 alumnos" at the top of its axis and on the point the teacher
   * points at or focuses, so the peak says what it counts.
   */
  protected readonly studentsFormat = computed(() => {
    this.i18n.lang();
    return (value: number): string => weeklyStudentsText(value, this.i18n);
  });

  /**
   * Visible caption of the line: what it draws and the days it goes from and to, year included, a
   * partial week at either end said in words.
   */
  protected readonly chartCaption = computed(() => {
    this.i18n.lang();
    return weeklyChartCaption(this.weeks(), this.i18n.t(`${KEY}.chartCaption`), this.i18n);
  });

  /**
   * The table of the line: every week by its full date, a partial one said in words, with its
   * active students. The short labels of the drawing cannot say the year nor which week is partial.
   */
  protected readonly weekTable = computed<{
    columns: GenericTableColumn[];
    rows: GenericTableRow[];
  }>(() => {
    this.i18n.lang();
    return {
      columns: [
        { key: 'week', header: this.i18n.t(`${KEY}.weekColumn`) },
        { key: 'active', header: this.i18n.t(`${KEY}.cards.activeStudents`), align: 'right' },
      ],
      rows: this.weeks().flatMap(week =>
        week.activeStudents === null
          ? []
          : [
              {
                week: week.partial
                  ? this.i18n.t(`${KEY}.chartPartial`, { date: week.label })
                  : week.label,
                active: week.activeStudents,
              },
            ],
      ),
    };
  });

  /** The line as it is announced: every week by its full date, a partial one said in words. */
  protected readonly chartName = computed(() => {
    this.i18n.lang();
    return weeklyChartName(this.weeks(), this.i18n.t(`${KEY}.chartCaption`), this.i18n);
  });

  /**
   * The donut of the last full week, or null when the share cannot be told (the size of the
   * course is unknown, or the period holds no full week with its active students).
   */
  protected readonly participation = computed<ParticipationDonut | null>(() => {
    this.i18n.lang();
    const share = lastWeekParticipation(this.weeks(), this.totalStudents());
    if (share === null) {
      return null;
    }
    return {
      slices: [
        {
          label: this.i18n.t(`${KEY}.participation.active`),
          value: share.active,
          color: ACTIVE_COLOR,
        },
        {
          label: this.i18n.t(`${KEY}.participation.inactive`),
          value: share.inactive,
          color: INACTIVE_COLOR,
        },
      ],
      caption: this.i18n.t(`${KEY}.participation.caption`, { date: share.week.label }),
    };
  });

  /**
   * Line above the cards, also the name of their list: that they are about the last full week,
   * and which one when the period holds one.
   */
  protected readonly lastWeekName = computed(() => {
    this.i18n.lang();
    const title = this.i18n.t(`${KEY}.lastWeekTitle`);
    const { last } = lastFullWeeks(this.weeks());
    return last ? `${title}: ${this.i18n.t(`${KEY}.weekOf`, { date: last.label })}` : title;
  });

  /** The cards of the last full week, in the order they are read. */
  protected readonly figures = computed<FigureCard[]>(() => {
    this.i18n.lang();
    return toWeeklyFigures(this.weeks(), this.i18n).map(figure => {
      const label = this.i18n.t(`${KEY}.cards.${figure.key}`);
      return {
        ...figure,
        label,
        help: this.i18n.t(`${KEY}.help.${figure.key}`),
        helpLabel: this.i18n.t('admin.teacherPanel.summary.helpLabel', { card: label }),
      };
    });
  });
}
