import {
  ChangeDetectionStrategy,
  Component,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericIcon, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { EditorHistory, MonacoEditorComponent } from '../monaco/monaco-editor.component';

let nextSqlFieldId = 0;

/** Who sees the text of a field, shown as a badge next to its label. */
export type SqlCodeFieldAudience = 'student' | 'teacher' | 'none';

/**
 * An SQL field of the setup wizard: its label, a badge that says who sees it, and an editor framed
 * by a bar with the file name, a short note and, when asked, undo and redo buttons. The text is SQL
 * Server; the editor colors it and keeps the undo history.
 */
@Component({
  selector: 'app-sql-code-field',
  imports: [GenericBadge, GenericButton, GenericIcon, GenericSpinner, MonacoEditorComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './sql-code-field.component.css',
  template: `
    <div class="head" [class.tpi-sr-only]="labelHidden()">
      <span class="label">{{ label() }}</span>
      @if (audience() === 'student') {
        <generic-badge tone="success" size="sm">{{ 'sqlSetup.badges.student' | t }}</generic-badge>
      } @else if (audience() === 'teacher') {
        <generic-badge tone="gold" size="sm">{{ 'sqlSetup.badges.hidden' | t }}</generic-badge>
      }
    </div>
    <div
      class="frame"
      role="group"
      [attr.aria-label]="label()"
      [attr.aria-invalid]="error() ? true : null"
      [attr.aria-describedby]="error() ? errorId : null"
    >
      <div class="bar">
        <span class="file">{{ fileName() }}</span>
        @if (note()) {
          <span class="note">{{ note() }}</span>
        }
        @if (history()) {
          <!-- TODO(ui-kit#262): the undo and redo glyphs of the mock once GenericIcon has them. -->
          <div
            class="history"
            role="group"
            [attr.aria-label]="'sqlSetup.history.label' | t: { field: label() }"
          >
            <generic-button
              variant="secondary"
              size="sm"
              iconOnly
              [disabled]="!canUndo()"
              [ariaLabel]="'sqlSetup.history.undoLabel' | t: { field: label() }"
              (click)="undo()"
            >
              <generic-icon name="arrow-left" [size]="14" />
            </generic-button>
            <generic-button
              variant="secondary"
              size="sm"
              iconOnly
              [disabled]="!canRedo()"
              [ariaLabel]="'sqlSetup.history.redoLabel' | t: { field: label() }"
              (click)="redo()"
            >
              <generic-icon name="arrow-right" [size]="14" />
            </generic-button>
          </div>
        }
      </div>
      @defer {
        <app-monaco-editor
          #editor
          language="sql"
          [value]="value()"
          [autoHeight]="height()"
          [ariaLabel]="label()"
          (valueChange)="valueChange.emit($event)"
          (historyChange)="onHistory($event)"
        />
      } @placeholder {
        <div class="loading" [style.min-height.px]="height().min">
          <generic-spinner size="sm" [label]="'sqlSetup.loadingEditor' | t" />
        </div>
      }
    </div>
    @if (error()) {
      <p class="error" [id]="errorId" role="alert">{{ error() }}</p>
    }
    @if (hint()) {
      <p class="hint">{{ hint() }}</p>
    }
  `,
})
export class SqlCodeFieldComponent {
  /** Visible name of the field; it also names the editor for screen readers. */
  readonly label = input.required<string>();
  readonly error = input('');
  protected readonly errorId = 'sql-field-error-' + nextSqlFieldId++;

  /** Keeps the label for screen readers only, when the text around already names the field. */
  readonly labelHidden = input(false);

  /** Who sees the text: the student, only the teacher, or no badge. */
  readonly audience = input<SqlCodeFieldAudience>('none');

  /** Name shown on the bar, like the file the text would be. */
  readonly fileName = input.required<string>();

  /** Short note on the bar, such as the statements the field accepts. */
  readonly note = input('');

  /** Whether the bar shows undo and redo buttons. */
  readonly history = input(false);

  /** Text of the field. */
  readonly value = input.required<string>();

  /** Help under the field. */
  readonly hint = input('');

  /** Height the editor starts at and grows to before it scrolls, in pixels. */
  readonly height = input<{ readonly min: number; readonly max: number }>({ min: 180, max: 420 });

  /** Emits the text after every change. */
  readonly valueChange = output<string>();

  protected readonly canUndo = signal(false);
  protected readonly canRedo = signal(false);

  /** The editor once its deferred block loaded, by its template name so a test double fits too. */
  private readonly editor = viewChild<Pick<MonacoEditorComponent, 'undo' | 'redo'>>('editor');

  protected onHistory(history: EditorHistory): void {
    this.canUndo.set(history.canUndo);
    this.canRedo.set(history.canRedo);
  }

  protected undo(): void {
    this.editor()?.undo();
  }

  protected redo(): void {
    this.editor()?.redo();
  }
}
