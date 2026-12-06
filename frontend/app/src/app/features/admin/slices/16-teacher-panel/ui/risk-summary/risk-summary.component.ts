import { ChangeDetectionStrategy, Component, computed, input, inject } from '@angular/core';

import { ArcadeTone, GenericChartPoint, GenericStat } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { StaffHintComponent } from '../../../../../../core/ui/help-hint/staff-hint.component';

import { DashboardAccessibleChartComponent } from '../../../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import { RiskLevel } from '../../../../data-access/reports.models';
import {
  RISK_LEVELS_BY_SEVERITY,
  approvalRateLabel,
  countAtLevel,
} from '../../data-access/teacher-panel.models';
import { riskWords } from '../../data-access/teacher-panel.view';

/** Dictionary prefix of the summary. */
const KEY = 'admin.teacherPanel.summary';

/**
 * Fill of each slice of the risk donut: the tone of its severity, with the fill tokens the kit
 * chart draws its own series with. The text tones are not fills: `--accent-gold` is the color of
 * the text in the light themes, so a slice painted with it would be almost black.
 */
const LEVEL_COLORS: Readonly<Record<RiskLevel, string>> = {
  RED: 'var(--accent-danger-fill)',
  YELLOW: 'var(--accent-gold-semantic-fill)',
  GREEN: 'var(--accent-success-fill)',
};

/**
 * Fill of the slice of the students whose risk is not computed yet: the neutral of the kit chart
 * palette, no tone, it is no level. A slate grey beside the amber of the medium level in every
 * theme, and the legend names each slice in words.
 */
const NOT_COMPUTED_COLOR = 'var(--text-muted)';

/**
 * Height in px of the whole chart, under its heading, whichever view is shown. The donut is drawn
 * at 240 of them (the rest is its card and room for a caption of two lines), centred, so it is
 * large enough to read and does not grow with the screen, and the other views (horizontal bars,
 * accessible table) take the same height and scroll inside it, so changing the view does not move
 * what is under the chart.
 */
const CHART_HEIGHT = 314;

/** One card beside the donut: a figure, its name and what it means. */
interface SummaryCard {
  /** Stable name of the card, also the key of its label and of its help text in the dictionary. */
  key: 'approvalRate' | 'worsened' | 'improved';
  label: string;
  value: string | number;
  tone: ArcadeTone;
  /** What the figure means, in one sentence: the tooltip of the help button. */
  help: string;
  /** Accessible name of the help button, which names the card. */
  helpLabel: string;
}

/** What one risk level means, for the help of the donut. */
interface RiskLevelHelp {
  level: RiskLevel;
  /** The level in words, as the legend of the donut names it. */
  name: string;
  /** What puts a student in the level, in one sentence. */
  text: string;
}

/**
 * Course aggregates of the teacher panel (HU12), side by side. On the left, in two thirds of the
 * row, a donut with how many students sit at each risk level: the students of the course in its
 * centre and every level named in words in its legend, so the color is never the only way to tell
 * them apart. The donut comes with the view selector of the dashboards (donut, bars and an
 * accessible table), and the help of its levels sits beside its heading. On the right, in the
 * other third, three cards: the approval rate of the course and how many students got worse or
 * better. What each one means is said by a help button in its top corner, the same one the tables
 * of the kit draw in their headers.
 */
@Component({
  selector: 'app-teacher-panel-risk-summary',
  imports: [DashboardAccessibleChartComponent, GenericStat, StaffHintComponent, TPipe],
  templateUrl: './risk-summary.component.html',
  styleUrl: './risk-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherPanelRiskSummaryComponent {
  private readonly i18n = inject(I18nPort);

  /** Students per risk level, as the backend aggregates them. */
  readonly distribution = input.required<Partial<Record<RiskLevel, number>>>();

  /** Students of the course. */
  readonly total = input.required<number>();

  /** Approval rate of the course in percent, or null when it cannot be computed. */
  readonly approvalRate = input.required<number | null>();

  /** Students whose risk got worse since the previous computation. */
  readonly worsened = input(0);

  /** Students whose risk got better since the previous computation. */
  readonly improved = input(0);

  protected readonly chartHeight = CHART_HEIGHT;

  protected readonly approvalText = computed(() => {
    this.i18n.lang();
    return approvalRateLabel(this.approvalRate(), this.i18n);
  });

  /**
   * Slices of the donut, most severe first. Every level is listed, also the ones nobody is in, so
   * the legend always names the three. A student whose risk is not computed yet is in the course
   * but in no level: those go in a slice of their own, so the centre of the donut is the students
   * of the course and not only the ones with a level.
   */
  protected readonly riskSlices = computed<GenericChartPoint[]>(() => {
    this.i18n.lang();
    const levels = RISK_LEVELS_BY_SEVERITY.map(level => ({
      label: riskWords(level, this.i18n),
      value: countAtLevel({ riskDistribution: this.distribution() }, level),
      color: LEVEL_COLORS[level],
    }));
    const notComputed = this.total() - levels.reduce((sum, slice) => sum + slice.value, 0);
    return notComputed > 0
      ? [
          ...levels,
          { label: riskWords(null, this.i18n), value: notComputed, color: NOT_COMPUTED_COLOR },
        ]
      : levels;
  });

  /** Heading of the donut, with the help of the levels beside it. */
  protected readonly riskChartTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY}.chartTitle`);
  });

  /** Visible caption of the donut. */
  protected readonly riskChartCaption = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY}.chartCaption`);
  });

  /**
   * What the number in the centre of the donut counts. The kit draws there the sum of the slices,
   * and the slices are the levels of the backend aggregate, so the help names that sum. When the
   * aggregate counts more students than the panel lists (it was computed over another set, e.g.
   * before some students left), the help says both numbers instead of calling the centre "the
   * students listed": the centre and its help never contradict each other, and no slice is made up
   * or cut to make them agree.
   */
  protected readonly studentsHelp = computed(() => {
    this.i18n.lang();
    const counted = this.riskSlices().reduce((sum, slice) => sum + slice.value, 0);
    const listed = this.total();
    return counted === listed
      ? this.i18n.t(`${KEY}.help.students`)
      : this.i18n.t(`${KEY}.help.studentsAggregate`, { counted, listed });
  });

  /** What each level means, most severe first: the help of the donut. */
  protected readonly riskHelp = computed<RiskLevelHelp[]>(() => {
    this.i18n.lang();
    return RISK_LEVELS_BY_SEVERITY.map(level => ({
      level,
      name: riskWords(level, this.i18n),
      text: this.i18n.t(`${KEY}.help.${level}`),
    }));
  });

  /** Accessible name of the help button of the donut. */
  protected readonly riskHelpLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY}.riskHelpLabel`);
  });

  /** The cards beside the donut, in the order they are read. */
  protected readonly cards = computed<SummaryCard[]>(() => {
    this.i18n.lang();
    const card = (
      key: SummaryCard['key'],
      value: string | number,
      tone: ArcadeTone,
    ): SummaryCard => {
      const label = this.i18n.t(`${KEY}.${key}`);
      return {
        key,
        label,
        value,
        tone,
        help: this.i18n.t(`${KEY}.help.${key}`),
        helpLabel: this.i18n.t(`${KEY}.helpLabel`, { card: label }),
      };
    };
    return [
      card('approvalRate', this.approvalText(), 'primary'),
      card('worsened', this.worsened(), 'danger'),
      card('improved', this.improved(), 'success'),
    ];
  });
}
