import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { I18nPort } from '../../../core/i18n';
import { foldText } from '../../../core/utils/fold-text';

/** One entry of the list: the value the parent stores and the text the user reads and searches. */
export interface SearchableSelectOption {
  value: string;
  label: string;
  /** Second line of the option in the list, to tell apart entries with the same label. */
  description?: string;
  /**
   * More words the search matches besides the label (a code, an id), never shown. A word matches
   * from its start: a short search does not hit the middle of a long code.
   */
  keywords?: string;
}

/** Unique ids per instance, so two pickers on one page never share their list or label. */
let nextInstanceId = 0;

/**
 * Single-choice picker with a search box (WAI-ARIA combobox with a listbox popup). It reads as a
 * select: a click opens the whole list; typing filters it, ignoring case and accents. Arrow keys
 * move through the list, Enter picks, Escape closes and keeps the current value. Same look and
 * motion as the Backoffice multi-select filters. The parent owns the value.
 *
 * Shared because the kit has no searchable combobox yet; the standard picker for more than ~15
 * options or options read from the server.
 * TODO(ui-kit#505): replace with `GenericCombobox searchable` once it takes an error, a hint,
 * required, clearable and a typed query for server search.
 */
@Component({
  selector: 'app-searchable-select',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:click)': 'onDocumentClick($event)',
  },
  template: `
    <div
      class="field tpi-field"
      [class.is-inline]="inline()"
      [class.is-pill]="appearance() === 'pill'"
    >
      <label [for]="id + '-input'" [class.tpi-sr-only]="labelHidden()">
        {{ label() }}
        @if (required()) {
          <span class="field-required">({{ requiredText() }})</span>
        }
      </label>
      <!-- The list hangs from the control, not from the whole field: a hint under the control
           would otherwise push the options below it. -->
      <div class="anchor">
        <div
          class="control tpi-control"
          [class.is-open]="isOpen()"
          [class.is-disabled]="disabled()"
          [attr.title]="disabled() ? disabledHint() || null : null"
        >
          <svg class="search-icon" viewBox="0 0 24 24" aria-hidden="true">
            <circle cx="11" cy="11" r="7" />
            <path d="m20 20-3.5-3.5" />
          </svg>
          <input
            #inputRef
            [id]="id + '-input'"
            class="input"
            type="text"
            role="combobox"
            autocomplete="off"
            aria-autocomplete="list"
            aria-haspopup="listbox"
            [attr.aria-expanded]="isOpen()"
            [attr.aria-controls]="isOpen() ? id + '-list' : null"
            [attr.aria-activedescendant]="activeOptionId()"
            [attr.aria-invalid]="error() ? 'true' : null"
            [attr.aria-required]="required() ? 'true' : null"
            [attr.aria-describedby]="describedBy()"
            [placeholder]="placeholderText()"
            [disabled]="disabled()"
            [value]="text()"
            (focus)="selectText()"
            (click)="openList()"
            (input)="onType($any($event.target).value)"
            (keydown)="onKeydown($event)"
          />
          <!-- A bare button, not the kit's icon button: its own border and background would sit inside
             the field's. The name stays fixed; aria-expanded tells whether the list is open.
             ui-kit#505: part of the searchable picker GenericCombobox does not cover yet. -->
          <button
            type="button"
            class="chevron-btn"
            tabindex="-1"
            aria-haspopup="listbox"
            [attr.aria-label]="toggleListLabel()"
            [attr.aria-expanded]="isOpen()"
            [attr.aria-controls]="isOpen() ? id + '-list' : null"
            [disabled]="disabled()"
            (click)="toggleList()"
          >
            <svg class="chevron" [class.open]="isOpen()" viewBox="0 0 24 24" aria-hidden="true">
              <polyline points="6 9 12 15 18 9" />
            </svg>
          </button>
        </div>

        @if (isOpen()) {
          <ul class="list" role="listbox" [id]="id + '-list'" [attr.aria-label]="label()">
            @for (option of filtered(); track option.value; let index = $index) {
              <!-- Focus stays in the input (aria-activedescendant); tabindex -1 and the Enter
                 handler only cover an option focused some other way. -->
              <li
                role="option"
                class="option"
                tabindex="-1"
                [id]="id + '-option-' + index"
                [class.is-active]="index === activeIndex()"
                [attr.aria-selected]="option.value === value()"
                (mousedown)="$event.preventDefault()"
                (click)="pick(option)"
                (keydown.enter)="pick(option)"
                (mouseenter)="activeIndex.set(index)"
              >
                {{ option.label }}
                @if (option.description) {
                  <span class="option-description">{{ option.description }}</span>
                }
              </li>
            } @empty {
              <li class="empty" role="presentation">{{ noResultsText() }}</li>
            }
          </ul>
        }
      </div>

      @if (error()) {
        <p class="field-error" role="alert" [id]="id + '-error'">{{ error() }}</p>
      } @else if (hint()) {
        <p class="field-hint" [id]="id + '-hint'">{{ hint() }}</p>
      }
    </div>
  `,
  styles: `
    :host {
      display: block;
    }

    .anchor {
      position: relative;
    }

    .field-required {
      font-weight: 400;
    }

    .field-hint,
    .field-error {
      margin: 0;
      font-size: var(--fs-small);
    }

    .field-hint {
      color: var(--tpi-text-secondary);
    }

    .field-error {
      color: var(--tpi-danger);
    }

    /* Height, padding, border and font come from the kit's .tpi-control: 38px like every field. */
    .control {
      display: flex;
      align-items: center;
      gap: 0.5rem;
      transition: border-color 0.15s;
    }

    .control:hover:not(.is-disabled) {
      border-color: color-mix(in srgb, var(--tpi-text) 30%, transparent);
    }

    .control:focus-within {
      outline: 2px solid var(--tpi-primary, #38bdf8);
      outline-offset: 1px;
    }

    .control.is-disabled {
      opacity: 0.6;
      cursor: not-allowed;
    }

    .input {
      flex: 1 1 auto;
      min-width: 0;
      height: 100%;
      padding: 0;
      border: 0;
      background: none;
      font: inherit;
      color: inherit;
      outline: none;
      text-overflow: ellipsis;
    }

    .input::placeholder {
      color: var(--tpi-text-secondary, #94a3b8);
    }

    .input:disabled {
      cursor: not-allowed;
    }

    .search-icon,
    .chevron {
      flex: none;
      width: 16px;
      height: 16px;
      fill: none;
      stroke: currentcolor;
      stroke-width: 2;
      color: var(--tpi-text-secondary, #94a3b8);
    }

    /* 24px at least around the 16px chevron: the minimum target size of WCAG 2.5.8. */
    .chevron-btn {
      display: inline-flex;
      flex: none;
      align-items: center;
      justify-content: center;
      min-width: 1.5rem;
      min-height: 1.5rem;
      padding: 0;
      background: transparent;
      border: 0;
      cursor: pointer;
      color: inherit;
    }

    .chevron-btn:disabled {
      cursor: not-allowed;
    }

    .chevron {
      transition: transform 0.2s ease;
    }

    .chevron.open {
      transform: rotate(180deg);
    }

    .list {
      position: absolute;
      top: calc(100% + 0.375rem);
      left: 0;
      z-index: 50;
      width: 100%;
      max-height: 16rem;
      margin: 0;
      padding: 0.375rem;
      overflow-y: auto;
      list-style: none;
      background: var(--tpi-surface, #1e293b);
      border: 1px solid var(--tpi-border, rgb(255 255 255 / 18%));
      border-radius: 0.625rem;
      box-shadow:
        0 10px 25px -5px rgb(0 0 0 / 50%),
        0 8px 10px -6px rgb(0 0 0 / 40%);
      animation: searchable-open 0.18s ease-out;
    }

    @keyframes searchable-open {
      from {
        opacity: 0;
        transform: translateY(-4px);
      }

      to {
        opacity: 1;
        transform: translateY(0);
      }
    }

    @media (prefers-reduced-motion: reduce) {
      .list,
      .chevron {
        animation: none;
        transition: none;
      }
    }

    .option {
      padding: 0.5rem 0.625rem;
      border-radius: 0.375rem;
      font-size: var(--fs-ui);
      color: var(--tpi-text, #f8fafc);
      cursor: pointer;
    }

    .option.is-active {
      background: color-mix(in srgb, var(--tpi-primary) 14%, transparent);
    }

    .option-description {
      display: block;
      font-size: var(--fs-small);
      font-weight: 400;
      color: var(--tpi-text-secondary, #94a3b8);
    }

    .option[aria-selected='true'] {
      font-weight: 600;
      color: var(--tpi-primary, #38bdf8);
    }

    .empty {
      padding: 0.5rem 0.625rem;
      font-size: var(--fs-ui);
      color: var(--tpi-text-secondary, #94a3b8);
    }

    .field.is-inline {
      flex-direction: row;
      align-items: center;
      gap: var(--space-2);
    }

    .field.is-inline > label {
      margin: 0;
      white-space: nowrap;
      font-weight: 600;
    }

    .field.is-inline .anchor {
      min-width: 15rem;
    }

    .field.is-pill .control {
      border-radius: var(--radius-pill);
      padding-inline: 0.875rem;
      background: var(--bg-surface);
      border: var(--border-width) solid var(--border-subtle);
    }

    .field.is-pill .control:focus-within {
      border-color: var(--accent-primary-fill);
      outline: var(--focus-ring-width) solid var(--accent-primary-fill);
      outline-offset: var(--focus-ring-offset);
    }

    .field.is-pill .list {
      display: flex;
      flex-direction: column;
      gap: 0.375rem;
      padding: 0.5rem;
      border-radius: 1rem;
      background: var(--bg-surface);
      border: 1px solid var(--border-subtle);
      box-shadow: var(--shadow-pop);
    }

    .field.is-pill .option {
      border: 1px solid var(--border-subtle);
      border-radius: 0.625rem;
      padding: 0.5rem 0.75rem;
      background: var(--bg-surface);
    }

    .field.is-pill .option.is-active {
      background: color-mix(in srgb, var(--accent-primary-fill) 12%, var(--bg-surface));
      border-color: var(--accent-primary-fill);
    }
  `,
})
export class SearchableSelectComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly inputRef = viewChild<ElementRef<HTMLInputElement>>('inputRef');

  readonly label = input.required<string>();

  /** Hides the label visually; it still names the control through `<label for>`. */
  readonly labelHidden = input(false);
  readonly options = input<SearchableSelectOption[]>([]);
  /** Value of the picked option; empty when nothing is picked. */
  readonly value = input('');
  /** Shown while nothing is picked, and as the prompt when there is nothing to pick. */
  readonly placeholder = input('');
  /** Said when the search finds nothing. */
  readonly noResultsLabel = input('');
  readonly disabled = input(false);
  /** Why the picker is disabled, shown as its tooltip (e.g. there is nothing to pick yet). */
  readonly disabledHint = input('');
  /** Help under the field; it gives way to the error while there is one. */
  readonly hint = input('');
  /** What is wrong with the choice; marks the field invalid and is announced. */
  readonly error = input('');
  /** Whether a choice is mandatory, said in text and to assistive technology. */
  readonly required = input(false);
  /** The word that says it, so the host can change it. */
  readonly requiredLabel = input('');
  /**
   * Whether the picker narrows `options` by what the user types. Turn it off when the host
   * narrows them itself (a server-side search): it listens to `queryChange` and sends the matches.
   */
  readonly filterLocally = input(true);
  /**
   * Whether erasing the text and leaving the field (Tab or a click outside) clears the choice:
   * `valueChange` emits an empty value. Off, leaving always keeps the picked option.
   */
  readonly clearable = input(false);
  /** Selects the first visible filtered option when pressing Tab while typing. */
  readonly selectOnTab = input(false);
  /** Visual style of the trigger and options list. */
  readonly appearance = input<'default' | 'pill'>('default');
  /** Places the label to the left of the control instead of above it. */
  readonly inline = input(false);

  /** Emits the value of the option the user picks. */
  readonly valueChange = output<string>();
  /** Emits what the user types, and an empty text when the search ends (a pick, Escape, Tab). */
  readonly queryChange = output<string>();

  readonly id = `searchable-select-${nextInstanceId++}`;
  readonly isOpen = signal(false);
  /** What the user typed since the list opened; empty shows every option. */
  readonly query = signal('');
  readonly activeIndex = signal(0);
  /** Whether the user typed since the list opened, so an empty search means they erased it. */
  private readonly typed = signal(false);

  readonly toggleListLabel = computed(() => this.translated('', 'toggleOptions'));
  /** The texts the host left empty come from the dictionary, in the language of the page. */
  readonly placeholderText = computed(() => this.translated(this.placeholder(), 'placeholder'));
  readonly noResultsText = computed(() => this.translated(this.noResultsLabel(), 'noResults'));
  readonly requiredText = computed(() => this.translated(this.requiredLabel(), 'required'));

  readonly selectedLabel = computed(
    () => this.options().find(option => option.value === this.value())?.label ?? '',
  );

  /**
   * The box holds the search once the user types; until then (closed, or just opened) it shows the
   * picked option, selected, so typing replaces it and Backspace erases it.
   */
  readonly text = computed(() =>
    this.isOpen() && this.typed() ? this.query() : this.selectedLabel(),
  );

  readonly filtered = computed(() => {
    const query = foldText(this.query().trim());
    return query === '' || !this.filterLocally()
      ? this.options()
      : this.options().filter(
          option =>
            foldText(option.label).includes(query) ||
            foldText(option.keywords ?? '')
              .split(/\s+/)
              .some(word => word.startsWith(query)),
        );
  });

  readonly activeOptionId = computed(() =>
    this.isOpen() && this.filtered().length > 0 ? `${this.id}-option-${this.activeIndex()}` : null,
  );

  /** The message that describes the input: the error, or else the hint. */
  readonly describedBy = computed(() => {
    if (this.error()) {
      return `${this.id}-error`;
    }
    return this.hint() ? `${this.id}-hint` : null;
  });

  constructor() {
    // A picker disabled while its list is open (the form is sending, say) closes it: the options
    // must not stay on screen, and clickable, for a field that no longer takes a choice.
    effect(() => {
      if (this.disabled() && untracked(this.isOpen)) {
        this.close();
      }
    });
  }

  openList(): void {
    if (this.disabled() || this.isOpen()) {
      return;
    }
    this.query.set('');
    this.typed.set(false);
    const selected = this.options().findIndex(option => option.value === this.value());
    this.activeIndex.set(Math.max(0, selected));
    this.isOpen.set(true);
    // A click puts the caret in the name: select it again, so a mouse user can erase it too.
    this.selectText();
  }

  /**
   * Opens or closes the list from the chevron, and leaves the focus in the input either way: the
   * chevron is out of the tab sequence, so a focus left on it would make the next Tab skip the
   * field. The text of the input ends up selected, so typing replaces it instead of appending.
   */
  toggleList(): void {
    if (this.disabled()) {
      return;
    }
    if (this.isOpen()) {
      this.close();
    } else {
      this.openList();
    }
    this.focusInput();
  }

  /**
   * Selects the text of the input when it gets the focus. Closed, the input shows the picked
   * option: what the user types next replaces that name instead of being added after it.
   */
  selectText(): void {
    this.inputRef()?.nativeElement.select();
  }

  close(): void {
    const searched = this.query() !== '';
    this.isOpen.set(false);
    this.query.set('');
    // What was typed belongs to this search: a later Tab, with the list closed, erases nothing.
    this.typed.set(false);
    if (searched) {
      this.queryChange.emit('');
    }
  }

  onType(text: string): void {
    if (!this.isOpen()) {
      this.openList();
    }
    this.query.set(text);
    this.typed.set(true);
    this.activeIndex.set(0);
    this.queryChange.emit(text);
  }

  onKeydown(event: KeyboardEvent): void {
    const count = this.filtered().length;
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        if (!this.isOpen()) {
          this.openList();
        } else if (count > 0) {
          this.activeIndex.update(index => (index + 1) % count);
          this.revealActive();
        }
        break;
      case 'ArrowUp':
        event.preventDefault();
        if (this.isOpen() && count > 0) {
          this.activeIndex.update(index => (index - 1 + count) % count);
          this.revealActive();
        }
        break;
      case 'Enter': {
        // While the list is open, Enter belongs to it: with no match it must not submit the form.
        if (!this.isOpen()) {
          break;
        }
        event.preventDefault();
        const option = this.filtered()[this.activeIndex()];
        if (option) {
          this.pick(option);
        }
        break;
      }
      case 'Escape':
        if (this.isOpen()) {
          event.preventDefault();
          // Closing the list is all this Escape does: a drawer or modal around the picker listens
          // to Escape on the document and would close with the form the user is filling in.
          event.stopPropagation();
          this.close();
        }
        break;
      case 'Tab':
        if (this.selectOnTab() && this.isOpen() && this.typed() && this.query().trim() !== '') {
          const option = this.filtered()[this.activeIndex()];
          if (option) {
            this.pick(option);
            break;
          }
        }
        this.leave();
        break;
    }
  }

  pick(option: SearchableSelectOption): void {
    this.close();
    if (option.value !== this.value()) {
      this.valueChange.emit(option.value);
    }
  }

  /** The given text, or else the core.searchableSelect entry in the language of the page. */
  private translated(given: string, key: string): string {
    this.i18n.lang();
    return given || this.i18n.t(`core.searchableSelect.${key}`);
  }

  /**
   * Puts the focus in the input with its text selected. The text is written first: closing changes
   * what the input shows, and the template would write it only after the selection was made.
   */
  private focusInput(): void {
    const field = this.inputRef()?.nativeElement;
    if (!field) {
      return;
    }
    field.value = this.text();
    field.focus();
    field.select();
  }

  /** Scrolls the list so the option the arrow keys reached is in view, not past its edge. */
  private revealActive(): void {
    const id = this.activeOptionId();
    if (id) {
      this.host.nativeElement.querySelector(`[id="${id}"]`)?.scrollIntoView?.({ block: 'nearest' });
    }
  }

  onDocumentClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (this.isOpen() && target && !this.host.nativeElement.contains(target)) {
      this.leave();
    }
  }

  /**
   * Closes the list because the user left the field: a clearable picker whose text they erased
   * clears its choice. Escape and a pick only close it.
   */
  private leave(): void {
    const erased = this.clearable() && this.typed() && this.query().trim() === '';
    this.close();
    if (erased && this.value() !== '') {
      this.valueChange.emit('');
    }
  }
}
