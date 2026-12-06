import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericSpinner } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { SuggestionView } from '../../data-access/correction-suggestion.rules';
import { KeyTerm } from '../../data-access/corrector-inputs.models';
import { KeyTermsEditorComponent } from '../key-terms-editor/key-terms-editor.component';

/**
 * "Ajustar términos clave" of one open answer, the same on every screen that shows its suggestion
 * (llm 4.109.0): the button, the editor that opens under it and the note of the last save.
 *
 * Presentational (AGENTS.md §2): the screen reads and saves the terms (`KeyTermsAdjustment`) and
 * says which answer has its editor open. The button is always there, whatever the suggestion, and
 * waits while the suggestion is on its way; the screen decides who may adjust (permission, answer
 * not graded yet).
 */
@Component({
  selector: 'app-key-terms-panel',
  imports: [GenericButton, GenericSpinner, KeyTermsEditorComponent, TPipe],
  templateUrl: './key-terms-panel.component.html',
  styleUrl: './key-terms-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KeyTermsPanelComponent {
  /** The suggestion of the answer. */
  readonly view = input.required<SuggestionView>();
  /** The editor of this answer is open. */
  readonly open = input(false);
  /** The kept terms are being read. */
  readonly loading = input(false);
  /** The terms the editor starts with. */
  readonly terms = input<readonly KeyTerm[]>([]);
  /** Whether those terms are the professor's own (else they come from the suggestion). */
  readonly own = input(false);
  /** The save is on its way. */
  readonly saving = input(false);
  /** Why the terms could not be read or saved, if so. */
  readonly error = input('');
  /** What the last save of this answer did. */
  readonly confirmation = input('');
  /** Something else on the screen is saving: the button waits. */
  readonly disabled = input(false);

  /** The professor wants to adjust the terms. */
  readonly opened = output<void>();
  /** The professor closes the editor without saving. */
  readonly closed = output<void>();
  /** The terms to keep for every answer of the question. */
  readonly saved = output<KeyTerm[]>();

  /** The screen stopped waiting for a suggestion that is on its way (it took too long). */
  readonly waitEnded = input(false);

  /** The suggestion of the answer is on its way: the button waits until it arrives or the wait ends. */
  protected readonly onItsWay = computed(
    () => this.view().kind === 'requested' && !this.waitEnded(),
  );

  /** The terms the answer has, when the suggestion is by key terms. */
  protected readonly matched = computed(() => {
    const view = this.view();
    return view.kind === 'terms' ? view.matchedTerms : [];
  });

  /** The terms the answer lacks, when the suggestion is by key terms. */
  protected readonly missing = computed(() => {
    const view = this.view();
    return view.kind === 'terms' ? view.missingTerms : [];
  });
}
