import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericWidgetCard } from '../widget-card/widget-card';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Supported bento sizes for {@link GenericGradesWidget}. */
export type GenericGradesSize = '1x1' | '2x1';

/** One course option in the {@link GenericGradesWidget} dropdown. */
export interface GenericGradesCourse {
  /** Stable course identifier emitted by `(courseChange)`. */
  readonly id: string;
  /** Visible course name. */
  readonly name: string;
  /** Course average (`0..100`), or `null` when no grades exist yet. */
  readonly average: number | null;
}

/** One graded evaluation of the selected course. */
export interface GenericGradeEntry {
  /** Stable evaluation identifier. */
  readonly id: string;
  /** Evaluation name, e.g. `"Parcial 2 · Normalización"`. */
  readonly title: string;
  /** Obtained score, or `null` if delivered and not yet graded. */
  readonly score: number | null;
  /** Maximum possible score (e.g. `100`). */
  readonly max: number;
  /** Evaluation date. */
  readonly date: Date;
}

const LOCALE_TAG: Readonly<Record<'es' | 'en' | 'pt', string>> = {
  es: 'es-AR',
  en: 'en-US',
  pt: 'pt-BR',
};

function normalizeGradesSize(
  value: GenericGradesSize | GenericWidgetLayout | GenericWidgetSize,
): GenericGradesSize {
  if (value === '1x1' || value === 'mini') return '1x1';
  return '2x1';
}

function formatShortDate(date: Date, locale: 'es' | 'en' | 'pt'): string {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) return '';
  const tag = LOCALE_TAG[locale];
  const day = new Intl.DateTimeFormat(tag, { day: 'numeric' }).format(date);
  const month = new Intl.DateTimeFormat(tag, { month: 'short' })
    .format(date)
    .replace(/\.$/, '')
    .toUpperCase();
  return `${day} ${month}`;
}

/**
 * Student-home bento widget for course grades (`API_WIDGETS.md` §2).
 *
 * Always scoped to a single course chosen via a custom dropdown (no "all courses" mode, never a
 * native `<select>`). In `2x1`, displays the active evaluation's score on the left and clickable
 * centered bars per evaluation on the right alongside the course average. In `1x1`, displays the
 * latest score, course dropdown, and course average footer.
 *
 * @example
 * ```html
 * <generic-grades-widget
 *   [courses]="courses()"
 *   [selectedCourseId]="courseId()"
 *   [grades]="courseGrades()"
 *   size="2x1"
 *   (courseChange)="courseId.set($event)"
 *   (viewAll)="openGrades()"
 * />
 * ```
 */
@Component({
  selector: 'generic-graded-work-widget, generic-grades-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericWidgetCard],
  templateUrl: './graded-work-widget.html',
  styleUrl: './graded-work-widget.css',
  host: {
    '[attr.data-size]': 'size()',
    '(document:click)': 'onDocumentClick($event)',
    '(keydown.escape)': 'dropdownOpen.set(false)',
  },
})
export class GenericGradedWorkWidget {
  private readonly hostEl = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Courses the student can switch between (each with its optional average). */
  readonly courses = input<readonly GenericGradesCourse[]>([]);
  /** Active course id. Falls back to the first course when omitted or unmatched. */
  readonly selectedCourseId = input('');
  /** Evaluations for the selected course (ordered chronologically; latest is last). */
  readonly grades = input<readonly GenericGradeEntry[]>([]);
  /** Bento footprint: `'2x1'` (default) or `'1x1'`. */
  readonly size = input<
    GenericGradesSize,
    GenericGradesSize | GenericWidgetLayout | GenericWidgetSize
  >('2x1', { transform: normalizeGradesSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Calificaciones'`. */
  readonly title = input('Calificaciones');
  /** Text of the header link (shown only in `2x1`). */
  readonly actionLabel = input('Ver calificaciones');
  /** Shows the header link when at least 2 columns wide. */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Locale used to format short dates. */
  readonly locale = input<'es' | 'en' | 'pt'>('es');

  /** Emits the chosen course id when the user selects a course from the dropdown. */
  readonly courseChange = output<string>();
  /** Emits when the user clicks `"Ver calificaciones"` in the header. */
  readonly viewAll = output<void>();
  /** Emits when the user clicks the ⋮ menu button. */
  readonly menu = output<void>();

  protected readonly dropdownOpen = signal(false);
  protected readonly selectedGradeId = signal<string | null>(null);

  protected readonly selectedCourse = computed<GenericGradesCourse | null>(() => {
    const list = this.courses();
    if (list.length === 0) return null;
    const id = this.selectedCourseId();
    return list.find(c => c.id === id) ?? list[0];
  });

  protected readonly gradedItems = computed(() =>
    this.grades().filter(item => item.score !== null && Number.isFinite(item.score)),
  );

  protected readonly isEmpty = computed(() => this.gradedItems().length === 0);

  /** Latest graded evaluation (last item in chronological order). */
  protected readonly latestGrade = computed<GenericGradeEntry | null>(() => {
    const list = this.gradedItems();
    return list.length > 0 ? list[list.length - 1] : null;
  });

  /** Currently inspected evaluation (defaults to the latest). */
  protected readonly activeGrade = computed<GenericGradeEntry | null>(() => {
    const list = this.gradedItems();
    if (list.length === 0) return null;
    const chosen = this.selectedGradeId();
    return (chosen ? list.find(g => g.id === chosen) : null) ?? list[list.length - 1];
  });

  protected readonly isViewingLatest = computed(
    () => this.activeGrade()?.id === this.latestGrade()?.id,
  );

  protected readonly activeDateLabel = computed(() => {
    const item = this.activeGrade();
    return item ? formatShortDate(item.date, this.locale()) : '';
  });

  protected readonly activeEyebrow = computed(() => {
    const date = this.activeDateLabel();
    const prefix = this.isViewingLatest() ? 'Última nota' : 'Nota';
    return date ? `${prefix} · ${date}` : prefix;
  });

  protected readonly courseAverage = computed<number | null>(() => {
    const fromCourse = this.selectedCourse()?.average;
    if (fromCourse !== null && fromCourse !== undefined && Number.isFinite(fromCourse)) {
      return Math.round(fromCourse);
    }
    const list = this.gradedItems();
    if (list.length === 0) return null;
    const sum = list.reduce((acc, g) => acc + (g.score ?? 0), 0);
    return Math.round(sum / list.length);
  });

  /** Up to 6 most recent evaluations rendered as centered bars in `2x1`. */
  protected readonly bars = computed(() => {
    const list = this.gradedItems().slice(-6);
    const activeId = this.activeGrade()?.id;
    return list.map(entry => {
      const score = entry.score ?? 0;
      const max = entry.max > 0 ? entry.max : 100;
      const pct = Math.min(100, Math.max(8, Math.round((score / max) * 100)));
      return {
        id: entry.id,
        title: entry.title,
        score: Math.round(score),
        max,
        heightPct: pct,
        dateLabel: formatShortDate(entry.date, this.locale()),
        active: entry.id === activeId,
      };
    });
  });

  protected selectGrade(gradeId: string): void {
    this.selectedGradeId.set(gradeId);
  }

  protected toggleDropdown(event: MouseEvent): void {
    event.stopPropagation();
    if (this.courses().length <= 1) return;
    this.dropdownOpen.update(open => !open);
  }

  protected selectCourse(courseId: string, event: MouseEvent): void {
    event.stopPropagation();
    this.dropdownOpen.set(false);
    this.selectedGradeId.set(null);
    this.courseChange.emit(courseId);
  }

  protected onDocumentClick(event: MouseEvent): void {
    if (!this.dropdownOpen()) return;
    const target = event.target as Node | null;
    if (target && !this.hostEl.nativeElement.contains(target)) {
      this.dropdownOpen.set(false);
    }
  }
}

/** Alias matching `API_WIDGETS.md` §2 naming. */
export { GenericGradedWorkWidget as GenericGradesWidget };
