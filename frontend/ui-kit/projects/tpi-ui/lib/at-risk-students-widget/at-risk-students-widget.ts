import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericButtonStyle } from '../button/button-style';
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Supported bento sizes for {@link GenericStudentsAtRiskWidget}. */
export type GenericAtRiskSize = '1x1' | '2x1';

/** Current risk tier of a student. */
export type GenericRiskLevel = 'high' | 'medium';

/** Previous risk tier used to compute trend labels (`Empeoró` / `Mejoró`). */
export type GenericPreviousRiskLevel = 'high' | 'medium' | 'low';

/** One student at risk, shown in {@link GenericStudentsAtRiskWidget} (`API_WIDGETS.md` §10). */
export interface GenericAtRiskStudent {
  /** Stable student identifier emitted by `(notify)`. */
  readonly id: string;
  /** Student full name. */
  readonly name: string;
  /** Course name. */
  readonly course: string;
  /** Current risk tier (`'high'` sorted ahead of `'medium'`). */
  readonly risk: GenericRiskLevel;
  /** Optional previous tier used to surface `"Empeoró"` or `"Mejoró"`. */
  readonly previousRisk?: GenericPreviousRiskLevel;
  /** Remaining lives (`0..maxLives`). */
  readonly lives: number;
  /** Maximum lives configured for the course. */
  readonly maxLives: number;
  /** Last recorded student activity date. */
  readonly lastActivityAt: Date;
  /** Student attendance percentage, shown in `--warn` only when below `attendanceMinimum`. */
  readonly attendancePercent?: number;
}

const RISK_RANK: Readonly<Record<GenericPreviousRiskLevel, number>> = {
  low: 0,
  medium: 1,
  high: 2,
};

function normalizeAtRiskSize(
  value: GenericAtRiskSize | GenericWidgetLayout | GenericWidgetSize,
): GenericAtRiskSize {
  if (value === '1x1' || value === 'mini') return '1x1';
  return '2x1';
}

function formatActivityAge(date: Date, now: Date): string {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) return '';
  const days = Math.max(0, Math.floor((now.getTime() - date.getTime()) / 86_400_000));
  if (days === 0) return 'Activo hoy';
  if (days === 1) return 'Activo ayer';
  return `Activo hace ${days} días`;
}

function computeTrend(
  current: GenericRiskLevel,
  previous?: GenericPreviousRiskLevel,
): 'worsened' | 'improved' | null {
  if (!previous) return null;
  if (RISK_RANK[current] > RISK_RANK[previous]) return 'worsened';
  if (RISK_RANK[current] < RISK_RANK[previous]) return 'improved';
  return null;
}

/**
 * Professor-home bento widget for students at risk, including low-attendance alerts (`API_WIDGETS.md` §10).
 *
 * Sorts high-risk students first, then fewest remaining lives. Renders remaining lives as compact
 * squares alongside `"0/3 vidas"`, activity recency, optional `"Empeoró"` / `"Mejoró"` trend, and
 * `"Asistencia XX%"` in `--warn` only when below `attendanceMinimum`.
 *
 * @example
 * ```html
 * <generic-students-at-risk-widget
 *   [students]="atRisk()"
 *   [attendanceMinimum]="70"
 *   size="2x1"
 *   (notify)="notifyStudent($event)"
 *   (viewPanel)="openTeacherPanel()"
 * />
 * ```
 */
@Component({
  selector: 'generic-at-risk-students-widget, generic-students-at-risk-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericWidgetCard],
  templateUrl: './at-risk-students-widget.html',
  styleUrl: './at-risk-students-widget.css',
  host: {
    '[attr.data-size]': 'size()',
  },
})
export class GenericAtRiskStudentsWidget {
  /** Students currently in high or medium risk. */
  readonly students = input<readonly GenericAtRiskStudent[]>([]);
  /** Minimum passing attendance percentage used to highlight low attendance. Defaults to `70`. */
  readonly attendanceMinimum = input(70);
  /** Bento footprint: `'2x1'` (default) or `'1x1'`. */
  readonly size = input<
    GenericAtRiskSize,
    GenericAtRiskSize | GenericWidgetLayout | GenericWidgetSize
  >('2x1', { transform: normalizeAtRiskSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Alumnos en riesgo'`. */
  readonly title = input('Alumnos en riesgo');
  /** Text of the header link (shown only in `2x1`). */
  readonly actionLabel = input('Ver panel docente');
  /** Shows the header link when at least 2 columns wide. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Reference timestamp for deterministic relative-age tests. */
  readonly referenceDate = input<Date | null>(null);

  /** Emits the student `id` when the professor clicks **Avisar**. */
  readonly notify = output<string>();
  /** Emits when the professor clicks **"Ver panel docente"** in the header. */
  readonly viewPanel = output<void>();
  /** Emits when the professor clicks the ⋮ menu button. */
  readonly menu = output<void>();

  private readonly now = computed(() => this.referenceDate() ?? new Date());

  protected readonly sorted = computed(() => {
    const now = this.now();
    const minAtt = this.attendanceMinimum();
    return [...this.students()]
      .sort((a, b) => RISK_RANK[b.risk] - RISK_RANK[a.risk] || a.lives - b.lives)
      .map(s => {
        const maxLives = Math.max(1, Math.round(s.maxLives));
        const lives = Math.min(maxLives, Math.max(0, Math.round(s.lives)));
        const trend = computeTrend(s.risk, s.previousRisk);
        const lowAttendance =
          s.attendancePercent !== undefined &&
          Number.isFinite(s.attendancePercent) &&
          s.attendancePercent < minAtt;
        return {
          ...s,
          lives,
          maxLives,
          lifeBoxes: Array.from({ length: maxLives }, (_, idx) => idx < lives),
          trend,
          trendLabel: trend === 'worsened' ? 'Empeoró' : trend === 'improved' ? 'Mejoró' : '',
          activityLabel: formatActivityAge(s.lastActivityAt, now),
          lowAttendance,
          attendanceLabel: lowAttendance ? `Asistencia ${Math.round(s.attendancePercent!)}%` : '',
        };
      });
  });

  protected readonly totalCount = computed(() => this.sorted().length);
  protected readonly highCount = computed(
    () => this.sorted().filter(s => s.risk === 'high').length,
  );
  protected readonly mediumCount = computed(
    () => this.sorted().filter(s => s.risk === 'medium').length,
  );
  protected readonly isEmpty = computed(() => this.totalCount() === 0);
  protected readonly visibleRows = computed(() => this.sorted().slice(0, 2));
  protected readonly topStudent = computed(() => this.sorted()[0] ?? null);
}

/** Alias matching `API_WIDGETS.md` §10 naming. */
export { GenericAtRiskStudentsWidget as GenericStudentsAtRiskWidget };
