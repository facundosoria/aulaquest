import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { connectListboxPopup } from '../a11y/listbox-popup';
import { uniqueId } from '../a11y/ids';
import { focusLeft } from '../forms/field-state';

/** One person (or thing) that can be mentioned. */
export interface GenericMentionOption {
  /** Identifier handed back in `picked` (e.g. a user id). */
  value: string;
  /** Name written into the text after the trigger, e.g. "Bruno Pérez". */
  label: string;
  /** Secondary text in the list, e.g. "Alumno". */
  meta?: string;
}

/** The mention being typed: where its trigger starts and the word typed after it. */
interface MentionContext {
  start: number;
  query: string;
}

/**
 * Text field that suggests mentions while the person types `@word` (WAI-ARIA editable combobox
 * with list autocomplete). The host filters: it listens to `query` and passes the matches in
 * `options`. Picking one writes `@label ` over the typed word and emits `picked`, so the host can
 * keep the ids of the people mentioned. Focus never leaves the field.
 *
 * @example
 * ```html
 * <generic-mention-input
 *   label="Message"
 *   listLabel="Channel members"
 *   [options]="matches()"
 *   (query)="search($event)"
 *   (picked)="mentions.push($event.value)"
 *   [(value)]="message"
 * />
 * ```
 */
@Component({
  selector: 'generic-mention-input',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './mention-input.html',
  styleUrl: './mention-input.css',
  host: {
    '(focusout)': 'onFocusout($event); onTouchFocusOut($event)',
  },
})
export class GenericMentionInput {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onTouchFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-mention-input');
  private readonly singleLine = viewChild<ElementRef<HTMLInputElement>>('single');
  private readonly multiLine = viewChild<ElementRef<HTMLTextAreaElement>>('multi');

  /** Visible label. Without one, give `ariaLabel`. */
  readonly label = input('');
  /** Accessible name of the field when there is no visible `label`. */
  readonly ariaLabel = input('');
  readonly placeholder = input('');
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Renders a textarea instead of a single-line input. */
  readonly multiline = input(false, { transform: booleanAttribute });
  /** Visible rows of the textarea when `multiline`. */
  readonly rows = input(3);
  /** Character that starts a mention. */
  readonly trigger = input('@');
  /** Matches for the word being typed, already filtered by the host. */
  readonly options = input<GenericMentionOption[]>([]);
  /** Accessible name of the suggestions list. */
  readonly listLabel = input('');
  /** Word of the "N suggestions" announcement ("3 sugerencias"). */
  readonly countLabel = input('sugerencias');
  /** The text (two-way). */
  readonly value = model('');

  /**
   * Word after the trigger at the caret (empty string right after the trigger), or `null` when
   * the caret is not in a mention. Emitted only when it changes.
   */
  readonly query = output<string | null>();
  /** Emits the option the person picked. */
  readonly picked = output<GenericMentionOption>();

  /** Mention under the caret, if any. */
  private readonly context = signal<MentionContext | null>(null);
  /** Set by Escape; cleared as soon as the typed word changes. */
  private readonly dismissed = signal(false);
  /** Index of the keyboard-highlighted suggestion. */
  readonly activeIndex = signal(0);

  readonly fieldId = `${this.uid}-field`;
  readonly listId = `${this.uid}-list`;

  /** Whether the list is showing: a mention is being typed and there are matches. */
  readonly open = computed(
    () =>
      !this.disabled() && this.context() !== null && !this.dismissed() && this.options().length > 0,
  );

  /** Polite announcement of how many suggestions are available. */
  readonly status = computed(() =>
    this.open() ? `${this.options().length} ${this.countLabel()}` : '',
  );

  constructor() {
    effect(() => {
      const text = this.value();
      const ctx = this.context();
      if (!ctx) return;
      const expected = `${this.trigger()}${ctx.query}`;
      if (text.slice(ctx.start, ctx.start + expected.length) !== expected) {
        this.setContext(null);
      }
    });
  }

  optionId(index: number): string {
    return `${this.uid}-opt-${index}`;
  }

  /** Typing: updates the model and re-reads the mention at the caret. */
  onInput(event: Event): void {
    const field = event.target as HTMLInputElement | HTMLTextAreaElement;
    this.value.set(field.value);
    this.syncContext(field);
  }

  /** Caret moves (click, arrows, Home/End) change which word is being typed. */
  onCaretMove(event: Event): void {
    if (event instanceof KeyboardEvent && !CARET_KEYS.has(event.key)) return;
    this.syncContext(event.target as HTMLInputElement | HTMLTextAreaElement);
  }

  onKeydown(event: KeyboardEvent): void {
    if (!this.open() || event.isComposing) return;
    const last = this.options().length - 1;
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault();
        this.activeIndex.update(i => (i >= last ? 0 : i + 1));
        break;
      case 'ArrowUp':
        event.preventDefault();
        this.activeIndex.update(i => (i <= 0 ? last : i - 1));
        break;
      case 'Enter':
      case 'Tab': {
        const clamped = Math.min(this.activeIndex(), last);
        const option = this.options()[clamped];
        if (!option) return;
        event.preventDefault();
        this.pick(option);
        break;
      }
      case 'Escape':
        // Only the list closes; a surrounding modal or drawer keeps its Escape.
        event.preventDefault();
        event.stopPropagation();
        this.dismissed.set(true);
        break;
    }
  }

  /**
   * Writes `trigger + label` over the typed word, including the letters and digits that follow the
   * caret but not the punctuation after them. A space follows the mention only at the end of the
   * text: before a space or a punctuation mark there is already one, or none is wanted. Keeps the
   * focus and emits `picked`.
   */
  pick(option: GenericMentionOption): void {
    const field = this.field();
    const context = this.context();
    if (!field || !context || this.disabled()) return;
    const caret = field.selectionStart ?? field.value.length;
    const rest = field.value.slice(caret).replace(/^[\p{L}\p{M}\p{N}_]*/u, '');
    const mention = `${this.trigger()}${option.label}`;
    const next = field.value.slice(0, context.start) + mention + (rest ? '' : ' ') + rest;
    // The caret lands after the space that follows the mention, or right after it before punctuation.
    const position = context.start + mention.length + (!rest || /^\s/.test(rest) ? 1 : 0);
    field.value = next;
    field.setSelectionRange(position, position);
    this.value.set(next);
    this.setContext(null);
    this.picked.emit(option);
    field.focus();
  }

  /** Highlighted option index, clamped when the options shrink. */
  protected readonly shownIndex = computed(() =>
    Math.min(this.activeIndex(), Math.max(0, this.options().length - 1)),
  );

  protected readonly onFocusout = connectListboxPopup(
    this.open,
    computed(() => (this.open() ? this.optionId(this.shownIndex()) : null)),
    () => this.dismissed.set(true),
  );

  private field(): HTMLInputElement | HTMLTextAreaElement | undefined {
    return (this.multiLine() ?? this.singleLine())?.nativeElement;
  }

  private syncContext(field: HTMLInputElement | HTMLTextAreaElement): void {
    const caret = field.selectionStart ?? field.value.length;
    this.setContext(findMention(field.value, caret, this.trigger()));
  }

  private setContext(next: MentionContext | null): void {
    const previous = this.context();
    this.context.set(next);
    if (previous?.query === next?.query && (previous === null) === (next === null)) return;
    // A new word (or leaving the mention) re-enables the list that Escape had closed.
    this.dismissed.set(false);
    this.activeIndex.set(0);
    this.query.emit(next ? next.query : null);
  }
}

/** Keys that move the caret; the vertical ones matter in a multiline field, where they change line. */
const CARET_KEYS = new Set([
  'ArrowLeft',
  'ArrowRight',
  'ArrowUp',
  'ArrowDown',
  'Home',
  'End',
  'PageUp',
  'PageDown',
]);

/** The mention the caret is in: the whitespace-free word before the caret, if it starts with `trigger`. */
function findMention(text: string, caret: number, trigger: string): MentionContext | null {
  if (!trigger) return null;
  const word = /\S*$/.exec(text.slice(0, caret))?.[0] ?? '';
  if (!word.startsWith(trigger)) return null;
  return { start: caret - word.length, query: word.slice(trigger.length) };
}
