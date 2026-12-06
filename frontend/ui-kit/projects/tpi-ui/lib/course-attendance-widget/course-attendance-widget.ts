import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
  output,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericBadge } from '../badge/badge';
import { GenericButton } from '../button/button';
import { GenericIcon } from '../icon/icon';
import { GenericSkeleton } from '../skeleton/skeleton';
import { Tone } from '../types';
import { GenericWidget, GenericWidgetLabels } from '../widget/widget';
import { GenericWidgetSize } from '../widget/widget.models';
import { GenericWidgetRow } from '../widget-row/widget-row';

/** Attendance average of one course, shown in {@link GenericCourseAttendanceWidget}. */
export interface GenericCourseAttendance {
  /** Stable id, used to track the row. */
  readonly id: string;
  /** Course name, e.g. "Programación 5". */
  readonly course: string;
  /** Average attendance of the course from `0` to `100`; values outside the range are clamped. */
  readonly average: number;
  /** Classes taken so far, written as «9 clases» in `medium` and `large`. */
  readonly classes?: number;
  /** Students of the course below the minimum, written as «2 bajo el mínimo» in `medium`. */
  readonly belowMinimum?: number;
}

/** One student below the attendance minimum, listed in `large`. */
export interface GenericAttendanceStudent {
  /** Stable id, used to track the row. */
  readonly id: string;
  /** Full name of the student, e.g. "Lucía Ferreyra". */
  readonly name: string;
  /** Course name, e.g. "Programación IV". */
  readonly course: string;
  /** Attendance of the student from `0` to `100`; values outside the range are clamped. */
  readonly average: number;
  /** Extra fact added after the course, e.g. "4 ausencias seguidas". The caller words it. */
  readonly detail?: string;
}

/** Texts of {@link GenericCourseAttendanceWidget}. */
export interface GenericCourseAttendanceWidgetLabels {
  /** Subtitle in `mini` and in the empty state. */
  readonly subtitleMini: string;
  /** Subtitle in `medium`, which names the minimum. */
  readonly subtitleMedium: (minimum: number) => string;
  /** Subtitle in `large`, which names the minimum. */
  readonly subtitleLarge: (minimum: number) => string;
  /** Footnote of `mini` that names the minimum, e.g. "Mínimo para regularizar: 70 %". */
  readonly minimumNote: (minimum: number) => string;
  /** Number of classes, e.g. "9 clases". */
  readonly classes: (count: number) => string;
  /** Students below the minimum in a course, e.g. "2 bajo el mínimo". */
  readonly belowMinimum: (count: number) => string;
  /** Accessible name of a bar, e.g. "Asistencia promedio en Programación 5". */
  readonly barFor: (course: string) => string;
  /** Spoken value of a bar, e.g. "61 %, por debajo del mínimo de 70 %". */
  readonly barValue: (percent: number, minimum: number, below: boolean) => string;
  /** Heading of the student list in `large`. */
  readonly studentsTitle: string;
  /** Accessible value of a student row, e.g. "38 % de asistencia". */
  readonly studentValue: (percent: number) => string;
  /** Text shown in the student list when nobody is below the minimum. */
  readonly noStudents: string;
  /** Title of the empty state. */
  readonly empty: string;
  /** Description of the empty state. */
  readonly emptyDescription: string;
  /** Accessible name of the loading state. */
  readonly loading: string;
}

/** Spanish defaults used when `labels` does not override a text. */
const DEFAULT_COURSE_ATTENDANCE_LABELS: GenericCourseAttendanceWidgetLabels = {
  subtitleMini: 'Promedio por curso',
  subtitleMedium: minimum => `Promedio por curso · mínimo ${minimum} %`,
  subtitleLarge: minimum => `Promedio por curso y alumnos bajo el mínimo (${minimum} %)`,
  minimumNote: minimum => `Mínimo para regularizar: ${minimum} %`,
  classes: count => (count === 1 ? '1 clase' : `${count} clases`),
  belowMinimum: count => `${count} bajo el mínimo`,
  barFor: course => `Asistencia promedio en ${course}`,
  barValue: (percent, minimum, below) =>
    below ? `${percent} %, por debajo del mínimo de ${minimum} %` : `${percent} %`,
  studentsTitle: 'Alumnos bajo el mínimo',
  studentValue: percent => `${percent} %`,
  noStudents: 'Nadie está por debajo del mínimo.',
  empty: 'Todavía no hay clases',
  emptyDescription: 'Cuando tomes asistencia en una clase, vas a ver el promedio de cada curso.',
  loading: 'Cargando asistencia',
};

/** Clamps a percentage to `0`–`100` and rounds it; anything that is not a number reads `0`. */
function percentOf(value: number): number {
  const safe = Number.isFinite(value) ? value : 0;
  return Math.min(100, Math.max(0, Math.round(safe)));
}

/**
 * Professor-home widget with the average attendance of each course against the minimum to pass.
 *
 * What it shows depends on the size:
 * - `mini`: one bar per course and a footnote with the minimum.
 * - `medium`: the bars with the number of classes, and how many students of each course are
 *   below the minimum.
 * - `large`: the bars in one column and the students below the minimum in the other.
 *
 * A course or student below the minimum is drawn in the danger colour, and the text always says it
 * too («por debajo del mínimo»), so the colour is never the only signal. With no courses, the empty
 * state offers «Tomar asistencia».
 *
 * It is presentational: it owns no data and works out no averages; the caller sends them.
 *
 * @example
 * ```html
 * <generic-course-attendance-widget
 *   [courses]="courses()"
 *   [students]="belowMinimum()"
 *   [minimum]="70"
 *   size="large"
 *   (actionClicked)="openAttendance()"
 *   (emptyActionClicked)="takeAttendance()"
 * />
 * ```
 */
@Component({
  selector: 'generic-course-attendance-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericWidget,
    GenericWidgetRow,
    GenericBadge,
    GenericButton,
    GenericIcon,
    GenericSkeleton,
  ],
  templateUrl: './course-attendance-widget.html',
  styleUrl: './course-attendance-widget.css',
})
export class GenericCourseAttendanceWidget {
  /** Courses to list, in the order given. */
  readonly courses = input<readonly GenericCourseAttendance[]>([]);
  /** Students below the minimum, listed in `large` in the order given (lowest first reads best). */
  readonly students = input<readonly GenericAttendanceStudent[]>([]);
  /** Minimum attendance to pass, from `0` to `100`. */
  readonly minimum = input(70);
  /** Footprint of the widget. */
  readonly size = input<GenericWidgetSize>('mini');
  /** Title of the widget. */
  readonly title = input('Asistencia');
  /** Text of the "see all" action. */
  readonly actionLabel = input('Ver asistencias');
  /** Text of the button in the empty state. Leave it empty to hide the button. */
  readonly emptyActionLabel = input('Tomar asistencia');
  /** Shows the "see all" action (header button, or first ⋮ entry in mini). */
  readonly showAction = input(true, { transform: booleanAttribute });
  /** Shows the ⋮ menu. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /** Shows placeholder rows instead of the content. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Overrides the default Spanish texts of this widget. */
  readonly labels = input<Partial<GenericCourseAttendanceWidgetLabels>>({});
  /** Overrides the texts of the widget menu. */
  readonly widgetLabels = input<Partial<GenericWidgetLabels>>({});

  /** Emits when the user activates the "see all" action. */
  readonly actionClicked = output<void>();
  /** Emits when the user presses the button of the empty state («Tomar asistencia»). */
  readonly emptyActionClicked = output<void>();
  /** Emits the size the user picked in "Cambiar tamaño"; the app applies it to `size`. */
  readonly sizeChange = output<GenericWidgetSize>();
  /** Emits when the user picks "Quitar widget". */
  readonly removed = output<void>();

  /** Id of the student list heading, which names the list for screen readers. */
  protected readonly studentsId = `${uniqueId('generic-course-attendance')}-students`;

  protected readonly text = computed(() => ({
    ...DEFAULT_COURSE_ATTENDANCE_LABELS,
    ...this.labels(),
  }));

  /** Minimum clamped to `0`–`100`. */
  protected readonly min = computed(() => percentOf(this.minimum()));

  protected readonly isEmpty = computed(() => this.courses().length === 0);

  /** Rows of the course bars. */
  protected readonly rows = computed(() => {
    const text = this.text();
    const min = this.min();
    return this.courses().map(course => {
      const percent = percentOf(course.average);
      const below = percent < min;
      const count = course.belowMinimum ?? 0;
      return {
        id: course.id,
        course: course.course,
        percent,
        below,
        classes: course.classes !== undefined ? text.classes(course.classes) : '',
        belowMinimum: count > 0 ? text.belowMinimum(count) : '',
        // A course under the minimum is the urgent case; a few students under it in a course that
        // passes is a warning.
        badgeTone: (below ? 'danger' : 'gold') as Tone,
        label: text.barFor(course.course),
        valueText: text.barValue(percent, min, below),
      };
    });
  });

  /** Rows of the student list in `large`. */
  protected readonly studentRows = computed(() => {
    const text = this.text();
    return this.students().map(student => {
      const percent = percentOf(student.average);
      return {
        id: student.id,
        name: student.name,
        subtitle: student.detail ? `${student.course} · ${student.detail}` : student.course,
        value: text.studentValue(percent),
      };
    });
  });

  /** Subtitle of the widget for the current size. */
  protected readonly subtitle = computed(() => {
    if (this.loading()) return '';
    const text = this.text();
    const size = this.size();
    if (this.isEmpty() || size === 'mini') return text.subtitleMini;
    if (size === 'medium') return text.subtitleMedium(this.min());
    return text.subtitleLarge(this.min());
  });
}
