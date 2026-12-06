import {
  ChangeDetectionStrategy,
  Component,
  effect,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { GenericButton, GenericModal, GenericTextarea } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';

/**
 * Edits the statement of an inline challenge in a dialog. It asks for a value and waits for the
 * server, the case the UI standard keeps a `GenericModal` for: the text is kept while it saves,
 * the dialog cannot be dismissed meanwhile, and a failure shows on the field. The page saves it
 * and closes the dialog once the server took it.
 */
@Component({
  selector: 'app-inline-statement-modal',
  imports: [GenericButton, GenericModal, GenericTextarea, OverlayFocusDirective, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-modal
      size="md"
      [open]="open()"
      [title]="'inlineWorkbench.statementModal.title' | t"
      [closeLabel]="'common.actions.close' | t"
      [dismissable]="!saving()"
      (closed)="closed.emit()"
    >
      <generic-textarea
        [label]="'inlineWorkbench.statementModal.label' | t"
        [hint]="'inlineWorkbench.statementModal.hint' | t"
        [required]="true"
        [rows]="10"
        [value]="draft()"
        [error]="error()"
        [disabled]="saving()"
        (valueChange)="draft.set($event)"
      />
      <div footer class="actions">
        <generic-button variant="ghost" [disabled]="saving()" (click)="closed.emit()">
          {{ 'common.actions.cancel' | t }}
        </generic-button>
        <generic-button variant="primary" [disabled]="saving()" (click)="save.emit(draft())">
          {{ (saving() ? 'common.actions.saving' : 'inlineWorkbench.statementModal.save') | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styleUrl: './inline-statement-modal.component.css',
})
export class InlineStatementModalComponent {
  /** Whether the dialog is open. */
  readonly open = input(false);
  /** The saved statement, which the field starts from each time the dialog opens. */
  readonly statement = input('');
  /** Whether the statement is being saved. */
  readonly saving = input(false);
  /** Why the last save failed, shown on the field. */
  readonly error = input('');
  /** Emits the statement to save. */
  readonly save = output<string>();
  /** Emits when the dialog closes without saving. */
  readonly closed = output<void>();

  /** The statement as it is typed. */
  readonly draft = signal('');

  constructor() {
    // Each opening starts from the saved statement, forgetting what a closed opening left typed.
    effect(() => {
      if (!this.open()) return;
      untracked(() => this.draft.set(this.statement()));
    });
  }
}
