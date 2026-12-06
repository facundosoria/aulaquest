import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericInput,
  GenericModal,
  GenericRadioGroup,
  type GenericRadioOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format/regional-format.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { attendanceClassDay } from '../../../data-access/attendance/attendance-class-day';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  AttendanceClass,
  AttendanceMethod,
  DEFAULT_QR_CLASS_LABEL,
  MAX_ATTENDANCE_LABEL_LENGTH,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_HELP_TOPICS } from '../../../help-topics';

/** i18n key of the name of each way of taking attendance. */
const METHOD_NAMES: Record<AttendanceMethod, string> = {
  MANUAL: 'courses.attendance.start.manual.title',
  QR: 'courses.attendance.start.qr.title',
  QR_EXIT: 'courses.attendance.start.qrExit.title',
};

/**
 * Today's class at the top of the attendance module: the ways of taking attendance, and the way
 * back to the class still running. Opening another class of a kind the day already has asks first,
 * and lets the professor pick which of those classes to continue instead.
 */
@Component({
  selector: 'app-attendance-today-card',
  standalone: true,
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericIcon,
    GenericInput,
    GenericModal,
    GenericRadioGroup,
    OverlayFocusDirective,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-card padding="md">
      <section class="today" aria-labelledby="attendance-today-title">
        <generic-icon class="icon" name="calendar" aria-hidden="true" />
        <div class="copy">
          <div class="title-row">
            <h3 id="attendance-today-title">
              {{ 'courses.attendance.today.title' | t: { day: todayLabel() } }}
            </h3>
            <app-help-hint [topic]="help.qrAttendance" />
          </div>
          <p>
            @if (today.error()) {
              {{ 'courses.attendance.today.loadError' | t }}
            } @else if (runningClass(); as running) {
              {{ 'courses.attendance.today.running' | t: { method: methodName(running) } }}
            } @else if (todayClasses().length > 0) {
              {{ 'courses.attendance.today.done' | t }}
            } @else {
              {{ 'courses.attendance.today.none' | t }}
            }
          </p>
        </div>

        <div class="actions">
          @if (today.error()) {
            <generic-button variant="secondary" size="sm" (click)="today.reload()">
              {{ 'common.actions.retry' | t }}
            </generic-button>
          }
          @if (runningClass(); as running) {
            <a
              genericButton
              variant="primary"
              size="sm"
              [routerLink]="classLink(running)"
              [queryParams]="running.method === 'MANUAL' ? { classId: running.id } : null"
            >
              {{ 'courses.attendance.today.resume' | t }}
            </a>
          }
          <!-- Another class can be opened the same day, even while one is running. -->
          <generic-button
            variant="secondary"
            size="sm"
            [disabled]="!canWrite() || isOpening()"
            (click)="openList('MANUAL')"
          >
            {{ openingLabel('MANUAL') | t }}
          </generic-button>
          <generic-button
            variant="secondary"
            size="sm"
            [disabled]="!canWrite() || isOpening()"
            (click)="openList('QR_EXIT')"
          >
            {{ openingLabel('QR_EXIT') | t }}
          </generic-button>
          <generic-button
            [variant]="runningClass() ? 'secondary' : 'primary'"
            size="sm"
            [disabled]="!canWrite() || isOpening()"
            (click)="openList('QR')"
          >
            {{ openingLabel('QR') | t }}
          </generic-button>
        </div>
      </section>

      @if (errorMessage()) {
        <generic-callout tone="danger" [title]="'courses.attendance.start.errorTitle' | t">
          <p>{{ errorMessage() }}</p>
        </generic-callout>
      }
    </generic-card>

    <generic-modal
      appOverlayFocus
      size="sm"
      [open]="existingClasses().length > 0"
      [title]="'courses.attendance.start.existing.title' | t"
      [closeLabel]="'courses.common.close' | t"
      (closed)="dismissExisting()"
    >
      @if (existingOptions().length > 1) {
        <p>{{ 'courses.attendance.start.existing.bodyMany' | t }}</p>
        <generic-radio-group
          name="attendance-existing-class"
          orientation="vertical"
          [label]="'courses.attendance.start.existing.pickLabel' | t"
          [options]="existingOptions()"
          [(value)]="selectedExistingId"
        />
      } @else {
        <p>{{ 'courses.attendance.start.existing.body' | t }}</p>
      }
      <generic-input
        [label]="'courses.attendance.start.existing.labelField' | t"
        [hint]="'courses.attendance.start.existing.labelHint' | t"
        [maxlength]="maxLabelLength"
        [(value)]="newLabel"
      />
      <div class="modal-actions">
        <generic-button variant="secondary" cdkFocusInitial (click)="continueExisting()">
          {{ 'courses.attendance.start.existing.continue' | t }}
        </generic-button>
        <generic-button variant="primary" [disabled]="isOpening()" (click)="createAnother()">
          {{ 'courses.attendance.start.existing.createAnother' | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styles: `
    :host {
      display: block;
    }

    .today {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 1rem;
    }

    .icon {
      flex-shrink: 0;
      color: var(--tpi-primary);
    }

    .copy {
      display: flex;
      flex: 1 1 18rem;
      flex-direction: column;
      gap: 0.25rem;
      min-width: 0;
    }

    .title-row {
      display: flex;
      align-items: center;
      gap: var(--space-1);
    }

    h3 {
      margin: 0;
      font-size: var(--fs-h3);
      color: var(--tpi-text);
    }

    p {
      margin: 0;
      font-size: var(--fs-ui);
      color: var(--tpi-text-secondary);
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    generic-callout {
      display: block;
      margin-top: 1rem;
    }

    /* Both buttons stay on one line; the text shrinks with the width of the dialog. */
    .modal-actions {
      display: flex;
      flex-wrap: nowrap;
      gap: 0.5rem;
      margin-top: 1rem;
      container-type: inline-size;
    }

    .modal-actions generic-button {
      flex: 1 1 0;
      min-width: 0;
    }

    .modal-actions ::ng-deep .tpi-btn {
      width: 100%;
      justify-content: center;
      padding-inline: 0.5rem;
      font-size: clamp(0.7rem, 3.6cqi, 0.9rem);
      white-space: nowrap;
    }
  `,
})
export class AttendanceTodayCardComponent {
  private readonly service = inject(AttendanceService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly cohortId = input<string>();

  protected readonly canWrite = this.facade.canWriteAttendance;
  protected readonly maxLabelLength = MAX_ATTENDANCE_LABEL_LENGTH;
  /** Help of the QR attendance, beside the title of the card. */
  protected readonly help = COURSES_HELP_TOPICS;
  protected readonly isOpening = signal(false);
  protected readonly errorMessage = signal('');
  /** Classes the cohort already has today; the dialog shows while there are any. */
  protected readonly existingClasses = signal<AttendanceClass[]>([]);
  /** Class of today to continue; the latest one until the professor picks another. */
  protected readonly selectedExistingId = linkedSignal(
    () => this.existingClasses().at(-1)?.id ?? '',
  );
  /** Today's classes of that kind, numbered in the order they were opened. */
  protected readonly existingOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return this.existingClasses().map((item, index) => ({
      value: item.id,
      label: this.i18n.t('courses.attendance.start.existing.option', {
        number: index + 1,
        method: this.methodName(item),
      }),
      description: this.i18n.t(
        item.status === 'OPEN'
          ? 'courses.attendance.start.existing.running'
          : 'courses.attendance.start.existing.closed',
      ),
    }));
  });
  protected readonly newLabel = signal('');
  /** Way of taking attendance the professor is opening a class for. */
  private pendingMethod: AttendanceMethod = 'MANUAL';
  /** Method whose button is opening a class, to say so on that button only. */
  private readonly openingMethod = signal<AttendanceMethod | null>(null);

  protected readonly activeCohortId = computed(() => this.cohortId() ?? this.facade.cohort()?.id);

  /** Today in the platform's time zone, the same day the class page calls «hoy». */
  private readonly todayKey = computed(() => this.regionalFormat.todayKey());
  /** Classes of today, to tell a class still running from a day already taken. */
  protected readonly today = this.service.classesOfDayResource(
    () => this.activeCohortId(),
    () => this.todayKey(),
  );
  protected readonly todayClasses = computed(() => this.today.value() ?? []);
  /** The latest class of today that is still open: the card leads back to it. */
  protected readonly runningClass = computed(() =>
    [...this.todayClasses()].reverse().find(item => item.status === 'OPEN'),
  );
  protected readonly todayLabel = computed(
    () => attendanceClassDay(this.todayKey(), this.i18n.locale()) ?? this.todayKey(),
  );

  protected methodName(item: AttendanceClass): string {
    const name = this.i18n.t(METHOD_NAMES[item.method]);
    const label = item.label?.trim();
    return label && label !== DEFAULT_QR_CLASS_LABEL ? `${name} · ${label}` : name;
  }

  protected openingLabel(method: AttendanceMethod): string {
    if (this.openingMethod() !== method) return METHOD_NAMES[method];
    return method === 'MANUAL'
      ? 'courses.attendance.start.manual.opening'
      : method === 'QR'
        ? 'courses.attendance.start.qr.opening'
        : 'courses.attendance.start.qrExit.opening';
  }

  /** Page of a running class; a manual one also needs `classId` in the query. */
  protected classLink(target: AttendanceClass): unknown[] {
    const base = ['/courses', this.activeCohortId(), 'attendance'];
    if (target.method === 'QR') return [...base, 'qr', target.id];
    if (target.method === 'QR_EXIT') return [...base, 'exit', target.id];
    return [...base, 'manual'];
  }

  /** Opens today's class: asks before creating a second one of the same kind for the same date. */
  protected openList(method: AttendanceMethod): void {
    const cohortId = this.activeCohortId();
    if (!cohortId || this.isOpening()) return;
    this.pendingMethod = method;
    this.openingMethod.set(method);
    this.isOpening.set(true);
    this.errorMessage.set('');

    this.service.classesOfDay(cohortId, this.todayKey()).subscribe({
      next: allClasses => {
        const classes = allClasses.filter(item => item.method === method);
        if (classes.length > 0) {
          this.existingClasses.set(classes);
          this.stopOpening();
        } else {
          this.createClass(cohortId, '');
        }
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  protected continueExisting(): void {
    const existing = this.existingClasses();
    const chosen = existing.find(item => item.id === this.selectedExistingId()) ?? existing.at(-1);
    this.existingClasses.set([]);
    if (chosen) this.goToList(chosen);
  }

  protected createAnother(): void {
    const cohortId = this.activeCohortId();
    if (!cohortId) return;
    this.isOpening.set(true);
    this.openingMethod.set(this.pendingMethod);
    this.createClass(cohortId, this.newLabel().trim());
  }

  protected dismissExisting(): void {
    this.existingClasses.set([]);
  }

  private createClass(cohortId: string, typedLabel: string): void {
    // A class taken with the QR is marked "QR" in the history unless the professor wrote a note.
    const label = typedLabel || (this.pendingMethod === 'QR' ? DEFAULT_QR_CLASS_LABEL : '');
    this.service
      .createClass(cohortId, { method: this.pendingMethod, ...(label ? { label } : {}) })
      .subscribe({
        next: created => {
          this.existingClasses.set([]);
          this.newLabel.set('');
          this.goToList(created);
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  private goToList(target: AttendanceClass): void {
    this.stopOpening();
    const base = ['/courses', this.activeCohortId(), 'attendance'];
    if (target.method === 'QR') {
      void this.router.navigate([...base, 'qr', target.id]);
    } else if (target.method === 'QR_EXIT') {
      void this.router.navigate([...base, 'exit', target.id]);
    } else {
      void this.router.navigate([...base, 'manual'], { queryParams: { classId: target.id } });
    }
  }

  private stopOpening(): void {
    this.isOpening.set(false);
    this.openingMethod.set(null);
  }

  private fail(error: unknown): void {
    this.stopOpening();
    this.errorMessage.set(attendanceErrorMessage(error, this.i18n));
  }
}
