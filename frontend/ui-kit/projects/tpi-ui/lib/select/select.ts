import { NgTemplateOutlet } from '@angular/common';
import {
  afterRenderEffect,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  effect,
  inject,
  input,
  model,
  output,
  Renderer2,
  signal,
  viewChild,
} from '@angular/core';
import { connectListboxPopup } from '../a11y/listbox-popup';
import { GenericIcon } from '../icon/icon';
import { DEFAULT_LABEL_INFO_PREFIX, GenericLabelInfo } from '../label-info/label-info';
import { idList, uniqueId } from '../a11y/ids';
import { charsAttribute } from '../chars';
import { BadgeAppearance, GenericBadge } from '../badge/badge';
import { Tone } from '../types';
import { fieldErrorMessage, fieldInvalid, GenericFieldError } from '../forms/field-state';

/** Text badge displayed beside an option in the listbox variant. */
export interface GenericSelectOptionBadge {
  label: string;
  tone?: Tone;
  appearance?: BadgeAppearance;
  ariaLabel?: string;
}

/** One option of a select. */
export interface GenericSelectOption {
  value: string;
  label: string;
  disabled?: boolean;
  /** Optional badge shown only in the open listbox. */
  badge?: GenericSelectOptionBadge;
  /** Optional leading text marker shown only in the open listbox. */
  marker?: string;
}

/** A labelled group of options, rendered as an `<optgroup>`. */
export interface GenericSelectGroup {
  label: string;
  options: GenericSelectOption[];
}

/** Labelled select with a native default and an opt-in rich listbox variant. */
@Component({
  selector: 'generic-select',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './select.html',
  styleUrl: './select.css',
  imports: [GenericBadge, GenericIcon, GenericLabelInfo, NgTemplateOutlet],
  host: {
    '(focusout)': 'onFocusout($event)',
    '[class.is-inline]': 'inline()',
    '[class.has-chars]': 'resolvedChars() !== null',
    '[style.--tpi-chars]': 'resolvedChars()',
  },
})
export class GenericSelect {
  private readonly uid = uniqueId('generic-select');

  /** `id` of the native control, so the label and the description can point at it. */
  readonly selectId = `${this.uid}-control`;
  /** `id` of the hint text, referenced by `aria-describedby`. */
  readonly hintId = `${this.uid}-hint`;
  /** `id` of the error text, referenced by `aria-describedby`. */
  readonly errorId = `${this.uid}-error`;

  /** Visible label above the control. */
  readonly label = input('');
  /** Accessible name when there is no visible label at all (`label` empty). */
  readonly ariaLabel = input('');
  /** Empty first option, shown while `value` is empty. Omitted when blank. */
  readonly placeholder = input('');
  /** Helper text under the control; stays visible next to `error`. */
  readonly hint = input('');
  /** Error message; also marks the control as `aria-invalid`. */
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
  readonly required = input(false);
  readonly disabled = input(false);
  /** Options to render, in order. Ignored when `groups` is not empty. */
  readonly options = input<GenericSelectOption[]>([]);
  /** Options grouped under a label, rendered as `<optgroup>` (e.g. nodes of each unit). */
  readonly groups = input<GenericSelectGroup[]>([]);
  /** `native` preserves the browser select; `listbox` supports rich option content. */
  readonly variant = input<'native' | 'listbox'>('native');
  /** Text shown in the listbox variant when there is no option to pick. */
  readonly emptyLabel = input('No hay opciones disponibles');
  /**
   * Width of the open listbox menu. `trigger` (the default) is as wide as the control. `content` is
   * as wide as the longest option, never narrower than the control and capped at 60ch or 90vw, so
   * no option breaks in two; a menu that would run past the right edge of the window opens aligned
   * to the right edge of the control instead, and again when the window is resized while it is
   * open. An `inline` select always has this menu. The look (fill, corners, spacing, chosen
   * option) is set with the `--tpi-select-*` variables listed in `select.md`.
   */
  readonly menuWidth = input<'trigger' | 'content'>('trigger');
  /** Whether the menu is as wide as its content: `menuWidth="content"`, or an `inline` select. */
  protected readonly fitsContent = computed(() => this.menuWidth() === 'content' || this.inline());
  /** Whether a menu as wide as its content is aligned to the right edge of the control. */
  protected readonly alignEnd = signal(false);
  private readonly renderer = inject(Renderer2);
  /**
   * Lays the field out on a line of text or code, e.g. a blank in a snippet: the host flows
   * inline, the control takes the surrounding font at a compact height, a visible label sits
   * beside it, and the hint and error are kept for assistive technology only. Works with both
   * variants.
   */
  readonly inline = input(false, { transform: booleanAttribute });
  /**
   * Field scale. `lg` is the form-field size for screens that mix the select with larger native
   * fields: a bigger, bolder label and a 44px control with larger text and padding.
   */
  readonly size = input<'md' | 'lg'>('md');
  /** Hides the label visually; it still names the control through `<label for>`. */
  readonly labelHidden = input(false, { transform: booleanAttribute });
  /**
   * Width of the control's text in characters of its font (exact in a monospace font), plus room
   * for the arrow. Without it an inline select fits its longest option, so choosing one does not
   * resize it, and a block select takes the full width.
   */
  readonly chars = input<number | undefined, unknown>(undefined, { transform: charsAttribute });
  /**
   * Selected option value (two-way bindable). An empty value selects the placeholder; an unmatched
   * value, or an empty one without a placeholder, selects no option.
   */
  readonly value = model('');
  /** Emits when the control loses focus. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();
  /** Width in characters handed to the styles as `--tpi-chars`; `null` keeps the default width. */
  readonly resolvedChars = computed(() => {
    const chars = this.chars();
    if (chars !== undefined) return chars;
    if (!this.inline()) return null;
    return Math.max(1, ...this.measuredLabels().map(label => Array.from(label).length));
  });
  /** The labels the rendered variant can show, so both fit the same longest option. */
  private readonly measuredLabels = computed(() => {
    if (this.variant() === 'listbox') return this.listboxOptions().map(option => option.label);
    const options = this.groups().length
      ? this.groups().flatMap(group => group.options)
      : this.options();
    const labels = options.map(option => option.label);
    return this.placeholder() ? [this.placeholder(), ...labels] : labels;
  });
  protected readonly open = signal(false);
  private readonly activeValue = signal<string | null>(null);
  protected readonly listboxId = `${this.uid}-listbox`;
  protected readonly listboxOptions = computed(() => {
    const options = this.groups().length
      ? this.groups().flatMap(group => group.options)
      : this.options();
    return this.placeholder()
      ? [{ value: '', label: this.placeholder() }, ...options.filter(option => option.value !== '')]
      : options;
  });
  protected readonly listboxGroups = computed(() => {
    const occurrences = new Map<string, number>();
    return this.groups().map(group => {
      const occurrence = occurrences.get(group.label) ?? 0;
      occurrences.set(group.label, occurrence + 1);
      return { ...group, id: `${this.uid}-group-${encodeURIComponent(group.label)}-${occurrence}` };
    });
  });
  protected readonly selectedOption = computed(() =>
    this.listboxOptions().find(option => option.value === this.value()),
  );
  protected readonly activeIndex = computed(() =>
    this.listboxOptions().findIndex(
      option => option.value === this.activeValue() && !option.disabled,
    ),
  );
  protected readonly activeDescendant = computed(() => {
    const option = this.listboxOptions()[this.activeIndex()];
    return this.open() && option ? this.optionId(option.value) : null;
  });
  protected readonly onFocusout = connectListboxPopup(this.open, this.activeDescendant, () =>
    this.open.set(false),
  );

  /** Marks the field touched only when focus leaves the whole control (trigger and popup). */
  protected onTriggerBlur(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (next && (event.currentTarget as HTMLElement).parentElement?.contains(next)) return;
    this.touch.emit();
  }

  protected optionId(value: string): string {
    return `${this.uid}-option-${encodeURIComponent(value)}`;
  }
  protected activate(value: string): void {
    if (
      !this.disabled() &&
      this.listboxOptions().some(option => option.value === value && !option.disabled)
    )
      this.activeValue.set(value);
  }

  /**
   * Short explanation shown in a tooltip from an info icon right after the label. The text is
   * also linked to the control with `aria-describedby`. Use `hint` for the text under the field.
   */
  readonly labelInfo = input('');
  /** Start of the accessible name of the info button; the label follows it. */
  readonly labelInfoLabel = input(DEFAULT_LABEL_INFO_PREFIX);
  /** `id` of the hidden copy of `labelInfo`, referenced by `aria-describedby`. */
  readonly labelInfoId = `${this.uid}-label-info`;
  /** Whether the info icon is drawn: it needs a text and a visible label to sit beside. */
  protected readonly showLabelInfo = computed(
    () => !!this.labelInfo() && !!this.label() && !this.labelHidden(),
  );

  /**
   * The descriptions the control points at: the error first, then the hint. `null` keeps the
   * attribute off the element.
   */
  readonly describedBy = computed(() =>
    idList(
      this.shownError() && this.errorId,
      this.hint() && this.hintId,
      this.showLabelInfo() && this.labelInfoId,
    ),
  );

  private readonly control = viewChild<ElementRef<HTMLSelectElement>>('control');
  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');
  private readonly listbox = viewChild<ElementRef<HTMLElement>>('listbox');
  private typeahead = '';
  private lastTypeahead = 0;

  constructor() {
    effect(() => {
      if (this.disabled() || this.variant() !== 'listbox') {
        this.open.set(false);
        return;
      }
      if (this.open() && this.activeIndex() < 0) {
        this.activeValue.set(this.listboxOptions().find(option => !option.disabled)?.value ?? null);
      }
    });
    // Synced after render so the options already exist. An empty or unmatched value leaves
    // selectedIndex at -1 instead of the browser falling back to the first option.
    afterRenderEffect(() => {
      this.options();
      this.groups();
      this.placeholder();
      const control = this.control();
      if (this.variant() === 'native' && control) control.nativeElement.value = this.value();
    });
    // A menu as wide as its content is aligned to the right edge of the control when it would run
    // past the right edge of the window and fits on the left. It is measured from the control, so
    // the answer does not depend on the side the menu is on now, and again when the window is
    // resized while the menu is open.
    afterRenderEffect(onCleanup => {
      const menu = this.listbox()?.nativeElement;
      // Not used, only read: the options decide the width of the menu, so it is measured again
      // when they change while it is open.
      void this.listboxOptions();
      if (!this.open() || !this.fitsContent() || !menu?.parentElement) {
        this.alignEnd.set(false);
        return;
      }
      const measure = () => this.alignEnd.set(this.runsPastRightEdge(menu));
      measure();
      onCleanup(this.renderer.listen('window', 'resize', measure));
    });
  }

  /** Whether the menu would run past the right edge of the window and fits on the left instead. */
  private runsPastRightEdge(menu: HTMLElement): boolean {
    const root = (menu.parentElement as HTMLElement).getBoundingClientRect();
    const viewport = menu.ownerDocument.documentElement.clientWidth;
    return root.left + menu.offsetWidth > viewport && root.right - menu.offsetWidth >= 0;
  }

  /** Opens the listbox with the selected option active, or the first enabled option. */
  protected showListbox(): void {
    if (this.disabled() || this.variant() !== 'listbox') return;
    const options = this.listboxOptions();
    const selected = options.findIndex(option => option.value === this.value() && !option.disabled);
    this.activeValue.set(
      options[selected]?.value ?? options.find(option => !option.disabled)?.value ?? null,
    );
    this.open.set(true);
  }

  /** Selects an enabled option and returns focus to the trigger. */
  protected choose(value: string): void {
    if (this.disabled() || !this.open()) return;
    const option = this.listboxOptions().find(option => option.value === value);
    if (!option || option.disabled) return;
    this.value.set(option.value);
    this.open.set(false);
    this.trigger()?.nativeElement.focus();
  }

  /** Handles listbox navigation, selection, dismissal, and type-ahead from its trigger. */
  protected onTriggerKeydown(event: KeyboardEvent): void {
    if (this.disabled() || this.variant() !== 'listbox') return;
    if (event.key === 'Tab') {
      this.open.set(false);
      return;
    }
    const options = this.listboxOptions();
    const enabled = options
      .map((option, index) => (!option.disabled ? index : -1))
      .filter(i => i >= 0);
    if (event.key === 'Escape') {
      if (this.open()) {
        event.preventDefault();
        this.open.set(false);
        this.trigger()?.nativeElement.focus();
      }
      return;
    }
    const isTypeaheadActive = Date.now() - this.lastTypeahead < 700 && this.typeahead.length > 0;
    if (event.key === 'Enter' || (event.key === ' ' && !isTypeaheadActive)) {
      event.preventDefault();
      if (this.open()) {
        if (this.activeIndex() >= 0) {
          const selected = this.listboxOptions()[this.activeIndex()];
          if (selected && !selected.disabled) this.choose(selected.value);
        }
      } else {
        this.showListbox();
      }
      return;
    }
    if (['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) {
      event.preventDefault();
      const wasClosed = !this.open();
      if (wasClosed) this.showListbox();
      if (!enabled.length) return;
      if (wasClosed && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) {
        return;
      }
      const current = enabled.indexOf(this.activeIndex());
      const next =
        event.key === 'Home'
          ? enabled[0]
          : event.key === 'End'
            ? enabled.at(-1)!
            : enabled[
                (current + (event.key === 'ArrowUp' ? enabled.length - 1 : 1)) % enabled.length
              ];
      this.activeValue.set(options[next].value);
      return;
    }
    if (event.key.length !== 1 || event.ctrlKey || event.altKey || event.metaKey) return;
    const now = Date.now();
    this.typeahead = `${now - this.lastTypeahead < 700 ? this.typeahead : ''}${event.key.toLocaleLowerCase()}`;
    this.lastTypeahead = now;
    const find = (query: string) =>
      enabled.find(index => options[index].label.toLocaleLowerCase().startsWith(query));
    const match =
      find(this.typeahead) ?? (event.key !== ' ' ? find(event.key.toLocaleLowerCase()) : undefined);
    event.preventDefault();
    if (match === undefined) return;
    if (!this.open()) this.showListbox();
    this.activeValue.set(options[match].value);
  }
}
