import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericStoryBars } from '../story-bars/story-bars';
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Supported bento sizes for {@link GenericAttendanceWidget}. */
export type GenericAttendanceSize = '1x1' | '2x1' | '4x1';

/** Attendance status of a course relative to the passing minimum. */
export type GenericAttendanceStatus = 'ok' | 'near' | 'alert';

/** Attendance of the student in one course, shown in {@link GenericAttendanceWidget}. */
export interface GenericAttendanceCourse {
  /** Stable course identifier emitted by `(openCourse)`. */
  readonly id: string;
  /** Visible course name. */
  readonly name: string;
  /** Attendance percentage (`0..100`). */
  readonly percent: number;
  /** Number of recorded absences. */
  readonly absences: number;
  /** Total classes recorded so far. */
  readonly classes: number;
  /** Semantic status relative to `minimum`. */
  readonly status: GenericAttendanceStatus;
}

const STATUS_PRIORITY: Readonly<Record<GenericAttendanceStatus, number>> = {
  alert: 0,
  near: 1,
  ok: 2,
};

const STATUS_LABEL: Readonly<Record<GenericAttendanceStatus, string>> = {
  alert: 'En alerta',
  near: 'Cerca del límite',
  ok: 'En regla',
};

function normalizeAttendanceSize(
  value: GenericAttendanceSize | GenericWidgetLayout | GenericWidgetSize,
): GenericAttendanceSize {
  if (value === '1x1' || value === '2x1' || value === '4x1') return value;
  if (value === 'mini') return '1x1';
  if (value === 'large') return '4x1';
  return '2x1';
}

function clampPercent(value: number): number {
  const safe = Number.isFinite(value) ? value : 0;
  return Math.min(100, Math.max(0, Math.round(safe)));
}

/**
 * Student-home bento widget showing per-course attendance (`API_WIDGETS.md` §3).
 *
 * Sorts alerts first (`alert` → `near` → `ok`). Adapts its column count to the footprint (`1x1`:
 * 1 course with manual `StoryBars`; `2x1`: 1 wide / 2 detailed / up to 4 columns with paged
 * `StoryBars` for 5+; `4x1`: up to 6 columns). Never shows a global "Ver asistencia" link; each
 * course column acts as a button emitting `(openCourse)`.
 *
 * @example
 * ```html
 * <generic-attendance-widget
 *   [minimum]="70"
 *   [courses]="courses()"
 *   size="2x1"
 *   (openCourse)="goToCourseAttendance($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-attendance-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericStoryBars, GenericWidgetCard],
  templateUrl: './attendance-widget.html',
  styleUrl: './attendance-widget.css',
  host: {
    '[attr.data-size]': 'size()',
  },
})
export class GenericAttendanceWidget {
  /** Minimum passing attendance percentage (e.g. `70`). */
  readonly minimum = input(70);
  /** Student courses with attendance stats. */
  readonly courses = input<readonly GenericAttendanceCourse[]>([]);
  /** Bento footprint: `'2x1'` (default), `'1x1'`, or `'4x1'`. */
  readonly size = input<
    GenericAttendanceSize,
    GenericAttendanceSize | GenericWidgetLayout | GenericWidgetSize
  >('2x1', { transform: normalizeAttendanceSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Asistencia'`. */
  readonly title = input('Asistencia');
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });

  /** Emits the clicked course `id` (e.g. to navigate to `/courses/:id/progress/attendance`). */
  readonly openCourse = output<string>();
  /** Emits when the user clicks the ⋮ menu button. */
  readonly menu = output<void>();

  protected readonly pageIndex = signal(0);

  protected readonly safeMin = computed(() => clampPercent(this.minimum()));
  protected readonly minLabel = computed(() =>
    this.size() === '1x1' ? `Mín. ${this.safeMin()}%` : `Mínimo ${this.safeMin()}%`,
  );

  protected readonly sorted = computed(() =>
    [...this.courses()]
      .map(c => ({
        ...c,
        percent: clampPercent(c.percent),
        absences: Math.max(0, Math.round(c.absences)),
        classes: Math.max(0, Math.round(c.classes)),
        statusText: STATUS_LABEL[c.status],
        detailText: `${c.absences} ${c.absences === 1 ? 'falta' : 'faltas'} de ${c.classes} ${c.classes === 1 ? 'clase' : 'clases'}`,
      }))
      .sort(
        (a, b) => STATUS_PRIORITY[a.status] - STATUS_PRIORITY[b.status] || a.percent - b.percent,
      ),
  );

  protected readonly isEmpty = computed(() => this.sorted().length === 0);

  protected readonly pageSize = computed(() => {
    const s = this.size();
    if (s === '1x1') return 1;
    if (s === '4x1') return 6;
    return 3;
  });

  protected readonly pageCount = computed(() => {
    const total = this.sorted().length;
    if (total === 0) return 0;
    return Math.ceil(total / this.pageSize());
  });

  protected readonly safePage = computed(() => {
    const pages = this.pageCount();
    if (pages === 0) return 0;
    return Math.min(Math.max(0, this.pageIndex()), pages - 1);
  });

  protected readonly visibleCourses = computed(() => {
    const start = this.safePage() * this.pageSize();
    return this.sorted().slice(start, start + this.pageSize());
  });

  protected readonly isSingleWide = computed(
    () => this.size() === '2x1' && this.sorted().length === 1,
  );

  protected readonly showDetailLine = computed(() => {
    const s = this.size();
    const total = this.sorted().length;
    return s === '1x1' || s === '4x1' || total <= 2;
  });

  protected readonly pageLabels = computed(() =>
    Array.from({ length: this.pageCount() }, (_, i) => `Página ${i + 1} de ${this.pageCount()}`),
  );
}
