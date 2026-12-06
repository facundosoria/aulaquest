import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericPopover, GenericTextarea } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { MAX_ATTENDANCE_OBSERVATION_LENGTH } from '../../../data-access/attendance/attendance-marks';

/** Characters of the note shown next to the icon before it is cut. */
const PREVIEW_LENGTH = 28;

/**
 * The note of an attendance, in a small window that opens over the table (it is not a modal).
 * The professor writes it there and saves it; a note longer than the limit shows the error under
 * the field and cannot be saved. The student sees the same window, read only.
 */
@Component({
  selector: 'app-attendance-observation',
  standalone: true,
  imports: [GenericButton, GenericIcon, GenericPopover, GenericTextarea, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-popover
      [triggerLabel]="triggerLabel()"
      [panelLabel]="label()"
      placement="bottom"
      alignment="start"
      [width]="320"
      [closeOnOutsideClick]="!editable()"
      [closeOnFocusOut]="false"
      [(open)]="open"
      (opened)="onOpened()"
    >
      <span popoverTrigger class="trigger">
        <generic-icon name="chat" [size]="16" label="" />
        @if (!compact()) {
          <span class="preview" [class.empty]="!value()">{{ preview() }}</span>
        }
      </span>
      <div class="panel">
        @if (editable()) {
          <generic-textarea
            [label]="'courses.attendance.observation.field' | t"
            [rows]="4"
            [value]="draft()"
            [error]="error()"
            [hint]="count()"
            (valueChange)="draft.set($event)"
          />
          <div class="actions">
            <generic-button variant="ghost" size="sm" (click)="open.set(false)">
              {{ 'courses.attendance.observation.cancel' | t }}
            </generic-button>
            <generic-button variant="primary" size="sm" [disabled]="!canSave()" (click)="save()">
              {{ 'courses.attendance.observation.save' | t }}
            </generic-button>
          </div>
        } @else {
          <p class="text">{{ value() }}</p>
          <div class="actions">
            <generic-button variant="secondary" size="sm" (click)="open.set(false)">
              {{ 'common.actions.close' | t }}
            </generic-button>
          </div>
        }
      </div>
    </generic-popover>
  `,
  styles: `
    :host {
      display: inline-flex;
      min-width: 0;
    }

    .trigger {
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
      min-width: 0;
    }

    .preview {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      max-width: 14rem;
    }

    .preview.empty {
      color: var(--tpi-text-secondary);
    }

    .panel {
      position: relative;
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      padding: 1rem;
    }

    .text {
      margin: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }

    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 0.5rem;
    }
  `,
})
export class AttendanceObservationComponent {
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);

  /** The saved note; empty when there is none. */
  readonly value = input<string>('');
  /** Accessible name of the window, for example "Observación sobre Ana Lopez". */
  readonly label = input.required<string>();
  /** Whether the note can be written; false shows it read only. */
  readonly editable = input<boolean>(false);
  /** Most characters the note can have. */
  readonly maxLength = input<number>(MAX_ATTENDANCE_OBSERVATION_LENGTH);
  /** Shows only the icon, for the cells of a table that already shows the note elsewhere. */
  readonly compact = input<boolean>(false);

  /** The note the professor saved, without the spaces around it. */
  readonly saved = output<string>();

  protected readonly open = signal(false);
  protected readonly draft = signal('');

  protected readonly triggerLabel = computed(() =>
    this.value() ? `${this.label()}: ${this.value()}` : this.label(),
  );

  protected readonly preview = computed(() => {
    const note = this.value().trim();
    if (!note) {
      return this.editable() ? this.i18n.t('courses.attendance.observation.add') : '–';
    }
    return note.length > PREVIEW_LENGTH ? `${note.slice(0, PREVIEW_LENGTH).trimEnd()}…` : note;
  });

  protected readonly tooLong = computed(() => this.draft().length > this.maxLength());

  protected readonly error = computed(() =>
    this.tooLong()
      ? this.i18n.t('courses.attendance.observation.tooLong', { max: this.maxLength() })
      : '',
  );

  protected readonly count = computed(() =>
    this.i18n.t('courses.attendance.observation.count', {
      used: this.draft().length,
      max: this.maxLength(),
    }),
  );

  protected readonly canSave = computed(
    () => !this.tooLong() && this.draft().trim() !== this.value().trim(),
  );

  protected onOpened(): void {
    this.draft.set(this.value());
    // Right after the page loads the window can be placed before its content has a size, and it
    // lands in the corner of the screen. A resize makes the overlay place it again, now measured.
    const view = this.document.defaultView;
    view?.requestAnimationFrame(() => view.dispatchEvent(new Event('resize')));
  }

  protected save(): void {
    if (!this.canSave()) return;
    this.saved.emit(this.draft().trim());
    this.open.set(false);
  }
}
