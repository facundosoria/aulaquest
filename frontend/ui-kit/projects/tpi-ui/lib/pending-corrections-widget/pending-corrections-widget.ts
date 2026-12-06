import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericButtonStyle } from '../button/button-style';
import { GenericCourseDot } from '../course-dot/course-dot';
import { GenericStatusLabel } from '../status-label/status-label';
import { CourseColorName } from '../types';
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Supported bento sizes for {@link GenericToGradeWidget}. */
export type GenericToGradeSize = '1x1' | '2x1';

/** One challenge with pending submissions to grade (`API_WIDGETS.md` §8). */
export interface GenericPendingCorrection {
  /** Stable challenge identifier emitted by `(grade)`. */
  readonly challengeId: string;
  /** Challenge title, e.g. `"TP 3 · Normalización"`. */
  readonly title: string;
  /** Course name (and optional commission), e.g. `"Base de Datos I · K2051"`. */
  readonly course: string;
  /** Optional course colour token (`lila`, `petroleo`, …) or CSS variable. */
  readonly courseColor?: CourseColorName | string;
  /** Number of pending submissions for this challenge. */
  readonly count: number;
  /** When AI auto-grading takes over if the professor does not grade first. */
  readonly aiDueAt?: Date;
  /** True for practical assignments (typically without an AI auto-grade deadline). */
  readonly practical: boolean;
}

/** Next upcoming closing challenge shown in the empty state when everything is graded. */
export interface GenericNextClose {
  readonly title: string;
  readonly course: string;
  readonly courseColor?: CourseColorName | string;
  readonly date: Date;
}

function normalizeToGradeSize(
  value: GenericToGradeSize | GenericWidgetLayout | GenericWidgetSize,
): GenericToGradeSize {
  if (value === '1x1' || value === 'mini') return '1x1';
  return '2x1';
}

function startOfDay(date: Date): number {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
}

function formatAiDue(
  date: Date | undefined,
  now: Date,
): { readonly label: string; readonly urgent: boolean } {
  if (!date || Number.isNaN(date.getTime())) return { label: '', urgent: false };
  const diffDays = Math.round((startOfDay(date) - startOfDay(now)) / 86_400_000);
  const hh = String(date.getHours()).padStart(2, '0');
  const mm = String(date.getMinutes()).padStart(2, '0');
  if (diffDays <= 0) {
    return { label: `La IA corrige hoy ${hh}:${mm}`, urgent: true };
  }
  if (diffDays === 1) {
    return { label: 'La IA corrige mañana', urgent: true };
  }
  const day = new Intl.DateTimeFormat('es-AR', { day: 'numeric', month: 'short' })
    .format(date)
    .replace(/\.$/, '');
  return { label: `La IA corrige ${day}`, urgent: false };
}

function formatShortClose(date: Date): string {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) return '';
  return new Intl.DateTimeFormat('es-AR', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
  })
    .format(date)
    .replace(/\.$/, '');
}

/**
 * Professor-home bento widget listing pending submissions to grade (`API_WIDGETS.md` §8).
 *
 * Orders urgent AI-deadline items (today or tomorrow, marked with ⚠ in `--warn`) first and
 * practical assignments without an AI deadline last. In `2x1`, shows up to `maxRows` rows (default 2) with a
 * **Corregir** button each; in `1x1`, shows the total count and the most urgent item.
 *
 * @example
 * ```html
 * <generic-to-grade-widget
 *   [items]="pending()"
 *   size="2x1"
 *   (grade)="openGrading($event)"
 *   (viewAll)="openAllGrading()"
 * />
 * ```
 */
@Component({
  selector: 'generic-pending-corrections-widget, generic-to-grade-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericCourseDot, GenericStatusLabel, GenericWidgetCard],
  templateUrl: './pending-corrections-widget.html',
  styleUrl: './pending-corrections-widget.css',
  host: {
    '[attr.data-size]': 'size()',
  },
})
export class GenericPendingCorrectionsWidget {
  /** Challenges with pending submissions. */
  readonly items = input<readonly GenericPendingCorrection[]>([]);
  /** Optional next upcoming closing challenge shown when all submissions are graded. */
  readonly nextClose = input<GenericNextClose | null>(null);
  /**
   * Maximum rows rendered in `2x1`. Defaults to `2`. `null` or `Infinity` renders every row.
   * Negative values clamp to `0`, fractions round down, and `NaN` falls back to `2`.
   * The header count always reflects the total, not the visible rows.
   */
  readonly maxRows = input<number | null>(2);
  /** Bento footprint: `'2x1'` (default) or `'1x1'`. */
  readonly size = input<
    GenericToGradeSize,
    GenericToGradeSize | GenericWidgetLayout | GenericWidgetSize
  >('2x1', { transform: normalizeToGradeSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Para corregir'`. */
  readonly title = input('Para corregir');
  /** Text of the header link (shown only in `2x1`). */
  readonly actionLabel = input('Ir a corregir');
  /** Shows the header link when at least 2 columns wide. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Reference timestamp for computing `"hoy"` / `"mañana"` deterministically in tests. */
  readonly referenceDate = input<Date | null>(null);

  /** Emits the `challengeId` when the professor clicks **Corregir**. */
  readonly grade = output<string>();
  /** Emits when the professor clicks **"Ir a corregir"** in the header. */
  readonly viewAll = output<void>();
  /** Emits when the professor clicks the ⋮ menu button. */
  readonly menu = output<void>();

  private readonly now = computed(() => this.referenceDate() ?? new Date());

  protected readonly totalCount = computed(() =>
    this.items().reduce((sum, item) => sum + Math.max(0, Math.round(item.count)), 0),
  );

  protected readonly headerCount = computed(() => {
    const total = this.totalCount();
    if (total === 0) return null;
    return total === 1 ? '1 entrega' : `${total} entregas`;
  });

  protected readonly sorted = computed(() => {
    const now = this.now();
    return [...this.items()]
      .filter(item => item.count > 0)
      .map(item => {
        const due = formatAiDue(item.aiDueAt, now);
        const sortRank = due.urgent ? 0 : item.aiDueAt ? 1 : item.practical ? 3 : 2;
        return {
          ...item,
          count: Math.max(0, Math.round(item.count)),
          unit: item.count === 1 ? 'entrega' : 'entregas',
          dueLabel: due.label || (item.practical ? 'Práctico' : ''),
          urgent: due.urgent,
          sortRank,
          dueTime: item.aiDueAt?.getTime() ?? Number.MAX_SAFE_INTEGER,
        };
      })
      .sort((a, b) => a.sortRank - b.sortRank || a.dueTime - b.dueTime || b.count - a.count);
  });

  protected readonly isEmpty = computed(() => this.sorted().length === 0);
  protected readonly visibleRows = computed(() => {
    const max = this.maxRows();
    if (max === null || max === Infinity) return this.sorted();
    const limit = Number.isNaN(max) ? 2 : Math.max(0, Math.floor(max));
    return this.sorted().slice(0, limit);
  });
  protected readonly topItem = computed(() => this.sorted()[0] ?? null);

  protected readonly summaryText = computed(() => {
    const challenges = this.sorted().length;
    const total = this.totalCount();
    const deliveryWord = total === 1 ? 'entrega' : 'entregas';
    const challengeWord = challenges === 1 ? 'desafío' : 'desafíos';
    return `${deliveryWord} en ${challenges} ${challengeWord}`;
  });

  protected readonly nextCloseDate = computed(() => {
    const next = this.nextClose();
    return next ? formatShortClose(next.date) : '';
  });
}

/** Alias matching `API_WIDGETS.md` §8 naming. */
export { GenericPendingCorrectionsWidget as GenericToGradeWidget };
