import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCheckbox,
  GenericInput,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  AttendanceStatus,
  AttendanceStatusColor,
  UpdateAttendanceStatusRequest,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceStatusChipComponent } from '../attendance-status-chip/attendance-status-chip.component';

/** A change the professor made to one status, ready to be sent. */
export interface AttendanceStatusEdit {
  statusId: string;
  changes: UpdateAttendanceStatusRequest;
}

/** Validation message per editable field of a status. */
export interface AttendanceStatusFieldErrors {
  name?: string;
  letter?: string;
}

/** Wait after the last keystroke before a change is sent. */
const SAVE_DELAY_MS = 600;

/** Text fields of a status that are typed, so they wait for the professor to stop. */
type TextField = 'name' | 'letter';

/**
 * Table of the statuses of a cohort. Every cell edits its status in place; the editor validates
 * what it can and emits the change, and the page decides what to do with it.
 */
@Component({
  selector: 'app-attendance-statuses-editor',
  standalone: true,
  imports: [
    GenericButton,
    GenericCheckbox,
    GenericInput,
    GenericTable,
    GenericTableCell,
    AttendanceStatusChipComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-table
      [caption]="'courses.attendance.settings.statuses.title' | t"
      [columns]="columns()"
      [rows]="rows()"
      [searchable]="false"
      [pageSize]="pageSize()"
      [emptyMessage]="'courses.attendance.settings.statuses.empty' | t"
    >
      <ng-template genericTableCell="color" let-row>
        <span class="color-chip">
          <app-attendance-status-chip [letter]="row['letter']" [color]="colorOf(row['id'])" />
        </span>
      </ng-template>
      <ng-template genericTableCell="name" let-row>
        <generic-input
          [label]="'courses.attendance.settings.statuses.name' | t"
          [disabled]="readOnly() || isSystem(row['id'])"
          [value]="fieldValue(row['id'], 'name')"
          [error]="errorOf(row['id'], 'name')"
          [maxlength]="24"
          (valueChange)="onText(row['id'], 'name', $event)"
        />
      </ng-template>
      <ng-template genericTableCell="letter" let-row>
        <generic-input
          [label]="'courses.attendance.settings.statuses.letter' | t"
          [disabled]="readOnly()"
          [value]="fieldValue(row['id'], 'letter')"
          [error]="errorOf(row['id'], 'letter')"
          [maxlength]="1"
          (valueChange)="onText(row['id'], 'letter', $event)"
        />
      </ng-template>
      <ng-template genericTableCell="active" let-row>
        <generic-checkbox
          [label]="'courses.attendance.settings.statuses.active' | t"
          [disabled]="readOnly() || isSystem(row['id'])"
          [checked]="row['active'] === true"
          (checkedChange)="onActive(row['id'], $event)"
        />
      </ng-template>
      <ng-template genericTableCell="remove" let-row>
        @if (!isSystem(row['id'])) {
          <generic-button
            variant="ghost"
            size="sm"
            [destructive]="true"
            [disabled]="readOnly()"
            (click)="remove.emit(row['id'])"
          >
            {{ 'courses.attendance.settings.statuses.remove' | t }}
          </generic-button>
        }
      </ng-template>
    </generic-table>
  `,
  styles: `
    :host {
      display: block;
    }

    /* Every cell of a row sits on the same line: the labels stay for screen readers only. */
    /* TODO(ui-kit): GenericInput cannot hide its label, so it is hidden from here. */
    :host ::ng-deep .tpi-field label {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    :host ::ng-deep table.tpi-data td {
      vertical-align: middle;
    }

    .color-chip {
      display: flex;
      align-items: center;
      min-height: 2.25rem;
    }
  `,
})
export class AttendanceStatusesEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();

  readonly statuses = input.required<AttendanceStatus[]>();
  readonly readOnly = input<boolean>(false);
  /** Messages the page got from the backend, per status id. */
  readonly serverErrors = input<Record<string, AttendanceStatusFieldErrors>>({});

  /** A change that passed the client validation. */
  readonly edit = output<AttendanceStatusEdit>();
  /** The professor asked to remove a custom status. */
  readonly remove = output<string>();

  /** What the professor has typed and was not saved yet. */
  private readonly drafts = signal<Record<string, Partial<Record<TextField, string>>>>({});
  private readonly localErrors = signal<Record<string, AttendanceStatusFieldErrors>>({});

  protected readonly pageSize = computed(() => Math.max(this.statuses().length, 1));

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'color', header: this.i18n.t('courses.attendance.settings.statuses.preview') },
    { key: 'name', header: this.i18n.t('courses.attendance.settings.statuses.name') },
    { key: 'letter', header: this.i18n.t('courses.attendance.settings.statuses.letter') },
    { key: 'active', header: this.i18n.t('courses.attendance.settings.statuses.active') },
    { key: 'remove', header: this.i18n.t('courses.attendance.settings.statuses.removeHeader') },
  ]);

  protected readonly rows = computed(() =>
    this.statuses().map(status => ({
      id: status.id,
      color: status.color,
      name: status.name,
      letter: this.fieldValue(status.id, 'letter'),
      active: status.active,
      remove: '',
    })),
  );

  constructor() {
    inject(DestroyRef).onDestroy(() => this.timers.forEach(timer => clearTimeout(timer)));
  }

  protected isSystem(statusId: unknown): boolean {
    return this.find(statusId)?.systemDefined === true;
  }

  protected colorOf(statusId: unknown): AttendanceStatusColor {
    return this.find(statusId)?.color ?? 'GRAY';
  }

  protected fieldValue(statusId: unknown, field: TextField): string {
    const id = String(statusId);
    const draft = this.drafts()[id]?.[field];
    if (draft !== undefined) return draft;
    const status = this.find(id);
    if (!status) return '';
    return status[field];
  }

  protected errorOf(statusId: unknown, field: TextField): string {
    const id = String(statusId);
    return this.localErrors()[id]?.[field] ?? this.serverErrors()[id]?.[field] ?? '';
  }

  protected onActive(statusId: unknown, active: boolean): void {
    const id = String(statusId);
    if (active !== this.find(id)?.active) {
      this.edit.emit({ statusId: id, changes: { active } });
    }
  }

  protected onText(statusId: unknown, field: TextField, raw: string): void {
    const id = String(statusId);
    const text = field === 'letter' ? raw.toUpperCase() : raw;
    this.drafts.update(all => ({ ...all, [id]: { ...all[id], [field]: text } }));

    const timerKey = `${id}:${field}`;
    clearTimeout(this.timers.get(timerKey));
    this.timers.set(
      timerKey,
      setTimeout(() => this.commit(id, field), SAVE_DELAY_MS),
    );
  }

  private commit(statusId: string, field: TextField): void {
    const status = this.find(statusId);
    const text = this.drafts()[statusId]?.[field];
    if (!status || text === undefined) return;

    const error = this.validate(status, field, text);
    this.setLocalError(statusId, field, error);
    if (error) return;

    const changes: UpdateAttendanceStatusRequest =
      field === 'letter' ? { letter: text.trim() } : { name: text.trim() };
    const unchanged = changes[field] === status[field];
    this.clearDraft(statusId, field);
    if (!unchanged) {
      this.edit.emit({ statusId, changes });
    }
  }

  private validate(status: AttendanceStatus, field: TextField, text: string): string {
    if (field === 'name') {
      return text.trim() ? '' : this.i18n.t('courses.attendance.settings.errors.emptyName');
    }
    if (field === 'letter') {
      const letter = text.trim().toUpperCase();
      if (!/^[A-ZÑ]$/.test(letter)) {
        return this.i18n.t('courses.attendance.settings.errors.invalidLetter');
      }
      const clash = this.statuses().find(
        other => other.active && other.id !== status.id && other.letter === letter,
      );
      return clash
        ? this.i18n.t('courses.attendance.settings.errors.duplicateLetter', {
            letter,
            name: clash.name,
          })
        : '';
    }
    return '';
  }

  private setLocalError(statusId: string, field: TextField, message: string): void {
    this.localErrors.update(all => ({
      ...all,
      [statusId]: { ...all[statusId], [field]: message || undefined },
    }));
  }

  private clearDraft(statusId: string, field: TextField): void {
    this.drafts.update(all => {
      const { [field]: _removed, ...rest } = all[statusId] ?? {};
      return { ...all, [statusId]: rest };
    });
  }

  private find(statusId: unknown): AttendanceStatus | undefined {
    return this.statuses().find(status => status.id === statusId);
  }
}
