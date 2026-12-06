import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDateTimeField,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import {
  StudentException,
  StudentExceptionFailure,
  StudentExceptionRequest,
  STUDENT_EXCEPTION_NOTE_MAX_LENGTH,
  allowedRetriesOf,
  instantOfLocalDateTime,
  localDateTimeOf,
  studentExceptionProblem,
} from '../../../../roadmap/data-access/student-exceptions/student-exception.models';

/**
 * Drawer where the professor reopens a challenge for one student: their own closing instant, the
 * total of attempts (it replaces the node's) and a note. It only shows and checks the values; the
 * page saves, removes and reports the backend's answer. An exception that already exists is edited
 * in place and can be removed.
 */
@Component({
  selector: 'app-student-exception-drawer',
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericDateTimeField,
    GenericDrawer,
    GenericInput,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './student-exception-drawer.component.html',
  styleUrl: './student-exception-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentExceptionDrawerComponent {
  /** Name of the student the exception is for; empty when the drawer reopens a batch of students. */
  readonly studentName = input<string>('');
  /** Names of the students a batch reopening is for; empty for one student. */
  readonly batchNames = input<readonly string[]>([]);
  /** The exception the student already has on this node, or null to create one. */
  readonly current = input<StudentException | null>(null);
  readonly saving = input(false);
  /** Why the last save was refused, or null. */
  readonly failure = input<StudentExceptionFailure | null>(null);
  /** Students of a batch who already have a reopening that saving replaces; 0 for none. */
  readonly overwriteCount = input(0);

  /** A batch writes the same values to every listed student; no current exception is edited then. */
  readonly isBatch = computed(() => this.batchNames().length > 0);

  /** Values the professor sees; they start from the current exception when there is one. */
  readonly until = linkedSignal(() => localDateTimeOf(this.current()?.availableUntil ?? null));
  readonly retries = linkedSignal(() => this.current()?.allowedRetries?.toString() ?? '');
  readonly note = linkedSignal(() => this.current()?.note ?? '');
  /** Errors are shown once the professor tries to save, not while typing. */
  readonly submitted = signal(false);
  /** The professor was told that saving replaces existing reopenings and has to confirm it. */
  readonly overwriteAsked = signal(false);
  /** The instant the values are checked against; refreshed on every save so a past date is caught. */
  private readonly now = signal(Date.now());

  readonly noteMaxLength = STUDENT_EXCEPTION_NOTE_MAX_LENGTH;

  /** The request the values make; the page sends it as it is. */
  readonly request = computed<StudentExceptionRequest>(() => ({
    availableUntil: instantOfLocalDateTime(this.until()),
    allowedRetries: allowedRetriesOf(this.retries()),
    note: this.note().trim() || null,
  }));

  readonly problem = computed(() => studentExceptionProblem(this.request(), this.now()));
  /** The problem to show, once the professor tried to save. */
  readonly shownProblem = computed(() => (this.submitted() ? this.problem() : ''));
  readonly untilError = computed(() =>
    this.shownProblem() === 'pastDate' ? 'studentException.validation.pastDate' : '',
  );
  readonly retriesError = computed(() =>
    this.shownProblem() === 'negativeRetries' ? 'studentException.validation.negativeRetries' : '',
  );
  readonly noteError = computed(() =>
    this.shownProblem() === 'note' ? 'studentException.validation.note' : '',
  );

  /** Emitted with the values the professor saved, when they are valid. */
  readonly saved = output<StudentExceptionRequest>();
  /** The professor asked to remove the exception the student has. */
  readonly removed = output<void>();
  readonly closed = output<void>();

  /** Saves the values, or shows what is wrong with them. */
  save(): void {
    this.submitted.set(true);
    this.now.set(Date.now());
    if (this.problem() || this.saving()) return;
    // A batch that replaces reopenings asks once more: the first press shows what is replaced.
    if (this.overwriteCount() > 0 && !this.overwriteAsked()) {
      this.overwriteAsked.set(true);
      return;
    }
    this.saved.emit(this.request());
  }
}
