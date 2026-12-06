import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericInput } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { MAX_ATTENDANCE_OBSERVATION_LENGTH } from '../../../data-access/attendance/attendance-marks';

/**
 * A note of an attendance table: it reads as plain text, wrapped onto more lines when it is long,
 * and becomes a field only when it is clicked. Enter or leaving the field saves it, Escape drops what
 * was typed, and a note over the limit shows the form error under the field and stays open.
 */
@Component({
  selector: 'app-attendance-inline-note',
  standalone: true,
  imports: [GenericButtonStyle, GenericInput, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (editing()) {
      <!-- TODO(ui-kit): GenericInput cannot hide its label, so it is hidden from here. -->
      <span class="note-editor" (focusout)="onFocusOut($event)">
        <generic-input
          [label]="label()"
          [placeholder]="'courses.attendance.manual.addObservation' | t"
          [value]="draft()"
          [error]="error()"
          (valueChange)="draft.set($event)"
          (keydown.enter)="commit()"
          (keydown.escape)="cancel($event)"
        />
      </span>
    } @else {
      <button
        genericButton
        variant="quiet"
        type="button"
        class="note-btn"
        [class.empty]="!value()"
        [disabled]="!editable()"
        [attr.aria-label]="label()"
        (click)="start()"
      >
        {{ shown() }}
      </button>
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    /* The note shows only the box; its label stays for screen readers. */
    :host ::ng-deep .note-editor .tpi-field label {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }

    /* The note takes the room the column has but never makes it wider, however long it is. */
    .note-editor {
      display: block;
      width: 0;
      min-width: 100%;
    }

    .note-btn {
      display: block;
      width: 0;
      min-width: 100%;
      padding: 0.25rem 0.5rem;
      border: 2px solid transparent;
      border-radius: var(--radius-control);
      background: transparent;
      color: inherit;
      font: inherit;
      text-align: start;
      height: auto;
      white-space: normal;
      overflow-wrap: anywhere;
      cursor: pointer;
    }

    .note-btn.empty {
      color: var(--tpi-text-secondary);
    }

    .note-btn:hover:not(:disabled) {
      border-color: var(--border-subtle);
    }

    .note-btn:disabled {
      cursor: default;
    }

    .note-btn:focus-visible {
      outline: 2px solid var(--accent-primary);
      outline-offset: 2px;
    }
  `,
})
export class AttendanceInlineNoteComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The saved note; empty when there is none. */
  readonly value = input<string>('');
  /** Accessible name of the note, for example "Observación sobre Ana Lopez". */
  readonly label = input.required<string>();
  /** Whether the note can be written; false shows it as plain text. */
  readonly editable = input<boolean>(false);

  /** The note the professor saved, without the spaces around it. */
  readonly saved = output<string>();

  protected readonly editing = signal(false);
  protected readonly draft = signal('');

  /** What the button shows: the note, or an invitation to write one. */
  protected readonly shown = computed(() => {
    if (this.value()) return this.value();
    return this.editable() ? this.i18n.t('courses.attendance.manual.addObservation') : '–';
  });

  protected readonly error = computed(() =>
    this.draft().length > MAX_ATTENDANCE_OBSERVATION_LENGTH
      ? this.i18n.t('courses.attendance.observation.tooLong', {
          max: MAX_ATTENDANCE_OBSERVATION_LENGTH,
        })
      : '',
  );

  /** Turns the note into a field, with the cursor in it. */
  protected start(): void {
    if (!this.editable()) return;
    this.draft.set(this.value());
    this.editing.set(true);
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLInputElement>('.note-editor input')?.focus(),
      { injector: this.injector },
    );
  }

  /** Saves the note and goes back to text; a note over the limit stays open with its error. */
  protected commit(): void {
    if (this.error()) return;
    const text = this.draft().trim();
    this.editing.set(false);
    if (this.editable() && text !== this.value().trim()) this.saved.emit(text);
  }

  protected cancel(event: Event): void {
    event.stopPropagation();
    this.editing.set(false);
  }

  /** Leaving the field saves the note, unless it is over the limit. */
  protected onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && (event.currentTarget as HTMLElement).contains(next)) return;
    this.commit();
  }
}
