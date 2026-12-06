import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSkeleton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  CourseStudent,
  MANUAL_ALERT_MESSAGE_MAX_LENGTH,
  MANUAL_ALERT_TITLE_MAX_LENGTH,
  ManualAlertRecipients,
  ManualAlertRequest,
} from '../../data-access/alerts.models';

/** Prefix of the texts of this drawer. */
const KEYS = 'admin.alerts.manual';

/** Id of the form, to move the focus to its first invalid field on submit. */
export const MANUAL_ALERT_FORM_ID = 'manual-alert-form';

/**
 * Drawer to write a manual alert (#11865): title, message, course and recipients. A drawer and
 * not a modal (overlays-and-disclosure), so the alert list stays in sight. It only holds the form:
 * the page loads the students of the chosen course and sends the request.
 */
@Component({
  selector: 'app-manual-alert-drawer',
  standalone: true,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericInput,
    GenericRadioGroup,
    GenericSkeleton,
    GenericTextarea,
    CoursePickerComponent,
    TPipe,
  ],
  templateUrl: './manual-alert-drawer.component.html',
  styleUrl: './manual-alert-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManualAlertDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  /** Whether the drawer is on screen. */
  readonly open = input(false);

  /** True while the request is on its way: the form cannot be sent twice. */
  readonly sending = input(false);

  /** Why the last send failed, already translated; shown inside the drawer. */
  readonly error = input<string | null>(null);

  /** Students of the chosen course, by name. */
  readonly students = input<CourseStudent[]>([]);

  /** True while the students of the chosen course load. */
  readonly loadingStudents = input(false);

  /** True when the student list could not be fetched. */
  readonly studentsLoadFailed = input(false);

  /** The course changed: the page loads its students. */
  readonly courseChange = output<string>();

  /** The admin asks the page to retry loading students. */
  readonly retryStudents = output<void>();

  /** A valid alert to send. */
  readonly submitted = output<ManualAlertRequest>();

  /** Cancel, Esc or the close button. */
  readonly closed = output<void>();

  readonly title = signal('');
  readonly message = signal('');
  readonly courseId = signal('');
  readonly recipients = signal<ManualAlertRecipients>('ALL_COURSE');
  readonly selected = signal<ReadonlySet<string>>(new Set());

  /** Errors show after the first send, then follow every change. */
  readonly showErrors = signal(false);

  readonly formId = MANUAL_ALERT_FORM_ID;
  readonly titleMaxLength = MANUAL_ALERT_TITLE_MAX_LENGTH;
  readonly messageMaxLength = MANUAL_ALERT_MESSAGE_MAX_LENGTH;

  readonly recipientOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'ALL_COURSE',
        label: this.i18n.t(`${KEYS}.allCourse`),
        description: this.i18n.t(`${KEYS}.allCourseDescription`),
      },
      {
        value: 'SELECTED',
        label: this.i18n.t(`${KEYS}.selected`),
        description: this.i18n.t(`${KEYS}.selectedDescription`),
      },
    ];
  });

  readonly titleError = computed(() => this.errorWhen(this.title().trim() === '', 'title'));
  readonly messageError = computed(() => this.errorWhen(this.message().trim() === '', 'message'));
  readonly courseError = computed(() => this.errorWhen(this.courseId() === '', 'course'));
  readonly studentsError = computed(() => {
    const listReady =
      this.courseId() !== '' &&
      !this.loadingStudents() &&
      !this.studentsLoadFailed() &&
      this.students().length > 0;
    return this.errorWhen(
      this.recipients() === 'SELECTED' && listReady && this.selected().size === 0,
      'students',
    );
  });

  constructor() {
    // Every opening starts a new, empty alert.
    effect(() => {
      if (this.open()) {
        this.title.set('');
        this.message.set('');
        this.courseId.set('');
        this.recipients.set('ALL_COURSE');
        this.selected.set(new Set());
        this.showErrors.set(false);
      }
    });
  }

  setCourse(courseId: string): void {
    this.courseId.set(courseId);
    // The chosen students belong to the previous course.
    this.selected.set(new Set());
    this.courseChange.emit(courseId);
  }

  setRecipients(value: string | undefined): void {
    this.recipients.set(value === 'SELECTED' ? 'SELECTED' : 'ALL_COURSE');
  }

  isSelected(studentId: string): boolean {
    return this.selected().has(studentId);
  }

  toggleStudent(studentId: string, checked: boolean): void {
    const next = new Set(this.selected());
    if (checked) {
      next.add(studentId);
    } else {
      next.delete(studentId);
    }
    this.selected.set(next);
  }

  /** Sends a valid alert; otherwise shows the errors and focuses the first field to fix. */
  submit(): void {
    if (this.sending()) {
      return;
    }
    this.showErrors.set(true);
    const needsStudentSelection = this.recipients() === 'SELECTED';
    const unavailableSelection =
      needsStudentSelection &&
      (this.courseId() === '' ||
        this.loadingStudents() ||
        this.studentsLoadFailed() ||
        this.students().length === 0 ||
        this.selected().size === 0);
    const invalid =
      this.titleError() || this.messageError() || this.courseError() || unavailableSelection;
    if (invalid) {
      afterNextRender(
        () =>
          document
            .getElementById(MANUAL_ALERT_FORM_ID)
            ?.querySelector<HTMLElement>('[aria-invalid="true"]')
            ?.focus(),
        { injector: this.injector },
      );
      return;
    }
    const selectedOnly = this.recipients() === 'SELECTED';
    this.submitted.emit({
      courseId: this.courseId(),
      title: this.title().trim(),
      message: this.message().trim(),
      recipients: this.recipients(),
      ...(selectedOnly ? { studentIds: [...this.selected()] } : {}),
    });
  }

  private errorWhen(failed: boolean, field: string): string {
    this.i18n.lang();
    return this.showErrors() && failed ? this.i18n.t(`${KEYS}.errors.${field}`) : '';
  }
}
