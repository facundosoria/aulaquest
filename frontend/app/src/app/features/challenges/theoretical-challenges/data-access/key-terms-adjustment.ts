import { DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import { I18nPort } from '../../../../core/i18n';

import { SuggestionView } from './correction-suggestion.rules';
import { KeyTerm, startingTerms } from './corrector-inputs.models';
import { CorrectorInputsService } from './corrector-inputs.service';

/** What a save of the terms said, and the answer it was made from. */
interface SaveNote {
  readonly correctionId: string;
  readonly message: string;
}

/**
 * The key terms of the answer a professor is adjusting on a screen (llm 4.109.0), one at a time:
 * the terms are read only while the editor is open and kept for every answer of the question.
 *
 * Not an injectable: the screen creates one in its own injection context, as it would a resource,
 * so the presentational `app-key-terms-panel` of each answer only gets inputs and emits outputs.
 */
export class KeyTermsAdjustment {
  private readonly inputs = inject(CorrectorInputsService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly onSaved: () => void;

  /** The answer whose key terms are being adjusted, if any. */
  readonly openFor = signal<string | null>(null);
  /** The terms the professor kept for the question of the open editor. */
  readonly keyTerms = this.inputs.keyTermsResource(() => this.openFor() ?? undefined);
  /** The terms of the suggestion of the answer the editor was opened from, kept as they were. */
  private readonly suggested = signal<readonly string[]>([]);
  /** The terms the professor kept, once read; none while loading or when the read failed. */
  private readonly keptTerms = computed(() =>
    this.keyTerms.hasValue() ? this.keyTerms.value()?.keyTerms : undefined,
  );
  /**
   * The terms the editor starts with: the kept ones or the ones of the suggestion. Equal terms keep
   * the same list, so a new read of the screen does not undo what the professor is editing.
   */
  readonly editorTerms = computed(() => startingTerms(this.keptTerms(), this.suggested()), {
    equal: (a, b) => JSON.stringify(a) === JSON.stringify(b),
  });
  /** Whether the open editor starts from the professor's own terms. */
  readonly own = computed(() => (this.keptTerms()?.length ?? 0) > 0);
  /** The terms are being read. */
  readonly loading = computed(() => this.keyTerms.isLoading());
  /** The save is on its way. */
  readonly saving = signal(false);
  private readonly saveError = signal('');
  /** Why the terms could not be read or saved, if so. */
  readonly error = computed(
    () =>
      this.saveError() ||
      (this.keyTerms.error() ? this.i18n.t('manualCorrection.keyTerms.readError') : ''),
  );
  /** What the last save did, and for which answer, until an editor is opened again. */
  private readonly lastSave = signal<SaveNote | null>(null);

  /**
   * @param onSaved what the screen does after the terms were kept: read its answers again
   */
  constructor(onSaved: () => void) {
    this.onSaved = onSaved;
  }

  /**
   * The note of the last save, for the answer it was made from.
   * @param correctionId the answer
   * @returns how many answers ask again, or '' when the last save was not from this answer
   */
  confirmationOf(correctionId: string): string {
    const last = this.lastSave();
    return last?.correctionId === correctionId ? last.message : '';
  }

  /**
   * Opens the key terms of the question of an answer.
   * @param correctionId the answer
   * @param view its suggestion, whose terms the editor starts with when none were kept
   */
  open(correctionId: string, view: SuggestionView): void {
    this.saveError.set('');
    this.lastSave.set(null);
    this.suggested.set(view.kind === 'terms' ? [...view.matchedTerms, ...view.missingTerms] : []);
    this.openFor.set(correctionId);
  }

  /** Closes the editor without saving. */
  close(): void {
    this.saveError.set('');
    this.openFor.set(null);
  }

  /**
   * Keeps the terms for every answer of the question; the waiting ones ask again.
   * @param correctionId the answer they were changed from
   * @param terms the terms to keep
   */
  save(correctionId: string, terms: KeyTerm[]): void {
    if (this.saving()) return;
    this.saving.set(true);
    this.saveError.set('');
    this.inputs
      .saveKeyTerms(correctionId, terms)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          this.saving.set(false);
          this.openFor.set(null);
          this.lastSave.set({
            correctionId,
            message: this.i18n.t('manualCorrection.keyTerms.saved', {
              count: response?.requested ?? 0,
            }),
          });
          this.onSaved();
        },
        error: () => {
          this.saving.set(false);
          this.saveError.set(this.i18n.t('manualCorrection.keyTerms.saveError'));
        },
      });
  }
}
