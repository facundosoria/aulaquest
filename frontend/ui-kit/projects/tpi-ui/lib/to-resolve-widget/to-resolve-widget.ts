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

/** Supported bento sizes for {@link GenericToResolveWidget}. */
export type GenericToResolveSize = '1x1' | '2x1';

/**
 * One anonymous grade appeal waiting for the professor (`API_WIDGETS.md` §9).
 * Appeals are always anonymous: student identity is never included or rendered.
 */
export interface GenericPendingAppeal {
  /** Stable appeal identifier. */
  readonly id: string;
  /** Prompt/statement excerpt being appealed. */
  readonly statement: string;
  /** Course name. */
  readonly course: string;
  /** Points currently awarded. */
  readonly points: number;
  /** Maximum points for the item. */
  readonly max: number;
  /** Creation timestamp used to compute the oldest pending appeal. */
  readonly createdAt: Date;
}

/** Pending enrolment requests grouped by course. */
export interface GenericPendingEnrollmentGroup {
  /** Stable course identifier emitted by `(reviewEnrollments)` when only one course has requests. */
  readonly courseId: string;
  /** Course name. */
  readonly course: string;
  /** Number of pending enrolment requests in this course. */
  readonly pending: number;
  /** Timestamp of the oldest pending request in this course. */
  readonly oldestAt: Date;
}

const MS_PER_DAY = 24 * 60 * 60 * 1000;

function normalizeToResolveSize(
  value: GenericToResolveSize | GenericWidgetLayout | GenericWidgetSize,
): GenericToResolveSize {
  if (value === '1x1' || value === 'mini') return '1x1';
  return '2x1';
}

function formatAge(oldest: Date | null, now: Date): string {
  if (!oldest || Number.isNaN(oldest.getTime())) return '';
  const diffMs = Math.max(0, now.getTime() - oldest.getTime());
  const days = Math.floor(diffMs / MS_PER_DAY);
  if (days <= 0) return 'hoy';
  if (days === 1) return 'ayer';
  return `hace ${days} días`;
}

/**
 * Professor-home bento widget grouping anonymous appeals and enrolment requests (`API_WIDGETS.md` §9).
 *
 * Keeps a sober professor aesthetic (worded secondary buttons, zero ornaments, no student names
 * or avatars). In `2x1`, splits into two halves separated by a 1px divider; in `1x1`, stacks two
 * compact rows. When both counts are zero, renders `"0 · Nada por resolver"`.
 *
 * @example
 * ```html
 * <generic-to-resolve-widget
 *   [appeals]="appeals()"
 *   [enrollments]="enrollments()"
 *   size="2x1"
 *   (resolveAppeals)="openAppeals()"
 *   (reviewEnrollments)="openEnrollments($event)"
 *   (viewAppeals)="openAppeals()"
 * />
 * ```
 */
@Component({
  selector: 'generic-to-resolve-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericWidgetCard],
  templateUrl: './to-resolve-widget.html',
  styleUrl: './to-resolve-widget.css',
  host: {
    '[attr.data-size]': 'size()',
  },
})
export class GenericToResolveWidget {
  /** Anonymous grade appeals pending professor review. */
  readonly appeals = input<readonly GenericPendingAppeal[]>([]);
  /** Pending enrolment request groups per course. */
  readonly enrollments = input<readonly GenericPendingEnrollmentGroup[]>([]);
  /** Bento footprint: `'2x1'` (default) or `'1x1'`. */
  readonly size = input<
    GenericToResolveSize,
    GenericToResolveSize | GenericWidgetLayout | GenericWidgetSize
  >('2x1', { transform: normalizeToResolveSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Por resolver'`. */
  readonly title = input('Por resolver');
  /** Text of the header link (shown only in `2x1`). */
  readonly actionLabel = input('Ver apelaciones');
  /** Shows the header link when at least 2 columns wide. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Reference timestamp for computing relative ages (useful for deterministic testing). */
  readonly referenceDate = input<Date | null>(null);

  /** Emits when the professor clicks **Resolver**. */
  readonly resolveAppeals = output<void>();
  /**
   * Emits when the professor clicks **Revisar**: passes `courseId` when a single course has
   * pending requests, or `null` when multiple courses do.
   */
  readonly reviewEnrollments = output<string | null>();
  /** Emits when the professor clicks **"Ver apelaciones"** in the header. */
  readonly viewAppeals = output<void>();
  /** Emits when the professor clicks the ⋮ menu button. */
  readonly menu = output<void>();

  private readonly now = computed(() => this.referenceDate() ?? new Date());

  protected readonly appealsCount = computed(() => this.appeals().length);
  protected readonly appealsUnit = computed(() =>
    this.appealsCount() === 1 ? 'apelación' : 'apelaciones',
  );

  protected readonly oldestAppealAge = computed(() => {
    const list = this.appeals();
    if (list.length === 0) return '';
    const oldest = list.reduce(
      (min, item) => (item.createdAt.getTime() < min.getTime() ? item.createdAt : min),
      list[0].createdAt,
    );
    return formatAge(oldest, this.now());
  });

  protected readonly activeEnrollmentGroups = computed(() =>
    this.enrollments().filter(group => group.pending > 0),
  );

  protected readonly enrollmentsCount = computed(() =>
    this.activeEnrollmentGroups().reduce((sum, g) => sum + Math.max(0, Math.round(g.pending)), 0),
  );

  protected readonly enrollmentCoursesCount = computed(() => this.activeEnrollmentGroups().length);

  protected readonly enrollmentsSummary = computed(() => {
    const count = this.enrollmentsCount();
    const courses = this.enrollmentCoursesCount();
    const reqWord = count === 1 ? 'solicitud' : 'solicitudes';
    const courseWord = courses === 1 ? 'curso' : 'cursos';
    return `${reqWord} en ${courses} ${courseWord}`;
  });

  protected readonly oldestEnrollmentAge = computed(() => {
    const groups = this.activeEnrollmentGroups();
    if (groups.length === 0) return '';
    const oldest = groups.reduce(
      (min, item) => (item.oldestAt.getTime() < min.getTime() ? item.oldestAt : min),
      groups[0].oldestAt,
    );
    return formatAge(oldest, this.now());
  });

  protected readonly isEmpty = computed(
    () => this.appealsCount() === 0 && this.enrollmentsCount() === 0,
  );

  protected onReviewEnrollments(): void {
    const groups = this.activeEnrollmentGroups();
    this.reviewEnrollments.emit(groups.length === 1 ? groups[0].courseId : null);
  }
}
