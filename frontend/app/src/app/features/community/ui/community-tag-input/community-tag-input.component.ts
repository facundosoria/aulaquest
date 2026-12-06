import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { TagResponse } from '../../data-access/community.models';
import { QuestionTag } from '../../data-access/question-editor.models';
import { normalizeQuestionTag } from '../../data-access/question-editor.validation';

let nextTagInputId = 0;

/**
 * Interactive chip-based tag input component with cohort tag suggestions (F-19).
 * Supports keyboard navigation (Enter/comma to add, Backspace to delete last,
 * arrows for autocomplete navigation) and limits selection to a maximum of 5 tags.
 */
@Component({
  selector: 'app-community-tag-input',
  standalone: true,
  imports: [GenericIcon, GenericButtonStyle, GenericIconButton, TPipe],
  templateUrl: './community-tag-input.component.html',
  styleUrl: './community-tag-input.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityTagInputComponent {
  private readonly i18n = inject(I18nPort);
  private readonly inputRef = viewChild<ElementRef<HTMLInputElement>>('inputRef');

  private readonly idSuffix = ++nextTagInputId;
  readonly inputId = `community-tag-input-${this.idSuffix}`;
  readonly labelId = `community-tag-label-${this.idSuffix}`;
  readonly dropdownId = `community-tag-dropdown-${this.idSuffix}`;
  readonly errorId = `community-tag-error-${this.idSuffix}`;

  /** Visual and accessible label for the field. */
  readonly label = input<string>('');

  /** Input placeholder shown when no tags are selected. */
  readonly placeholder = input<string>('');

  /** Helper hint text displayed below the field. */
  readonly hint = input<string>('');

  /** Whether the field is disabled. */
  readonly disabled = input(false);

  /** Whether at least one tag is required. */
  readonly required = input(false);

  /** Error message displayed below the field and announced to screen readers. */
  readonly error = input<string | null>(null);

  /** Maximum number of tags allowed. */
  readonly maxTags = input(5);

  /** Autocomplete suggestions from the cohort tag endpoint. */
  readonly suggestions = input<readonly (TagResponse | QuestionTag)[]>([]);

  /** Loading state for tag suggestions. */
  readonly suggestionsLoading = input(false);

  /** Error state for tag suggestions. */
  readonly suggestionsFailed = input(false);

  /** Active selected tags (two-way bound). */
  readonly tags = model<string[]>([]);

  /** Emits the normalized prefix query typed by the user. */
  readonly queryChange = output<string>();

  /** Emitted when the user requests retrying tag suggestions after a failure. */
  readonly retrySuggestions = output<void>();

  // Internal component state
  readonly inputText = signal('');
  readonly isFocused = signal(false);
  readonly isDropdownOpen = signal(false);
  readonly highlightedIndex = signal(-1);

  /** Text typed in the field that has not become a tag yet. */
  readonly pendingText = this.inputText.asReadonly();

  /** Whether the last tag attempt was rejected for being longer than the limit. */
  private readonly tooLong = signal(false);

  /** The parent error wins over the field's own too-long message. */
  readonly displayedError = computed<string | null>(() => {
    const external = this.error();
    if (external) return external;
    if (!this.tooLong()) return null;
    this.i18n.lang();
    return this.i18n.t('community.postEditor.tagTooLong');
  });

  readonly isMaxReached = computed(() => this.tags().length >= this.maxTags());

  readonly filteredSuggestions = computed(() => {
    const selectedNormalized = new Set(this.tags().map(tag => normalizeQuestionTag(tag)));
    return this.suggestions().filter(
      item => !selectedNormalized.has(normalizeQuestionTag(item.normalizedName || item.name)),
    );
  });

  readonly showDropdown = computed(
    () =>
      !this.disabled() &&
      !this.isMaxReached() &&
      this.isDropdownOpen() &&
      (this.suggestionsLoading() ||
        this.suggestionsFailed() ||
        this.filteredSuggestions().length > 0),
  );

  readonly activeDescendantId = computed(() => {
    const idx = this.highlightedIndex();
    if (idx >= 0 && idx < this.filteredSuggestions().length) {
      return this.optionId(idx);
    }
    return undefined;
  });

  optionId(index: number): string {
    return `${this.dropdownId}-opt-${index}`;
  }

  focusInput(): void {
    if (!this.disabled() && !this.isMaxReached()) {
      this.inputRef()?.nativeElement.focus();
    }
  }

  addTag(raw: string): boolean {
    if (this.disabled() || this.isMaxReached()) return false;
    const normalized = normalizeQuestionTag(raw);
    if (!normalized) return false;
    if ([...normalized].length > 50) {
      this.tooLong.set(true);
      return false;
    }
    this.tooLong.set(false);

    const current = this.tags();
    const alreadyExists = current.some(tag => normalizeQuestionTag(tag) === normalized);
    if (alreadyExists) {
      this.inputText.set('');
      this.queryChange.emit('');
      this.isDropdownOpen.set(false);
      return false;
    }

    this.tags.set([...current, normalized]);
    this.inputText.set('');
    this.queryChange.emit('');
    this.highlightedIndex.set(-1);
    this.isDropdownOpen.set(false);
    return true;
  }

  removeTag(index: number): void {
    if (this.disabled()) return;
    const current = this.tags();
    if (index >= 0 && index < current.length) {
      const next = current.filter((_, i) => i !== index);
      this.tags.set(next);
      this.focusInput();
    }
  }

  selectSuggestion(suggestion: TagResponse | QuestionTag): void {
    this.addTag(suggestion.name);
    this.isDropdownOpen.set(false);
    this.highlightedIndex.set(-1);
    this.focusInput();
  }

  onInput(event: Event): void {
    if (this.disabled() || this.isMaxReached()) return;
    const value = (event.target as HTMLInputElement).value;
    this.tooLong.set(false);

    if (value.includes(',')) {
      const parts = value.split(',');
      let rejected = '';
      for (let i = 0; i < parts.length - 1; i++) {
        this.addTag(parts[i]);
        if ([...normalizeQuestionTag(parts[i])].length > 50) rejected = parts[i];
      }
      // A too-long part stays in the field (with its message) instead of vanishing.
      this.tooLong.set(rejected !== '');
      const last = parts[parts.length - 1];
      const remainder = last.trim() ? last : rejected;
      this.inputText.set(remainder);
      this.emitQuery(remainder);
      return;
    }

    this.inputText.set(value);
    this.emitQuery(value);
    this.isDropdownOpen.set(true);
    this.highlightedIndex.set(-1);
  }

  private emitQuery(text: string): void {
    const trimmed = text.trim();
    this.queryChange.emit(trimmed ? normalizeQuestionTag(trimmed) : '');
  }

  onKeyDown(event: KeyboardEvent): void {
    if (this.disabled()) return;

    if (event.key === 'Enter') {
      event.preventDefault();
      const open = this.showDropdown();
      const idx = this.highlightedIndex();
      const suggestions = this.filteredSuggestions();

      if (open && idx >= 0 && idx < suggestions.length) {
        this.selectSuggestion(suggestions[idx]);
      } else if (this.inputText().trim()) {
        this.addTag(this.inputText());
      }
      return;
    }

    if (event.key === ',') {
      event.preventDefault();
      if (this.inputText().trim()) {
        this.addTag(this.inputText());
      }
      return;
    }

    if (event.key === 'Backspace') {
      if (!this.inputText() && this.tags().length > 0) {
        this.removeTag(this.tags().length - 1);
      }
      return;
    }

    if (event.key === 'ArrowDown') {
      if (this.filteredSuggestions().length > 0) {
        event.preventDefault();
        if (!this.isDropdownOpen()) {
          this.isDropdownOpen.set(true);
          this.highlightedIndex.set(0);
        } else {
          const max = this.filteredSuggestions().length - 1;
          this.highlightedIndex.update(i => Math.min(max, i + 1));
        }
      }
      return;
    }

    if (event.key === 'ArrowUp') {
      if (this.isDropdownOpen()) {
        event.preventDefault();
        this.highlightedIndex.update(i => Math.max(-1, i - 1));
      }
      return;
    }

    if (event.key === 'Escape') {
      if (this.isDropdownOpen()) {
        event.preventDefault();
        this.isDropdownOpen.set(false);
        this.highlightedIndex.set(-1);
      }
      return;
    }
  }

  onFocus(): void {
    this.isFocused.set(true);
    if (!this.isMaxReached() && this.inputText().trim().length > 0) {
      this.isDropdownOpen.set(true);
    }
  }

  onBlur(): void {
    this.isFocused.set(false);
    // Timeout gives mousedown time to register before hiding dropdown
    setTimeout(() => {
      this.isDropdownOpen.set(false);
      this.highlightedIndex.set(-1);
    }, 200);
  }
}
