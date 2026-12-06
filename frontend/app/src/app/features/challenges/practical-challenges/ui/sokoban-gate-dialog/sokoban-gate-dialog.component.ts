import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
  linkedSignal,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericDrawer } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import { SokobanFailureKind } from '../../data-access/sokoban-errors';
import { SokobanBlockedGate } from '../../data-access/sokoban.models';
import { MonacoEditorComponent } from '../monaco/monaco-editor.component';

/** Language of the snippets: the level does not declare one, the minigame teaches Java. */
export const SOKOBAN_SNIPPET_LANGUAGE = 'java';

/**
 * Side panel that asks for the snippet of a locked gate. It shows the statement, a
 * Monaco editor, and, after a failed attempt, what the snippet is still
 * missing. It is a right drawer, not a modal: the game pauses on its own while a
 * gate is pending (the store locks every move), so nothing needs to block the
 * whole screen, and the board stays in sight on the left while the student codes.
 *
 * Presentational: it never calls the server. The page sends the snippet and
 * feeds the answer back through `feedback` and `failure`.
 */
@Component({
  selector: 'app-sokoban-gate-dialog',
  imports: [
    GenericButton,
    GenericCallout,
    GenericDrawer,
    MonacoEditorComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './sokoban-gate-dialog.component.html',
  styleUrl: './sokoban-gate-dialog.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SokobanGateDialogComponent {
  /** The gate being attempted; the popup is open while this is set. */
  readonly gate = input<SokobanBlockedGate | null>(null);
  /** A snippet is being checked by the server. */
  readonly submitting = input(false);
  /** What the last rejected snippet is missing. */
  readonly feedback = input<readonly string[]>([]);
  /** Unexpected failure of the last attempt. */
  readonly failure = input<SokobanFailureKind | null>(null);

  /** The student sent the snippet. */
  readonly submitted = output<string>();
  /** The student dismissed the popup. */
  readonly cancelled = output<void>();

  readonly language = SOKOBAN_SNIPPET_LANGUAGE;
  /**
   * What was typed for each gate, kept while the page is open: closing the panel (Cancel, Escape
   * or the overlay) must not throw the snippet away.
   */
  private readonly drafts = new Map<string, string>();
  /**
   * Snippet being typed. A new gate starts with an empty editor; a failed attempt keeps what was
   * typed, and a gate opened again gives back its draft.
   */
  readonly code = linkedSignal<string | undefined, string>({
    source: () => this.gate()?.id,
    computation: (id, previous) => {
      if (previous?.source !== undefined) this.drafts.set(previous.source, previous.value);
      return id === undefined ? '' : (this.drafts.get(id) ?? '');
    },
  });
  readonly isOpen = computed(() => this.gate() !== null);
  readonly canSubmit = computed(() => !this.submitting() && this.code().trim().length > 0);

  submit(): void {
    if (this.canSubmit()) this.submitted.emit(this.code());
  }

  onOpenChange(open: boolean): void {
    if (!open && !this.submitting()) this.cancelled.emit();
  }
}
