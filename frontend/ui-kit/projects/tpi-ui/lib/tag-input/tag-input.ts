import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { connectListboxPopup } from '../a11y/listbox-popup';
import { idList, uniqueId } from '../a11y/ids';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/** One suggestion offered by the host (an existing tag). */
export interface GenericTagSuggestion {
  /** Stable identifier of the suggestion. */
  id: string;
  /** Text shown in the list and written to `value` when picked (the canonical tag). */
  name: string;
}

/**
 * Field for a small set of removable tags. People type free text (Enter, or a comma, commits it)
 * or pick a suggestion the host supplies; the host filters suggestions by listening to `query`.
 * It is a WAI-ARIA editable combobox with list autocomplete: focus stays in the field while the
 * arrows move the active suggestion, Backspace on an empty field removes the last tag, and every
 * change is announced in a polite live region.
 *
 * @example
 * ```html
 * <generic-tag-input
 *   label="Tags"
 *   hint="Up to 5 tags"
 *   [maxTags]="5"
 *   [suggestions]="found()"
 *   (query)="search($event)"
 *   [(value)]="tags"
 * />
 * ```
 */
@Component({
  selector: 'generic-tag-input',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './tag-input.html',
  styleUrl: './tag-input.css',
  host: {
    '(focusout)': 'onFocusout($event); onTouchFocusOut($event)',
    '[class.is-mono]': 'mono()',
  },
})
export class GenericTagInput {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onTouchFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-tag-input');
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');

  /** Visible label of the field. */
  readonly label = input.required<string>();
  /** Helper text under the field; also describes it for assistive technology. */
  readonly hint = input('');
  /** Error message; also marks the field as invalid. */
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** The message shown: `error`, else the first field error message once touched. */
  protected readonly shownError = computed(() =>
    fieldErrorMessage(this.error(), this.errors(), this.touched()),
  );
  /** Whether the control is invalid: `error` is set, or the touched field is invalid. */
  protected readonly isInvalid = computed(() =>
    fieldInvalid(this.error(), this.errors(), this.invalid(), this.touched()),
  );
  /** Disables typing and removing. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Shows a loading note in the suggestions while the host fetches them. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Maximum number of tags. Further additions are ignored and announced. `undefined`: no limit. */
  readonly maxTags = input<number | undefined>(undefined);
  /** Existing tags offered while typing. Already selected ones are left out. */
  readonly suggestions = input<GenericTagSuggestion[]>([]);
  /** Placeholder of the field while there are no tags. */
  readonly placeholder = input('');
  /** Selected tags, in order (two-way). Suggestions are written by `name`. */
  readonly value = model<string[]>([]);
  /** Separators that commit the typed text into a tag. Defaults to `[',', 'Enter']`. */
  readonly separators = input<string[]>([',', 'Enter']);
  /** Optional visible Add button label. When set, renders an Add button that commits the draft. */
  readonly addLabel = input('');
  /** Whether tags and the field render in a monospace font (for code snippets, formulas, etc.). */
  readonly mono = input(false, { transform: booleanAttribute });

  /** Prefix of the accessible name of a tag's remove button, e.g. "Quitar etiqueta: angular". */
  readonly removeLabel = input('Quitar etiqueta');
  /** Accessible name of the suggestions list. */
  readonly suggestionsLabel = input('Sugerencias');
  /** Announcement after a tag is added ("Etiqueta agregada: angular"). */
  readonly addedLabel = input('Etiqueta agregada');
  /** Announcement after a tag is removed. */
  readonly removedLabel = input('Etiqueta quitada');
  /** Announcement when the tag limit stops an addition. */
  readonly limitLabel = input('Máximo de etiquetas alcanzado');
  /** Text shown while `loading`. */
  readonly loadingLabel = input('Cargando sugerencias');
  /** Announcement of the number of suggestions ("3 sugerencias"). */
  readonly countLabel = input('sugerencias');

  /** Emits what is being typed (trimmed) so the host can fetch matching suggestions. */
  readonly query = output<string>();

  /** Text typed and not yet committed. */
  readonly draft = signal('');
  /** Whether the suggestions list is open. */
  readonly open = signal(false);
  /**
   * Index of the keyboard-highlighted suggestion. `-1` (the state while typing) means none: Enter
   * then commits the typed text, and only an arrow key highlights a suggestion.
   */
  readonly activeIndex = signal(-1);
  /** Message for the live region. */
  readonly announcement = signal('');

  readonly inputId = `${this.uid}-input`;
  readonly listId = `${this.uid}-list`;
  readonly hintId = `${this.uid}-hint`;
  readonly errorId = `${this.uid}-error`;

  /** Suggestions that are not selected yet. */
  readonly available = computed(() => {
    const taken = new Set(this.value().map(tag => tag.toLowerCase()));
    return this.suggestions().filter(item => !taken.has(item.name.toLowerCase()));
  });

  /** Whether the list shows suggestions or the loading note. */
  readonly listVisible = computed(
    () => this.open() && !this.disabled() && (this.available().length > 0 || this.loading()),
  );

  /** Index of the highlighted suggestion, clamped to the list; `-1` when none is highlighted. */
  protected readonly shownIndex = computed(() =>
    Math.min(this.activeIndex(), this.available().length - 1),
  );

  readonly atLimit = computed(() => {
    const max = this.maxTags();
    return max !== undefined && this.value().length >= max;
  });

  /** Single-character separators, used to split typed or pasted text. */
  private readonly charSeparators = computed(() => this.separators().filter(s => s.length === 1));

  /** Multi-character separators are key names ('Enter', 'Tab', 'Space') handled on keydown. */
  private readonly keySeparators = computed(() =>
    this.separators()
      .filter(s => s.length > 1)
      .map(s => (s.toLowerCase() === 'space' ? ' ' : s.toLowerCase())),
  );

  /** Whether the Add button can be activated. */
  protected readonly canAdd = computed(() => {
    if (this.disabled() || this.atLimit()) return false;
    if (this.listVisible() && this.shownIndex() >= 0) return true;
    return !!this.draft().trim();
  });

  /** Ids the field is described by: error, then hint. */
  readonly describedBy = computed(() => {
    return idList(this.shownError() && this.errorId, this.hint() && this.hintId);
  });

  optionId(index: number): string {
    return `${this.uid}-opt-${index}`;
  }

  /** Accessible name of the remove button of a tag. */
  removeName(tag: string): string {
    return `${this.removeLabel()}: ${tag}`;
  }

  /** Typing: separators commit what came before them, the rest stays in the field. */
  onInput(event: Event): void {
    const text = (event.target as HTMLInputElement).value;
    const chars = this.charSeparators();
    if (chars.length > 0) {
      const pattern = new RegExp(
        chars.map(c => c.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')).join('|'),
      );
      const parts = text.split(pattern);
      if (parts.length > 1) {
        for (const part of parts.slice(0, -1)) this.add(part);
        const rest = parts[parts.length - 1];
        this.setDraft(rest.trimStart());
        (event.target as HTMLInputElement).value = this.draft();
      } else {
        this.setDraft(text);
      }
    } else {
      this.setDraft(text);
    }
    this.activeIndex.set(-1);
    this.open.set(true);
    this.query.emit(this.draft().trim());
    if (this.listVisible()) this.announceCount();
  }

  onKeydown(event: KeyboardEvent): void {
    if (this.disabled()) return;
    const items = this.available();
    switch (event.key) {
      case 'ArrowDown':
      case 'ArrowUp': {
        event.preventDefault();
        if (!this.open()) {
          this.open.set(true);
          // With nothing to highlight yet (suggestions still loading) none is highlighted, so
          // suggestions that arrive later are not picked by Enter before the person chose one.
          this.activeIndex.set(
            items.length ? (event.key === 'ArrowDown' ? 0 : items.length - 1) : -1,
          );
          return;
        }
        if (!items.length) return;
        const last = items.length - 1;
        if (this.shownIndex() < 0) {
          // Nothing highlighted yet: the first arrow press lands on the nearest end.
          this.activeIndex.set(event.key === 'ArrowDown' ? 0 : last);
          break;
        }
        const step = event.key === 'ArrowDown' ? 1 : -1;
        this.activeIndex.set(Math.min(last, Math.max(0, this.shownIndex() + step)));
        break;
      }
      case 'Enter': {
        // Only a suggestion the person moved to with the arrows is picked; otherwise the draft is.
        const active = this.listVisible() ? items[this.shownIndex()] : undefined;
        const enterCommits = this.keySeparators().includes('enter');
        // Enter only blocks the surrounding form's implicit submit when it commits something.
        if (active || (enterCommits && this.draft().trim())) event.preventDefault();
        if (active) {
          this.pick(active);
        } else if (enterCommits) {
          this.commitDraft();
        }
        break;
      }
      case 'Backspace':
        if (!this.draft() && this.value().length) {
          event.preventDefault();
          this.remove(this.value().length - 1);
        }
        break;
      case 'Escape':
        if (this.listVisible()) {
          event.preventDefault();
          event.stopPropagation();
          this.open.set(false);
        }
        break;
      default:
        // Other key-name separators (e.g. 'Tab', 'Space') commit a non-empty draft.
        if (this.keySeparators().includes(event.key.toLowerCase()) && this.draft().trim()) {
          event.preventDefault();
          this.commitDraft();
        }
    }
  }

  /** Commits the current draft when the optional Add button is clicked. */
  onAddClick(event: Event): void {
    event.stopPropagation();
    if (this.disabled() || this.atLimit()) return;
    const active =
      this.listVisible() && this.shownIndex() >= 0
        ? this.available()[this.shownIndex()]
        : undefined;
    if (active) {
      this.pick(active);
    } else if (this.draft().trim()) {
      this.commitDraft();
    }
    this.field().nativeElement.focus();
  }

  /** Adds a suggestion by its canonical `name` and keeps the focus in the field. */
  pick(item: GenericTagSuggestion): void {
    // At the limit nothing is added, so the draft stays: the user keeps what they typed.
    if (this.atLimit()) {
      this.add(item.name);
      this.field().nativeElement.focus();
      return;
    }
    this.add(item.name);
    this.resetField();
    this.field().nativeElement.focus();
  }

  /** Removes the tag at `index` and returns the focus to the field, so it is never lost. */
  remove(index: number): void {
    if (this.disabled()) return;
    const tag = this.value()[index];
    if (tag === undefined) return;
    this.value.update(tags => tags.filter((_, i) => i !== index));
    this.announcement.set(`${this.removedLabel()}: ${tag}`);
    this.field().nativeElement.focus();
  }

  /** Focuses the field when the box around the chips (or a chip body) is clicked. */
  focusField(event: Event): void {
    if (!(event.target as Element | null)?.closest('button, .popup')) {
      this.field().nativeElement.focus();
    }
  }

  protected readonly onFocusout = connectListboxPopup(
    this.open,
    computed(() => {
      if (!this.listVisible() || this.shownIndex() < 0) return null;
      return this.optionId(this.shownIndex());
    }),
    () => this.open.set(false),
  );

  private add(raw: string): void {
    if (this.disabled()) return;
    const tag = raw.trim().replace(/\s+/g, ' ');
    if (!tag) return;
    if (this.value().some(existing => existing.toLowerCase() === tag.toLowerCase())) return;
    if (this.atLimit()) {
      this.announcement.set(this.limitLabel());
      return;
    }
    this.value.update(tags => [...tags, tag]);
    this.announcement.set(`${this.addedLabel()}: ${tag}`);
  }

  private commitDraft(): void {
    this.add(this.draft());
    this.resetField();
  }

  /** Empties the field, closes the list and tells the host the query is gone. */
  private resetField(): void {
    const hadText = this.draft() !== '';
    this.setDraft('');
    this.field().nativeElement.value = '';
    this.open.set(false);
    if (hadText) this.query.emit('');
  }

  private setDraft(text: string): void {
    this.draft.set(text);
  }

  private announceCount(): void {
    const count = this.available().length;
    if (count) this.announcement.set(`${count} ${this.countLabel()}`);
  }
}
