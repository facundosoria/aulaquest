import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { EMPTY, Subject, catchError, concatMap, finalize, tap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDisclosure,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import { errorCode } from '../../../data-access/http-error.utils';
import { AttendanceSettingsStore } from '../../../data-access/attendance/attendance-settings.store';
import {
  ATTENDANCE_ALERT_LEVELS,
  ATTENDANCE_ALERT_TYPES,
  ATTENDANCE_STATUS_SUGGESTIONS,
  AbsenceThresholdType,
  AttendanceAlertLevel,
  AttendanceAlertRule,
  AttendanceAlertType,
  DEFAULT_ALERT_RULES,
  DEFAULT_NEXT_STUDENT_KEY,
  DEFAULT_QR_STEP_SECONDS,
  MAX_ATTENDANCE_STATUSES,
  MAX_QR_STEP_SECONDS,
  MIN_QR_STEP_SECONDS,
  UpdateAttendanceSettingsRequest,
} from '../../../data-access/attendance/attendance.models';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import {
  AttendanceStatusEdit,
  AttendanceStatusesEditorComponent,
  AttendanceStatusFieldErrors,
} from '../../../ui/attendance/attendance-statuses-editor/attendance-statuses-editor.component';

/** Dialog that asks before an alert type is hidden. */
type HideConfirmation = 'HIGH' | 'ALL' | null;

/** Wait after the last keystroke before a number is sent. */
const NUMBER_SAVE_DELAY_MS = 600;
const MIN_COUNT = 1;
const MIN_PERCENT = 1;
const MAX_PERCENT = 100;

/** Settings the cohort starts with, used by "Restablecer valores". */
const DEFAULT_SETTINGS: UpdateAttendanceSettingsRequest = {
  entryMode: 'CHECKS',
  nextStudentKey: DEFAULT_NEXT_STUDENT_KEY,
  absenceThresholdType: 'COUNT',
  absenceThresholdCount: 10,
  absenceThresholdPercent: 50,
  qrStepSeconds: DEFAULT_QR_STEP_SECONDS,
  alertRules: [...DEFAULT_ALERT_RULES],
};

/**
 * Attendance configuration of a cohort: statuses, alerts, QR time and absence threshold. How the
 * manual list is marked (keys or checkboxes, and the next key) is set in the list itself.
 */
@Component({
  selector: 'app-attendance-settings-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDisclosure,
    GenericInput,
    GenericRadioGroup,
    GenericSelect,
    GenericSwitch,
    AttendanceStatusesEditorComponent,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="settings">
      <div class="feedback" aria-live="polite">
        @if (feedback(); as message) {
          <generic-callout [tone]="feedbackIsError() ? 'danger' : 'success'">
            <p>{{ message }}</p>
          </generic-callout>
        }
      </div>

      <generic-disclosure
        [title]="'courses.attendance.settings.groups.manual.title' | t"
        [summary]="'courses.attendance.settings.groups.manual.summary' | t"
      >
        <div class="group">
          <section class="part">
            <div class="title-row">
              <h3>{{ 'courses.attendance.settings.statuses.title' | t }}</h3>
              <app-help-hint [topic]="help.attendanceStatuses" />
            </div>
            <p class="help">{{ 'courses.attendance.settings.statuses.help' | t }}</p>
            <app-attendance-statuses-editor
              [statuses]="store.statuses()"
              [readOnly]="!canWrite()"
              [serverErrors]="statusErrors()"
              (edit)="editStatus($event)"
              (remove)="askRemoveStatus($event)"
            />
            @if (canWrite()) {
              <div class="row">
                <generic-button
                  variant="secondary"
                  size="sm"
                  [disabled]="!canAddStatus() || isAddingStatus()"
                  (click)="addStatus()"
                >
                  {{ 'courses.attendance.settings.statuses.add' | t }}
                </generic-button>
                @if (!canAddStatus()) {
                  <span class="help">
                    {{ 'courses.attendance.settings.statuses.max' | t: { max: maxStatuses } }}
                  </span>
                }
              </div>
            }
          </section>
        </div>
      </generic-disclosure>

      <generic-disclosure
        [title]="'courses.attendance.settings.groups.qr.title' | t"
        [summary]="'courses.attendance.settings.groups.qr.summary' | t"
      >
        <div class="group">
          <section class="part">
            <div class="title-row">
              <h3>{{ 'courses.attendance.settings.qr.title' | t }}</h3>
              <app-help-hint [topic]="help.qrAttendance" />
            </div>
            <p class="help">{{ 'courses.attendance.settings.qr.help' | t }}</p>
            <div class="threshold qr-seconds">
              <generic-input
                type="number"
                inputmode="numeric"
                [label]="'courses.attendance.settings.qr.seconds' | t"
                [disabled]="!canWrite()"
                [error]="qrError()"
                [value]="qrText()"
                (valueChange)="onQrStep($event)"
              />
            </div>
          </section>

          <section class="part">
            <div class="title-row">
              <h3>{{ 'courses.attendance.settings.alerts.title' | t }}</h3>
              <app-help-hint [topic]="help.suspicionAlerts" />
            </div>
            <p class="help">{{ 'courses.attendance.settings.alerts.help' | t }}</p>
            <ul class="rules">
              @for (type of alertTypes; track type) {
                <li class="rule">
                  <span class="rule-copy">
                    <span class="rule-name">
                      {{ 'courses.attendance.qr.alerts.types.' + type | t }}
                    </span>
                    <span class="rule-help">
                      {{ 'courses.attendance.qr.alerts.typeHelp.' + type | t }}
                    </span>
                  </span>
                  <generic-select
                    [label]="'courses.attendance.settings.alerts.level' | t"
                    [options]="levelOptions()"
                    [disabled]="!canWrite()"
                    [value]="ruleOf(type).level"
                    (valueChange)="onRuleLevel(type, $event)"
                  />
                  <generic-switch
                    [label]="'courses.attendance.settings.alerts.show' | t"
                    [disabled]="!canWrite()"
                    [checked]="visibleOf(type)"
                    (checkedChange)="onRuleVisible(type, $event)"
                  />
                </li>
              }
            </ul>
          </section>
        </div>
      </generic-disclosure>

      <generic-disclosure
        [title]="'courses.attendance.settings.threshold.title' | t"
        [summary]="'courses.attendance.settings.groups.absences.summary' | t"
      >
        <div class="group">
          <section class="part">
            <p class="help">{{ 'courses.attendance.settings.threshold.help' | t }}</p>
            <div class="threshold">
              <generic-radio-group
                name="absence-threshold-type"
                [label]="'courses.attendance.settings.threshold.type' | t"
                [options]="thresholdTypeOptions()"
                [value]="draft().absenceThresholdType"
                (valueChange)="onThresholdType($event)"
              />
              @if (draft().absenceThresholdType === 'COUNT') {
                <generic-input
                  type="number"
                  inputmode="numeric"
                  [label]="'courses.attendance.settings.threshold.count' | t"
                  [disabled]="!canWrite()"
                  [error]="thresholdError()"
                  [value]="countText()"
                  (valueChange)="onThresholdValue('COUNT', $event)"
                />
              } @else {
                <generic-input
                  type="number"
                  inputmode="numeric"
                  [label]="'courses.attendance.settings.threshold.percent' | t"
                  [disabled]="!canWrite()"
                  [error]="thresholdError()"
                  [value]="percentText()"
                  (valueChange)="onThresholdValue('PERCENT', $event)"
                />
              }
            </div>
          </section>
        </div>
      </generic-disclosure>

      @if (canWrite()) {
        <div class="row reset-row">
          <generic-button variant="ghost" size="sm" (click)="reset()">
            {{ 'courses.attendance.settings.reset' | t }}
          </generic-button>
        </div>
      }
    </div>

    <generic-confirm-modal
      [open]="statusToDelete() !== null"
      [title]="'courses.attendance.settings.confirmDelete.title' | t"
      [message]="
        'courses.attendance.settings.confirmDelete.body' | t: { name: statusToDeleteName() }
      "
      [confirmLabel]="'courses.attendance.settings.confirmDelete.confirm' | t"
      [cancelLabel]="'courses.common.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmDeleteStatus()"
      (cancelled)="cancelDeleteStatus()"
    />

    <generic-confirm-modal
      [open]="statusToRemove() !== null"
      [title]="'courses.attendance.settings.confirmRemove.title' | t"
      [message]="'courses.attendance.settings.confirmRemove.body' | t"
      [confirmLabel]="'courses.attendance.settings.confirmRemove.confirm' | t"
      [cancelLabel]="'courses.common.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmRemoveStatus()"
      (cancelled)="cancelRemoveStatus()"
    />

    <generic-confirm-modal
      [open]="confirmation() === 'HIGH'"
      [title]="'courses.attendance.settings.confirmHigh.title' | t"
      [message]="'courses.attendance.settings.confirmHigh.body' | t"
      [confirmLabel]="'courses.attendance.settings.confirmHigh.confirm' | t"
      [cancelLabel]="'courses.common.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmHide()"
      (cancelled)="cancelHide()"
    />

    <generic-confirm-modal
      [open]="confirmation() === 'ALL'"
      [title]="'courses.attendance.settings.confirmAll.title' | t"
      [message]="'courses.attendance.settings.confirmAll.body' | t"
      [confirmLabel]="'courses.attendance.settings.confirmAll.confirm' | t"
      [cancelLabel]="'courses.common.cancel' | t"
      [destructive]="true"
      (confirmed)="confirmHide()"
      (cancelled)="cancelHide()"
    />
  `,
  styles: `
    .settings {
      display: flex;
      flex-direction: column;
      gap: var(--page-gap);
    }

    h3 {
      margin: 0 0 0.5rem;
      font-size: 1.05rem;
      color: var(--tpi-text);
    }

    .title-row {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
      margin-bottom: 0.5rem;
    }

    .title-row h3 {
      margin: 0;
    }

    /* What a folded group holds: its parts one under the other. */
    .group {
      display: flex;
      flex-direction: column;
      gap: 1.5rem;
      padding-top: 0.75rem;
    }

    .help {
      margin: 0 0 0.75rem;
      color: var(--text-secondary);
    }

    .row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem;
      margin-top: 0.75rem;
    }

    /* Its text sits on the line of the button, not above it. */
    .row .help {
      margin: 0;
    }

    /* The title and the help above already say what the number is: the label stays for screen readers. */
    /* TODO(ui-kit): GenericInput cannot hide its label, so it is hidden from here. */
    :host ::ng-deep .qr-seconds .tpi-field label {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    .reset-row {
      margin-top: 0;
    }

    .threshold {
      display: flex;
      flex-wrap: wrap;
      gap: 1rem;
    }

    .rules {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    @media (max-width: 48rem) {
      .rules {
        grid-template-columns: 1fr;
      }
    }

    .rule {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: 0.75rem 1.5rem;
      padding: 0.75rem;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-control);
    }

    .rule-copy {
      display: flex;
      flex: 1 1 12rem;
      flex-direction: column;
      gap: 0.25rem;
      align-self: center;
    }

    .rule-name {
      font-weight: 600;
      color: var(--text-primary);
    }

    .rule-help {
      font-size: var(--fs-small, 0.875rem);
      color: var(--text-secondary);
    }
  `,
})
export class AttendanceSettingsPageComponent {
  protected readonly store = inject(AttendanceSettingsStore);
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  /** Settings held when a failed save asked for a reload; the number texts follow the next ones. */
  private resyncFrom: { settings: unknown } | undefined;
  private thresholdTimer: ReturnType<typeof setTimeout> | undefined;
  private qrTimer: ReturnType<typeof setTimeout> | undefined;
  private readonly settingsChanges = new Subject<UpdateAttendanceSettingsRequest>();
  private readonly pendingSaves = signal(0);

  protected readonly maxStatuses = MAX_ATTENDANCE_STATUSES;
  protected readonly alertTypes = ATTENDANCE_ALERT_TYPES;
  protected readonly canWrite = this.facade.canWriteAttendance;
  /** Help of the statuses, the QR and the suspicion alerts, beside their headings. */
  protected readonly help = COURSES_HELP_TOPICS;

  /** Keep newer edits visible until every queued settings snapshot has been saved. */
  protected readonly draft = linkedSignal({
    source: () => ({ settings: this.store.settings(), pending: this.pendingSaves() }),
    computation: (source, previous): UpdateAttendanceSettingsRequest => {
      if (source.pending > 0 && previous) return previous.value;
      const { statuses: _statuses, ...settings } = source.settings ?? {
        ...DEFAULT_SETTINGS,
        statuses: [],
      };
      return settings;
    },
  });

  // Each switch shows what the professor just chose, so a refused change can be put back.
  private readonly visibility = linkedSignal<Record<AttendanceAlertType, boolean>>(
    () =>
      Object.fromEntries(
        ATTENDANCE_ALERT_TYPES.map(type => [
          type,
          this.ruleIn(this.draft().alertRules, type).visible,
        ]),
      ) as Record<AttendanceAlertType, boolean>,
  );

  protected readonly feedback = signal('');
  protected readonly feedbackIsError = signal(false);
  protected readonly statusErrors = signal<Record<string, AttendanceStatusFieldErrors>>({});
  protected readonly isAddingStatus = signal(false);
  protected readonly confirmation = signal<HideConfirmation>(null);
  /** Status whose removal waits for the professor to confirm it, because records carry it. */
  protected readonly statusToRemove = signal<string | null>(null);
  /** Status the professor asked to remove, waiting for the first confirmation. */
  protected readonly statusToDelete = signal<string | null>(null);
  protected readonly statusToDeleteName = computed(
    () => this.store.statuses().find(status => status.id === this.statusToDelete())?.name ?? '',
  );
  protected readonly thresholdError = signal('');
  protected readonly qrError = signal('');

  /** Type whose hiding the open dialog is asking about, and whether everything ends up hidden. */
  private pendingType: AttendanceAlertType | null = null;
  private pendingAllHidden = false;

  protected readonly countText = signal('');
  protected readonly percentText = signal('');
  protected readonly qrText = signal('');

  protected readonly canAddStatus = computed(
    () => this.store.statuses().length < MAX_ATTENDANCE_STATUSES,
  );

  protected readonly thresholdTypeOptions = computed<GenericRadioOption[]>(() => [
    {
      value: 'COUNT',
      label: this.i18n.t('courses.attendance.settings.threshold.typeCount'),
      disabled: !this.canWrite(),
    },
    {
      value: 'PERCENT',
      label: this.i18n.t('courses.attendance.settings.threshold.typePercent'),
      disabled: !this.canWrite(),
    },
  ]);

  protected readonly levelOptions = computed<GenericSelectOption[]>(() =>
    ATTENDANCE_ALERT_LEVELS.map(level => ({
      value: level,
      label: this.i18n.t(`courses.attendance.qr.alerts.levels.${level}`),
    })),
  );

  constructor() {
    this.settingsChanges
      .pipe(
        concatMap(request =>
          this.store.saveSettings(request).pipe(
            tap(() => this.saved()),
            catchError((error: unknown) => {
              this.fail(error);
              // A newer complete snapshot can still succeed; reload only when the queue is empty.
              if (this.pendingSaves() === 1) {
                this.resyncFrom = { settings: this.store.settings() };
                this.store.reload();
              }
              return EMPTY;
            }),
            finalize(() => this.pendingSaves.update(count => count - 1)),
          ),
        ),
        takeUntilDestroyed(),
      )
      .subscribe();
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.thresholdTimer);
      clearTimeout(this.qrTimer);
    });
    this.syncNumberText();

    // After a failed save the draft goes back to the reloaded settings, and so do the inputs.
    effect(() => {
      const settings = this.store.settings();
      if (this.resyncFrom && settings !== this.resyncFrom.settings) {
        this.resyncFrom = undefined;
        untracked(() => this.syncNumberText());
      }
    });
  }

  // ------------------------------------------------------------------ statuses

  protected addStatus(): void {
    const statuses = this.store.statuses();
    const taken = new Set(statuses.filter(s => s.active).map(s => s.letter));
    const suggestion = ATTENDANCE_STATUS_SUGGESTIONS.find(item => !taken.has(item.letter));
    const letter = suggestion?.letter ?? this.firstFreeLetter(taken);
    this.isAddingStatus.set(true);
    this.store
      .createStatus({
        name: suggestion
          ? this.i18n.t(suggestion.nameKey)
          : this.i18n.t('courses.attendance.settings.statuses.newName'),
        letter,
        color: 'GRAY',
      })
      .subscribe({
        next: () => {
          this.isAddingStatus.set(false);
          this.saved();
        },
        error: (error: unknown) => {
          this.isAddingStatus.set(false);
          this.fail(error);
        },
      });
  }

  protected editStatus(edit: AttendanceStatusEdit): void {
    this.store.updateStatus(edit.statusId, edit.changes).subscribe({
      next: () => {
        this.setStatusError(edit.statusId, {});
        this.saved();
      },
      error: (error: unknown) => {
        const field = this.fieldOfCode(errorCode(error) ?? '');
        if (field) {
          this.setStatusError(edit.statusId, {
            [field]: attendanceErrorMessage(error, this.i18n),
          });
        } else {
          this.fail(error);
        }
      },
    });
  }

  protected askRemoveStatus(statusId: string): void {
    this.statusToDelete.set(statusId);
  }

  protected confirmDeleteStatus(): void {
    const statusId = this.statusToDelete();
    this.statusToDelete.set(null);
    if (statusId) this.removeStatus(statusId);
  }

  protected cancelDeleteStatus(): void {
    this.statusToDelete.set(null);
  }

  protected removeStatus(statusId: string, force = false): void {
    this.store.deleteStatus(statusId, force).subscribe({
      next: () => this.saved(),
      error: (error: unknown) => {
        // Records carry the status: ask before removing it from all of them.
        if (!force && errorCode(error) === 'STATUS_HAS_RECORDS') {
          this.statusToRemove.set(statusId);
        } else {
          this.fail(error);
        }
      },
    });
  }

  protected confirmRemoveStatus(): void {
    const statusId = this.statusToRemove();
    this.statusToRemove.set(null);
    if (statusId) this.removeStatus(statusId, true);
  }

  protected cancelRemoveStatus(): void {
    this.statusToRemove.set(null);
  }

  // ------------------------------------------------------------------ alerts

  protected ruleOf(type: AttendanceAlertType): AttendanceAlertRule {
    return this.ruleIn(this.draft().alertRules, type);
  }

  protected visibleOf(type: AttendanceAlertType): boolean {
    return this.visibility()[type];
  }

  protected onRuleLevel(type: AttendanceAlertType, level: string): void {
    if (!ATTENDANCE_ALERT_LEVELS.includes(level as AttendanceAlertLevel)) return;
    if (level === this.ruleOf(type).level) return;
    this.persistRule({ ...this.ruleOf(type), level: level as AttendanceAlertLevel });
  }

  protected onRuleVisible(type: AttendanceAlertType, visible: boolean): void {
    this.visibility.update(current => ({ ...current, [type]: visible }));
    if (visible) {
      this.persistRule({ ...this.ruleOf(type), visible: true });
      return;
    }
    const othersHidden = ATTENDANCE_ALERT_TYPES.filter(other => other !== type).every(
      other => !this.visibility()[other],
    );
    this.pendingType = type;
    this.pendingAllHidden = othersHidden;
    if (this.ruleOf(type).level === 'HIGH') {
      this.confirmation.set('HIGH');
    } else if (othersHidden) {
      this.confirmation.set('ALL');
    } else {
      this.confirmHide();
    }
  }

  protected confirmHide(): void {
    const type = this.pendingType;
    if (!type) return;
    if (this.confirmation() === 'HIGH' && this.pendingAllHidden) {
      this.confirmation.set('ALL');
      return;
    }
    this.pendingType = null;
    this.confirmation.set(null);
    this.persistRule({ ...this.ruleOf(type), visible: false });
  }

  protected cancelHide(): void {
    const type = this.pendingType;
    this.pendingType = null;
    this.confirmation.set(null);
    if (type) this.visibility.update(current => ({ ...current, [type]: true }));
  }

  // ------------------------------------------------------------------ QR time

  protected onQrStep(raw: string): void {
    this.qrText.set(raw);
    clearTimeout(this.qrTimer);
    this.qrTimer = setTimeout(() => this.commitQrStep(raw), NUMBER_SAVE_DELAY_MS);
  }

  // ------------------------------------------------------------------ threshold

  protected onThresholdType(type: string | undefined): void {
    if (type === 'COUNT' || type === 'PERCENT') {
      this.thresholdError.set('');
      this.persist({ absenceThresholdType: type });
    }
  }

  protected onThresholdValue(type: AbsenceThresholdType, raw: string): void {
    (type === 'COUNT' ? this.countText : this.percentText).set(raw);
    clearTimeout(this.thresholdTimer);
    this.thresholdTimer = setTimeout(() => this.commitThreshold(type, raw), NUMBER_SAVE_DELAY_MS);
  }

  /** Puts the statuses' companions back to their defaults; how the list is marked stays as it is. */
  protected reset(): void {
    const { entryMode, nextStudentKey } = this.draft();
    this.qrError.set('');
    this.thresholdError.set('');
    this.persist({ ...DEFAULT_SETTINGS, entryMode, nextStudentKey });
  }

  // ------------------------------------------------------------------ internals

  private commitQrStep(raw: string): void {
    const value = Number(raw);
    if (
      raw.trim() === '' ||
      !Number.isInteger(value) ||
      value < MIN_QR_STEP_SECONDS ||
      value > MAX_QR_STEP_SECONDS
    ) {
      this.qrError.set(
        this.i18n.t('courses.attendance.settings.qr.range', {
          min: MIN_QR_STEP_SECONDS,
          max: MAX_QR_STEP_SECONDS,
        }),
      );
      return;
    }
    this.qrError.set('');
    this.persist({ qrStepSeconds: value });
  }

  private commitThreshold(type: AbsenceThresholdType, raw: string): void {
    const value = Number(raw);
    const valid =
      raw.trim() !== '' &&
      Number.isInteger(value) &&
      (type === 'COUNT' ? value >= MIN_COUNT : value >= MIN_PERCENT && value <= MAX_PERCENT);
    if (!valid) {
      this.thresholdError.set(
        type === 'COUNT'
          ? this.i18n.t('courses.attendance.settings.threshold.countRange')
          : this.i18n.t('courses.attendance.settings.threshold.range', {
              min: MIN_PERCENT,
              max: MAX_PERCENT,
            }),
      );
      return;
    }
    this.thresholdError.set('');
    this.persist(
      type === 'COUNT' ? { absenceThresholdCount: value } : { absenceThresholdPercent: value },
    );
  }

  private persistRule(rule: AttendanceAlertRule): void {
    const rules = ATTENDANCE_ALERT_TYPES.map(type =>
      type === rule.type ? rule : this.ruleOf(type),
    );
    this.persist({ alertRules: rules });
  }

  /** Sends the whole settings with one change on top; the page shows what was last asked for. */
  private persist(patch: Partial<UpdateAttendanceSettingsRequest>): void {
    if (!this.canWrite()) return;
    const next: UpdateAttendanceSettingsRequest = { ...this.draft(), ...patch };
    this.pendingSaves.update(count => count + 1);
    this.draft.set(next);
    this.syncNumberText();
    this.settingsChanges.next(next);
  }

  private ruleIn(
    rules: readonly AttendanceAlertRule[],
    type: AttendanceAlertType,
  ): AttendanceAlertRule {
    return (
      rules.find(rule => rule.type === type) ??
      DEFAULT_ALERT_RULES.find(rule => rule.type === type) ?? { type, level: 'LOW', visible: true }
    );
  }

  private syncNumberText(): void {
    const draft = this.draft();
    this.countText.set(String(draft.absenceThresholdCount));
    this.percentText.set(String(draft.absenceThresholdPercent));
    this.qrText.set(String(draft.qrStepSeconds));
  }

  private firstFreeLetter(taken: Set<string>): string {
    const next = this.draft().nextStudentKey.toUpperCase();
    const free = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'
      .split('')
      .find(letter => !taken.has(letter) && letter !== next);
    return free ?? 'X';
  }

  private fieldOfCode(code: string): keyof AttendanceStatusFieldErrors | undefined {
    if (['INVALID_LETTER', 'DUPLICATE_LETTER', 'LETTER_USED_AS_NEXT_KEY'].includes(code)) {
      return 'letter';
    }
    if (['EMPTY_NAME', 'NAME_TOO_LONG'].includes(code)) return 'name';
    return undefined;
  }

  private setStatusError(statusId: string, errors: AttendanceStatusFieldErrors): void {
    this.statusErrors.update(all => ({ ...all, [statusId]: errors }));
  }

  private saved(): void {
    this.feedback.set('');
    this.toast.success(this.i18n.t('courses.attendance.settings.saved'));
  }

  private fail(error: unknown): void {
    this.feedbackIsError.set(true);
    this.feedback.set(attendanceErrorMessage(error, this.i18n));
  }
}
