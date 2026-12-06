import {
  afterNextRender,
  booleanAttribute,
  Injector,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  linkedSignal,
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

/** One option of a combobox. */
export interface GenericComboboxOption {
  /** Value written to the combobox `value` model when picked. */
  value: string;
  /** Text shown in the list and in the trigger once selected. */
  label: string;
  /** Secondary line under the label in the list (an id, a difficulty). Searched like the label. */
  description?: string;
  /** Short chip at the end of the row in the list. Searched like the label. */
  badge?: string;
}

/**
 * Compact listbox picker: a trigger with a label prefix ("Permiso:") and the current value,
 * opening a list of options. Keyboard: arrows move, Enter or Space picks, Escape closes.
 *
 * With `searchable` the trigger is a text field (WAI-ARIA editable combobox with list
 * autocomplete): typing filters the options by label, description and badge, an empty state shows
 * when nothing matches, and focus stays in the field while arrows move the active option.
 */
@Component({
  selector: 'generic-combobox',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './combobox.html',
  styleUrl: './combobox.css',
  host: {
    '(focusout)': 'onFocusout($event); onTouchFocusOut($event)',
  },
})
export class GenericCombobox {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onTouchFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly uid = uniqueId('generic-combobox');
  private readonly searchInput = viewChild<ElementRef<HTMLInputElement>>('searchInput');

  /** Prefix shown before the selected text, e.g. "Permiso:". */
  readonly label = input('');
  /** Accessible name of the trigger. Falls back to `label`. */
  readonly ariaLabel = input('');
  /** Options of the list. */
  readonly options = input<GenericComboboxOption[]>([]);
  /** `sm` is the compact 32px variant used in filter bars. */
  readonly size = input<'sm' | 'md'>('md');
  /** Dims the trigger and stops it from opening the list. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /**
   * Turns the trigger into a text field that filters the options while typing (label,
   * description and badge, case-insensitive). The selected label shows while not typing.
   */
  readonly searchable = input(false, { transform: booleanAttribute });
  /** Message of the empty state shown when `searchable` filtering matches nothing. */
  readonly emptyLabel = input('No hay resultados');
  /** Placeholder of the search field while nothing is selected. */
  readonly searchPlaceholder = input('');
  /** Makes the trigger fill its container and removes its intrinsic minimum width. */
  readonly fullWidth = input(false, { transform: booleanAttribute });
  /** Selected option value (two-way). Used when `multiple` is off. */
  readonly value = model('');
  /**
   * Turns the combobox into a multi-select: picking toggles an option, the list stays open and the
   * selection shows as removable chips. The selection is the `values` model.
   */
  readonly multiple = input(false, { transform: booleanAttribute });
  /** Selected option values (two-way). Used when `multiple` is on. */
  readonly values = model<string[]>([]);
  /** Whether the options are being loaded; shows a loading row and sets `aria-busy` on the list. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Message of the loading row. */
  readonly loadingLabel = input('Cargando…');
  /**
   * Whether `searchable` filters `options` in the component. Set it to `false` when the host loads
   * the matching options itself in response to `searchChange` or `queryChange`.
   */
  readonly filterLocally = input(true, { transform: booleanAttribute });
  /** Prefix of the accessible name of each chip remove button, e.g. "Quitar Gestor". */
  readonly removeLabel = input('Quitar');
  /** Helper text displayed below the control and linked via `aria-describedby`. */
  readonly hint = input('');
  /** Helper text shown specifically when the control is disabled. Takes precedence over `hint`. */
  readonly disabledHint = input('');
  /** Validation error message; marks the control invalid and links via `aria-describedby`. */
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** Marks the control as required (`aria-required` and visual indicator). */
  readonly required = input(false, { transform: booleanAttribute });
  /** Hides the visible label while keeping it as the accessible name. */
  readonly labelHidden = input(false, { transform: booleanAttribute });
  /** Shows an accessible clear button when a value is selected or text is typed. */
  readonly clearable = input(false, { transform: booleanAttribute });
  /** Accessible name for the clear button. */
  readonly clearLabel = input('Limpiar');

  /**
   * Emits the text typed in the search field, for hosts that load options asynchronously.
   * @deprecated Use `queryChange`, which emits the same values.
   */
  readonly searchChange = output<string>();
  /** Emits the text typed in the search field, for hosts that load options asynchronously. */
  readonly queryChange = output<string>();

  /** The message shown: `error`, else the first field error message once touched. */
  protected readonly shownError = computed(() =>
    fieldErrorMessage(this.error(), this.errors(), this.touched()),
  );
  /** Whether the control is invalid: `error` is set, or the touched field is invalid. */
  protected readonly isInvalid = computed(() =>
    fieldInvalid(this.error(), this.errors(), this.invalid(), this.touched()),
  );
  /** The hint displayed: `disabledHint` while disabled and present, else `hint`. */
  protected readonly activeHint = computed(() => {
    if (this.disabled() && this.disabledHint()) return this.disabledHint();
    return this.hint();
  });

  /** Whether the list is open. */
  readonly open = signal(false);
  /**
   * Index (in the visible options) of the keyboard-highlighted option while open. It stays inside
   * the list when the options shrink (a host change or a narrower search).
   */
  readonly activeIndex = linkedSignal<number, number>({
    source: () => this.visibleOptions().length,
    computation: (length, previous) => Math.min(previous?.value ?? 0, Math.max(0, length - 1)),
  });
  /** Text typed in the search field since the list was last closed. */
  readonly query = signal('');
  /** Whether the person has typed since opening; until then the full list and the label show. */
  private readonly typing = signal(false);

  readonly listId = `${this.uid}-list`;
  readonly emptyId = `${this.uid}-empty`;
  readonly hintId = `${this.uid}-hint`;
  readonly errorId = `${this.uid}-error`;

  /**
   * The descriptions the control points at: the error first, then the hint. `null` keeps the
   * attribute off the element.
   */
  readonly describedBy = computed(() =>
    idList(this.shownError() && this.errorId, this.activeHint() && this.hintId),
  );

  /** Whether the control currently holds a value or active search query that can be cleared. */
  protected readonly hasValue = computed(() =>
    this.multiple() ? this.values().length > 0 : Boolean(this.value() || this.query()),
  );
  /** Labels of picked options, kept so chips survive async option lists that no longer hold them. */
  private readonly knownLabels = signal<ReadonlyMap<string, string>>(new Map());

  /** Selected values as a list, whichever of `value` and `values` is in use. */
  private readonly selectedValues = computed(() =>
    this.multiple() ? this.values() : this.value() ? [this.value()] : [],
  );

  /** Selected options as chips (multi-select), resolved against the options or the label cache. */
  readonly selectedOptions = computed(() =>
    this.values().map(value => ({
      value,
      label:
        this.options().find(option => option.value === value)?.label ??
        this.knownLabels().get(value) ??
        value,
    })),
  );

  readonly selectedLabel = computed(() =>
    this.multiple()
      ? this.selectedOptions()
          .map(option => option.label)
          .join(', ')
      : (this.options().find(option => option.value === this.value())?.label ??
        this.knownLabels().get(this.value()) ??
        ''),
  );

  /** Options currently listed: all of them, or the matches while searching. */
  readonly visibleOptions = computed(() => {
    const options = this.options();
    const query = this.query().trim().toLowerCase();
    if (!this.searchable() || !this.filterLocally() || !this.typing() || !query) return options;
    return options.filter(option =>
      [option.label, option.description, option.badge].some(text =>
        text?.toLowerCase().includes(query),
      ),
    );
  });

  /** Whether searching left no options to show. */
  readonly empty = computed(
    () => this.searchable() && this.open() && !this.loading() && this.visibleOptions().length === 0,
  );

  /** Text of the search field: what is being typed, else the selected label. */
  readonly fieldText = computed(() =>
    this.typing() ? this.query() : this.multiple() ? '' : this.selectedLabel(),
  );

  /** Whether an option is part of the current selection. */
  isSelected(option: GenericComboboxOption): boolean {
    return this.selectedValues().includes(option.value);
  }

  /** Removes one value from the multi-select selection (chip remove button). */
  remove(value: string): void {
    const index = this.values().indexOf(value);
    this.values.update(values => values.filter(v => v !== value));
    // The focused remove button is destroyed: hand focus to the next chip, or the field.
    afterNextRender(
      () => {
        const buttons = this.host.nativeElement.querySelectorAll<HTMLElement>(
          '.tpi-combobox-chip-remove:not(:disabled)',
        );
        const target =
          buttons[Math.min(Math.max(index, 0), buttons.length - 1)] ??
          this.searchInput()?.nativeElement ??
          this.host.nativeElement.querySelector<HTMLElement>('.tpi-combobox-trigger');
        target?.focus();
      },
      { injector: this.injector },
    );
  }

  optionId(index: number): string {
    return `${this.uid}-opt-${index}`;
  }

  toggle(): void {
    if (this.open()) this.close();
    else this.show();
  }

  pick(option: GenericComboboxOption): void {
    if (this.multiple()) {
      this.knownLabels.update(labels => new Map(labels).set(option.value, option.label));
      this.values.update(values =>
        values.includes(option.value)
          ? values.filter(v => v !== option.value)
          : [...values, option.value],
      );
      if (this.searchable()) this.searchInput()?.nativeElement.focus();
      return;
    }
    this.knownLabels.update(labels => new Map(labels).set(option.value, option.label));
    this.value.set(option.value);
    this.close();
    if (this.searchable()) this.searchInput()?.nativeElement.focus();
  }

  /** Clears the current value or typed query and restores focus to the input or trigger. */
  clear(event?: Event): void {
    event?.stopPropagation();
    if (this.disabled()) return;
    const queryChanged = this.query() !== '';
    this.value.set('');
    this.values.set([]);
    this.query.set('');
    this.typing.set(false);
    if (queryChanged) {
      this.searchChange.emit('');
      this.queryChange.emit('');
    }
    if (this.searchable()) {
      this.searchInput()?.nativeElement.focus();
    } else {
      this.host.nativeElement.querySelector<HTMLElement>('.tpi-combobox-trigger')?.focus();
    }
  }

  /** Typing in the search field filters the list and opens it. */
  onInput(event: Event): void {
    if (this.disabled()) return;
    const text = (event.target as HTMLInputElement).value;
    this.query.set(text);
    this.searchChange.emit(text);
    this.queryChange.emit(text);
    this.typing.set(true);
    this.activeIndex.set(0);
    this.open.set(true);
  }

  /** Opens the list from a click on the search field or its label/padding (it never closes it). */
  onFieldClick(): void {
    if (this.disabled()) return;
    this.searchInput()?.nativeElement.focus();
    if (!this.open()) this.show();
  }

  /** Focuses the field from a click on the chevron or the label and toggles the list. */
  onFieldChevron(event: Event): void {
    if (this.disabled()) return;
    event.preventDefault();
    this.searchInput()?.nativeElement.focus();
    this.toggle();
  }

  onKeydown(event: KeyboardEvent): void {
    const last = this.visibleOptions().length - 1;
    const searching = this.searchable();
    switch (event.key) {
      case 'ArrowDown':
      case 'ArrowUp': {
        event.preventDefault();
        if (!this.open()) {
          this.show();
          return;
        }
        if (last < 0) return;
        const step = event.key === 'ArrowDown' ? 1 : -1;
        this.activeIndex.update(i => Math.min(last, Math.max(0, i + step)));
        break;
      }
      case 'Home':
      case 'End':
        // In a text field these keys move the caret.
        if (searching || !this.open() || last < 0) return;
        event.preventDefault();
        this.activeIndex.set(event.key === 'Home' ? 0 : last);
        break;
      case 'Enter':
      case ' ': {
        // Space types a character in the search field.
        if (searching && event.key === ' ') return;
        const option = this.visibleOptions()[this.activeIndex()];
        if (searching && !(this.open() && option)) {
          // An open list with nothing to pick still owns Enter, so a form around it is not submitted.
          if (this.open() && event.key === 'Enter') event.preventDefault();
          return;
        }
        event.preventDefault();
        if (this.open() && option) this.pick(option);
        else this.show();
        break;
      }
      case 'Escape':
        if (this.open()) {
          event.preventDefault();
          this.close();
        }
        break;
    }
  }

  /** Closes the popup for an outside click; retained for existing programmatic callers. */
  onDocumentClick(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) this.close();
  }

  /** Id of the highlighted option, or `null` when the list no longer has one at that index. */
  protected readonly activeDescendant = computed(() =>
    this.visibleOptions()[this.activeIndex()] ? this.optionId(this.activeIndex()) : null,
  );

  protected readonly onFocusout = connectListboxPopup(
    this.open,
    this.activeDescendant,
    () => this.close(),
    'click',
  );

  private show(): void {
    this.typing.set(false);
    this.query.set('');
    const selected = this.options().findIndex(option => this.isSelected(option));
    this.activeIndex.set(Math.max(0, selected));
    this.open.set(true);
  }

  private close(): void {
    if (this.query()) {
      this.searchChange.emit('');
      this.queryChange.emit('');
    }
    this.open.set(false);
    this.typing.set(false);
    this.query.set('');
  }
}
