import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericIcon,
  GenericInput,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import {
  KEY_TERM_MAX_LENGTH,
  KeyTerm,
  MAX_KEY_TERMS,
  MAX_SYNONYMS,
} from '../../data-access/corrector-inputs.models';

/** How a term did in the answer: it has it, it lacks it, or it was added now and is not checked. */
type TermState = 'found' | 'missing' | 'new';

interface TermItem extends KeyTerm {
  /** Its position among all the terms, to edit it. */
  readonly index: number;
  readonly state: TermState;
}

interface TermGroup {
  readonly key: string;
  readonly labelKey: string;
  readonly items: readonly TermItem[];
}

/**
 * The key terms of an open question, as the professor adjusts them while grading (llm 4.109.0):
 * remove a term that does not matter, add one the corrector missed, and give a term the other
 * words that count as it. Saving applies them to every answer of the question.
 *
 * Presentational (AGENTS.md §2): the page reads and saves the terms and tells how it went.
 */
@Component({
  selector: 'app-key-terms-editor',
  imports: [GenericBadge, GenericButton, GenericCallout, GenericIcon, GenericInput, TPipe],
  templateUrl: './key-terms-editor.component.html',
  styleUrl: './key-terms-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KeyTermsEditorComponent {
  /** The terms the editor starts with: the kept ones, or the ones of the suggestion. */
  readonly initial = input.required<readonly KeyTerm[]>();
  /** Whether the terms are the professor's own (else they come from the suggestion). */
  readonly own = input(false);
  /** The terms the answer has, to paint them green. */
  readonly matched = input<readonly string[]>([]);
  /** The terms the answer lacks, to paint them red. */
  readonly missing = input<readonly string[]>([]);
  /** The save is on its way. */
  readonly saving = input(false);
  /** Why the last save failed, if it did. */
  readonly error = input('');

  /** The terms to keep for every answer of the question. */
  readonly saved = output<KeyTerm[]>();
  /** The professor closes the editor without saving. */
  readonly cancelled = output<void>();

  /** The terms being edited. */
  protected readonly terms = linkedSignal(() =>
    this.initial().map(term => ({ term: term.term, synonyms: [...term.synonyms] })),
  );
  /** What is typed in the field of a new term. */
  protected readonly newTerm = signal('');
  /** What is typed in the field of a new synonym, by term position. */
  protected readonly newSynonyms = signal<Record<number, string>>({});

  /** The term whose synonym field is open, if any. */
  protected readonly addingSynonymAt = signal<number | null>(null);
  /** Whether the field of a new term is open. */
  protected readonly addingTerm = signal(false);

  /**
   * The terms in sections: the ones the answer has, the ones it lacks, and the ones not checked
   * yet (added while editing, or not in the result of the suggestion). With no result to tell them
   * apart, they are all one section.
   */
  protected readonly groups = computed<TermGroup[]>(() => {
    const matched = new Set(this.matched().map(word => word.toLocaleLowerCase()));
    const missing = new Set(this.missing().map(word => word.toLocaleLowerCase()));
    const checked = matched.size > 0 || missing.size > 0;
    const items: TermItem[] = this.terms().map((term, index) => {
      const key = term.term.toLocaleLowerCase();
      const state: TermState = matched.has(key) ? 'found' : missing.has(key) ? 'missing' : 'new';
      return { ...term, index, state };
    });
    if (!checked) {
      return items.length > 0
        ? [{ key: 'all', labelKey: 'manualCorrection.keyTerms.listLabel', items }]
        : [];
    }
    const stateOf = (state: TermState): TermItem[] => items.filter(item => item.state === state);
    return [
      { key: 'found', labelKey: 'manualCorrection.keyTerms.foundLabel', items: stateOf('found') },
      {
        key: 'missing',
        labelKey: 'manualCorrection.keyTerms.missingLabel',
        items: stateOf('missing'),
      },
      { key: 'new', labelKey: 'manualCorrection.keyTerms.uncheckedLabel', items: stateOf('new') },
    ].filter(group => group.items.length > 0);
  });

  protected readonly maxLength = KEY_TERM_MAX_LENGTH;
  protected readonly maxSynonyms = MAX_SYNONYMS;
  protected readonly atTermLimit = computed(() => this.terms().length >= MAX_KEY_TERMS);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Opens the field of a new term and puts the cursor in it. */
  protected openTerm(): void {
    this.addingSynonymAt.set(null);
    this.addingTerm.set(true);
    this.focusField('[data-new-term] input');
  }

  /**
   * Opens the field of a new synonym for a term and puts the cursor in it.
   * @param index the position of the term
   */
  protected openSynonym(index: number): void {
    this.addingTerm.set(false);
    this.addingSynonymAt.set(index);
    this.focusField('[data-new-synonym] input');
  }

  /** Closes the open field, whichever it is. */
  protected closeAdding(): void {
    this.addingTerm.set(false);
    this.addingSynonymAt.set(null);
  }

  /**
   * Adds the typed term, unless it is empty, too long or already there.
   */
  protected addTerm(): void {
    const term = this.newTerm().trim();
    if (!this.acceptable(term) || this.atTermLimit() || this.has(term)) return;
    this.terms.update(terms => [...terms, { term, synonyms: [] }]);
    this.newTerm.set('');
  }

  /**
   * Removes a term.
   * @param index its position
   */
  protected removeTerm(index: number): void {
    this.terms.update(terms => terms.filter((_, i) => i !== index));
    this.newSynonyms.set({});
    this.addingSynonymAt.set(null);
  }

  /**
   * Adds the synonym typed for a term, unless it is empty, too long, repeated or the term itself.
   * @param index the position of the term
   */
  protected addSynonym(index: number): void {
    const synonym = (this.newSynonyms()[index] ?? '').trim();
    const target = this.terms()[index];
    if (!target || !this.acceptable(synonym) || target.synonyms.length >= MAX_SYNONYMS) return;
    const known = [target.term, ...target.synonyms].map(word => word.toLocaleLowerCase());
    if (known.includes(synonym.toLocaleLowerCase())) return;
    this.terms.update(terms =>
      terms.map((term, i) =>
        i === index ? { ...term, synonyms: [...term.synonyms, synonym] } : term,
      ),
    );
    this.typeSynonym(index, '');
  }

  /**
   * Removes a synonym of a term.
   * @param index the position of the term
   * @param synonym the synonym to remove
   */
  protected removeSynonym(index: number, synonym: string): void {
    this.terms.update(terms =>
      terms.map((term, i) =>
        i === index ? { ...term, synonyms: term.synonyms.filter(word => word !== synonym) } : term,
      ),
    );
  }

  /**
   * Keeps what is typed for a new synonym of a term.
   * @param index the position of the term
   * @param value what is typed
   */
  protected typeSynonym(index: number, value: string): void {
    this.newSynonyms.update(typed => ({ ...typed, [index]: value }));
  }

  /** Sends the terms to keep. */
  protected save(): void {
    this.saved.emit(this.terms().map(term => ({ term: term.term, synonyms: [...term.synonyms] })));
  }

  private focusField(selector: string): void {
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLInputElement>(selector)?.focus(),
      { injector: this.injector },
    );
  }

  private acceptable(word: string): boolean {
    return word.length > 0 && word.length <= KEY_TERM_MAX_LENGTH;
  }

  private has(word: string): boolean {
    const key = word.toLocaleLowerCase();
    return this.terms().some(term => term.term.toLocaleLowerCase() === key);
  }
}
