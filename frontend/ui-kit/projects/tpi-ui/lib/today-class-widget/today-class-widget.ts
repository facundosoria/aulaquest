import { CdkTrapFocus } from '@angular/cdk/a11y';
import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericButtonStyle } from '../button/button-style';
import { GenericQrCode } from '../qr-code/qr-code';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Course option shown in the header dropdown of {@link GenericTodayClassWidget}. */
export interface GenericTodayClassCourse {
  /** Stable course identifier sent via `(courseChange)` to fetch attendance. */
  readonly id: string;
  /** Course display name, e.g. `"Base de Datos I"`. */
  readonly name: string;
  /** Optional commission code shown as secondary info, e.g. `"K2051"`. */
  readonly commission?: string;
}

/** One class scheduled for today in {@link GenericTodayClassWidget} (`API_WIDGETS.md` §7). */
export interface GenericTodayClass {
  /** Stable class identifier. */
  readonly id: string;
  /** Optional course identifier matching {@link GenericTodayClassCourse.id}. Defaults to `id`. */
  readonly courseId?: string;
  /** Course name, e.g. `"Base de Datos I"`. */
  readonly course: string;
  /** Commission code, e.g. `"K2051"`. */
  readonly commission: string;
  /** Classroom or modality, e.g. `"Aula 304"` or `"Virtual"`. */
  readonly room: string;
  /** Class start time, e.g. `"14:30"`. */
  readonly start: string;
  /** Class end time, e.g. `"18:00"`. */
  readonly end: string;
  /** True when attendance is currently open. */
  readonly live: boolean;
  /** Students who have confirmed attendance (live state). */
  readonly present?: number;
  /** Total enrolled students (live state). */
  readonly total?: number;
  /** Total enrolled students (upcoming state). */
  readonly studentsCount?: number;
  /**
   * Text/URL encoded in the fullscreen QR code when `"Mostrar QR"` is opened.
   * Required to display the `"Mostrar QR"` action and QR overlay; omitting or leaving it blank hides them.
   */
  readonly qrValue?: string;
}

/**
 * Professor-home 2×1 bento widget for today's classes (`API_WIDGETS.md` §7).
 *
 * Includes a header course selector that emits `(courseChange)` so the host app can load
 * attendance for the selected course. Renders a live attendance dashboard (present counter,
 * **Mostrar QR** fullscreen presentation mode, and **Cerrar clase**) or an upcoming class
 * launcher (**Tomar asistencia**).
 *
 * @example
 * ```html
 * <generic-today-class-widget
 *   [courses]="professorCourses()"
 *   [(courseId)]="selectedCourseId"
 *   [classes]="todayClasses()"
 *   (courseChange)="loadAttendance($event)"
 *   (takeAttendance)="openAttendance($event)"
 *   (showQr)="trackQr($event)"
 *   (closeClass)="endClass($event)"
 *   (viewList)="openAttendanceList($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-today-class-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkTrapFocus, GenericButtonStyle, GenericQrCode],
  templateUrl: './today-class-widget.html',
  styleUrl: './today-class-widget.css',
  host: {
    'data-size': '2x1',
    '(document:keydown.escape)': 'onEscape()',
    '(document:click)': 'closeDropdown()',
  },
})
export class GenericTodayClassWidget {
  /** Optional explicit course list for the header selector. Derived from `classes` if omitted. */
  readonly courses = input<readonly GenericTodayClassCourse[]>([]);
  /** Active course id (two-way bindable). Defaults to the first available course. */
  readonly courseId = model<string | null>(null);
  /** Today's scheduled classes (live or upcoming). */
  readonly classes = input<readonly GenericTodayClass[]>([]);
  /** Bento footprint — always `'2x1'`. */
  readonly size = input<'2x1', '2x1' | GenericWidgetLayout | GenericWidgetSize>('2x1', {
    transform: () => '2x1',
  });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Widget title. Defaults to `'Clase de hoy'`. */
  readonly title = input('Clase de hoy');
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /**
   * Shows the course selector in the header. Turn it off when the page already picks the course
   * (a course filter in the top bar), so the same name is not shown twice.
   */
  readonly showCourse = input(true, { transform: booleanAttribute });

  /** Emits the selected `courseId` when the professor switches course in the header selector. */
  readonly courseChange = output<string>();
  /** Emits `classId` when the professor starts taking attendance. */
  readonly takeAttendance = output<string>();
  /** Emits `classId` when the professor opens the fullscreen QR view. */
  readonly showQr = output<string>();
  /** Emits `classId` when the professor clicks **Cerrar clase** / **Cerrar asistencia**. */
  readonly closeClass = output<string>();
  /** Emits `classId` when the professor clicks **"Ver lista completa"**. */
  readonly viewList = output<string>();
  /** Emits when the professor clicks the ⋮ menu button. */
  readonly menu = output<void>();

  private readonly qrTriggerRef = viewChild<ElementRef<HTMLButtonElement>>('qrTrigger');

  protected readonly dropdownOpen = signal(false);
  protected readonly qrOpen = signal(false);

  protected readonly effectiveCourses = computed<readonly GenericTodayClassCourse[]>(() => {
    const explicit = this.courses();
    if (explicit.length > 0) return explicit;
    return this.classes().map(c => ({
      id: c.courseId ?? c.id,
      name: c.course,
      commission: c.commission,
    }));
  });

  protected readonly activeCourse = computed<GenericTodayClassCourse | null>(() => {
    const list = this.effectiveCourses();
    if (list.length === 0) return null;
    const id = this.courseId();
    return list.find(c => c.id === id) ?? list[0];
  });

  protected readonly current = computed<GenericTodayClass | null>(() => {
    const list = this.classes();
    if (list.length === 0) return null;
    const active = this.activeCourse();
    if (!active) return list[0];
    const match = list.find(c => (c.courseId ?? c.id) === active.id);
    if (match) return match;
    return this.courses().length === 0 ? list[0] : null;
  });

  protected readonly presentCount = computed(() =>
    Math.max(0, Math.round(this.current()?.present ?? 0)),
  );
  protected readonly totalCount = computed(() =>
    Math.max(0, Math.round(this.current()?.total ?? 0)),
  );

  /** Scales the big present counter cleanly for 1, 2, or 3+ digits. */
  protected readonly presentDigits = computed<'1' | '2' | '3'>(() => {
    const len = String(this.presentCount()).length;
    if (len >= 3) return '3';
    if (len === 2) return '2';
    return '1';
  });

  protected readonly qrValue = computed(() => this.current()?.qrValue?.trim() ?? '');

  protected toggleDropdown(event: Event): void {
    event.stopPropagation();
    if (this.effectiveCourses().length <= 1) return;
    this.dropdownOpen.update(open => !open);
  }

  protected closeDropdown(): void {
    if (this.dropdownOpen()) {
      this.dropdownOpen.set(false);
    }
  }

  protected selectCourse(id: string, event: Event): void {
    event.stopPropagation();
    this.dropdownOpen.set(false);
    if (this.activeCourse()?.id === id) return;
    this.courseId.set(id);
    this.courseChange.emit(id);
  }

  protected openQrModal(): void {
    const cls = this.current();
    if (!cls || !this.qrValue()) return;
    this.dropdownOpen.set(false);
    this.qrOpen.set(true);
    this.showQr.emit(cls.id);
  }

  protected closeQrModal(): void {
    if (this.qrOpen()) {
      this.qrOpen.set(false);
      queueMicrotask(() => this.qrTriggerRef()?.nativeElement.focus());
    }
  }

  protected onEscape(): void {
    this.closeQrModal();
    this.closeDropdown();
  }

  protected onCloseClass(classId: string): void {
    this.qrOpen.set(false);
    this.closeClass.emit(classId);
  }
}
