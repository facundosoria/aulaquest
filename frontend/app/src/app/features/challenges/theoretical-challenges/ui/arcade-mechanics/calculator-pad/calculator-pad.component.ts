import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { MachineSkin, calculatorCasing } from '../machine-skin';
import { MechanicSound } from '../../../../../../core/services/mechanic-sound';

/** The display is empty (shows 0) at this value. */
const EMPTY = '0';

/** Most characters in the display, sign and point included: what the 7-segment display can show. */
const MAX_CHARS = 10;

/** Cells of the 7-segment display, one per character. */
const DISPLAY_CELLS = 10;

/** How long a pressed key stays sunk, in milliseconds. */
const PRESS_MS = 90;

/** How long the display blinks after a confirmation, in milliseconds. */
const FLASH_MS = 480;

/** One key of the pad: `k` is the action it sends, `aria` is the i18n key of the name of the icon-only keys. */
interface CalcKey {
  readonly k: string;
  readonly label: string;
  readonly aria?: string;
  readonly op?: boolean;
}

/** The keys in grid order, three per row. */
const KEYS: readonly CalcKey[] = [
  { k: '7', label: '7' },
  { k: '8', label: '8' },
  { k: '9', label: '9' },
  { k: '4', label: '4' },
  { k: '5', label: '5' },
  { k: '6', label: '6' },
  { k: '1', label: '1' },
  { k: '2', label: '2' },
  { k: '3', label: '3' },
  { k: '0', label: '0' },
  { k: '.', label: '.' },
  { k: 'minus', label: '−', aria: 'theoretical.arcade.calculator.signChange' },
  { k: 'clear', label: 'C', aria: 'theoretical.arcade.calculator.clear' },
  { k: 'back', label: '⌫', aria: 'theoretical.arcade.calculator.backspace' },
  { k: 'eq', label: '=', aria: 'theoretical.arcade.calculator.confirm', op: true },
];

/** One segment of a digit, on a 5 x 11 grid: its box in that grid. */
interface Segment {
  readonly key: string;
  readonly x: number;
  readonly y: number;
  readonly w: number;
  readonly h: number;
}

/** The seven segments and the decimal point's place, as the prototype drew them. */
const SEGMENTS: readonly Segment[] = [
  { key: 'a', x: 1, y: 0, w: 3, h: 1 },
  { key: 'b', x: 4, y: 1, w: 1, h: 4 },
  { key: 'c', x: 4, y: 6, w: 1, h: 4 },
  { key: 'd', x: 1, y: 10, w: 3, h: 1 },
  { key: 'e', x: 0, y: 6, w: 1, h: 4 },
  { key: 'f', x: 0, y: 1, w: 1, h: 4 },
  { key: 'g', x: 1, y: 5, w: 3, h: 1 },
];

/** Which segments light up for each character, by their keys in SEGMENTS. */
const DIGIT_SEGMENTS: Readonly<Record<string, string>> = {
  '0': 'abcdef',
  '1': 'bc',
  '2': 'abged',
  '3': 'abgcd',
  '4': 'fgbc',
  '5': 'afgcd',
  '6': 'afgedc',
  '7': 'abc',
  '8': 'abcdefg',
  '9': 'abcdfg',
  '-': 'g',
};

/** One character of the display: the lit segments and whether its point is lit. */
interface Cell {
  readonly lit: string;
  readonly dot: boolean;
}

/** Reads the display as cells, right-aligned, the decimal point sitting on the digit before it. */
function toCells(text: string): Cell[] {
  const tokens: { lit: string; dot: boolean }[] = [];
  for (const c of text) {
    if (c === '.') {
      if (tokens.length) tokens[tokens.length - 1].dot = true;
    } else {
      tokens.push({ lit: DIGIT_SEGMENTS[c] ?? '', dot: false });
    }
  }
  const blanks: Cell[] = Array.from({ length: Math.max(0, DISPLAY_CELLS - tokens.length) }, () => ({
    lit: '',
    dot: false,
  }));
  return [...blanks, ...tokens];
}

/**
 * Keeps what the display can hold: one sign at the start, one point, digits
 * only, at most MAX_CHARS, no leading zeros. Used for typed and pasted text
 * alike, so the display never shows something the calculator could not make.
 */
function sanitize(raw: string): string {
  let out = '';
  let dot = false;
  for (const c of raw.replace(',', '.')) {
    if (c >= '0' && c <= '9') out += c;
    else if (c === '.' && !dot) {
      out += c;
      dot = true;
    } else if (c === '-' && out === '') out = '-';
  }
  out = out.slice(0, MAX_CHARS).replace(/^(-?)0+(?=\d)/, '$1');
  if (out === '' || out === '-') return EMPTY;
  if (out === '.') return '0.';
  if (out === '-.') return '-0.';
  return out;
}

/** The display after typing one digit, or null when it is full. */
function appendDigit(cs: string, digit: string): string | null {
  if (cs === EMPTY) return digit;
  if (cs === '-0') return '-' + digit;
  if (cs.length >= MAX_CHARS) return null;
  return cs + digit;
}

/** The display after the point, or null when there is already one or it is full. */
function appendDecimal(cs: string): string | null {
  if (cs.includes('.') || cs.length >= MAX_CHARS) return null;
  return cs + '.';
}

/** The display with its sign flipped, or null when adding a sign would overflow it. */
function toggleSign(cs: string): string | null {
  if (cs.startsWith('-')) return cs.slice(1) || EMPTY;
  if (cs.length >= MAX_CHARS) return null;
  return '-' + cs;
}

/** The display without its last character; a lone digit or lone sign goes back to zero. */
function backspace(cs: string): string {
  return cs.length <= 1 || (cs.length === 2 && cs.startsWith('-')) ? EMPTY : cs.slice(0, -1);
}

/**
 * The display after one key, or null when the key is refused (a second point,
 * a full display): then nothing changes and nothing clicks.
 */
function editDisplay(cs: string, k: string): string | null {
  if (/^\d$/.test(k)) return appendDigit(cs, k);
  switch (k) {
    case '.':
      return appendDecimal(cs);
    case 'minus':
      return toggleSign(cs);
    case 'back':
      return backspace(cs);
    case 'clear':
      return EMPTY;
    default:
      return null;
  }
}

/** The key a physical key stands for, or null when the calculator does not use it. */
function keyFor(physical: string): string | null {
  if (/^\d$/.test(physical)) return physical;
  if (physical === '.' || physical === ',') return '.';
  if (physical === '-') return 'minus';
  if (physical === 'Backspace') return 'back';
  if (physical === 'Enter') return 'eq';
  return null;
}

/** The user's OS asks for less motion: no blink, no transition. */
function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

/**
 * The arcade calculator for numeric questions (NUMERIC). The student taps the
 * pad or types; the display shows the number and never says whether it is right.
 * Confirming sends the number up, and the page grades it.
 *
 * Read-only when `locked`: it shows the saved value, and only Escape or
 * "Volver" still leave it.
 */
@Component({
  selector: 'app-calculator-pad',
  imports: [TPipe],
  templateUrl: './calculator-pad.component.html',
  styleUrl: './calculator-pad.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalculatorPadComponent {
  /** The answer saved before, shown when the pad reopens. */
  readonly value = input<string | null>(null);

  /** The machine's skin: the calculator's case follows it (see `calculatorCasing`). */
  readonly skin = input<MachineSkin>('classic');

  /** Whether the answer is frozen: it shows the value and takes no input. */
  readonly locked = input(false);

  /** The student confirmed the number. */
  readonly confirm = output<number>();

  /** The student left the pad: Escape on an empty display, or "Volver". */
  readonly dismissed = output<void>();

  protected readonly keys = KEYS;
  protected readonly segments = SEGMENTS;
  protected readonly casing = computed(() => calculatorCasing(this.skin()));
  protected readonly display = signal(EMPTY);
  protected readonly cells = computed(() => toCells(this.display()));
  protected readonly pressed = signal<string | null>(null);
  protected readonly saved = signal('');

  private readonly sound = inject(MechanicSound);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');
  private readonly lcd = viewChild.required<ElementRef<HTMLElement>>('lcd');
  private pressTimer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    // A new saved value (the pad reopens on an answer) replaces what is on screen.
    effect(() => {
      const saved = this.value();
      untracked(() => this.display.set(saved === null ? EMPTY : sanitize(saved)));
    });
    inject(DestroyRef).onDestroy(() => clearTimeout(this.pressTimer));
    // The student types at once, without a click first (H3).
    afterNextRender(() => this.field().nativeElement.focus({ preventScroll: true }), {
      injector: this.injector,
    });
  }

  /** Sends the number on the display, as "=" or Enter do: the "Entregar" button of the machine calls it. */
  send(): void {
    this.confirmAnswer();
  }

  /** Taps on the pad keep the hidden input focused, so the keyboard keeps working. */
  protected onPointerDown(event: MouseEvent): void {
    this.sound.unlock();
    event.preventDefault();
    this.field().nativeElement.focus({ preventScroll: true });
  }

  /** A click on a key: the same as pressing its physical key. */
  protected onKey(k: string): void {
    this.sound.unlock();
    this.act(k);
    this.field().nativeElement.focus({ preventScroll: true });
  }

  /** Shows a key as pressed for a moment. */
  protected press(k: string): void {
    this.pressed.set(k);
    clearTimeout(this.pressTimer);
    this.pressTimer = setTimeout(() => this.pressed.set(null), PRESS_MS);
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.isComposing) return;
    this.sound.unlock();
    // Escape always leaves: the student is never trapped in a locked pad.
    if (event.key === 'Escape') {
      event.preventDefault();
      if (this.locked() || this.display() === EMPTY) this.dismissed.emit();
      else this.act('clear');
      return;
    }
    const k = keyFor(event.key);
    if (k === null || this.locked()) {
      // Printable keys never reach the field: the display is the only thing that changes.
      if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey)
        event.preventDefault();
      return;
    }
    event.preventDefault();
    this.press(k);
    this.act(k);
  }

  /** Paste and other input changes: keep only what the display can show. */
  protected onInput(event: Event): void {
    const el = event.target as HTMLInputElement;
    if (this.locked()) {
      el.value = this.display();
      return;
    }
    const next = sanitize(el.value);
    this.display.set(next);
    el.value = next;
  }

  private act(k: string): void {
    if (k === 'eq') {
      this.confirmAnswer();
      return;
    }
    const next = editDisplay(this.display(), k);
    if (next === null) return;
    this.display.set(next);
    this.sound.beep();
  }

  private confirmAnswer(): void {
    if (this.locked()) return;
    const text = this.display().replace(/\.$/, '');
    this.saved.set(this.i18n.t('pads.saved', { text }));
    this.blink();
    this.sound.doubleBeep();
    // Number('-0') is -0, and `|| 0` turns it into a plain zero.
    this.confirm.emit(Number(text) || 0);
  }

  /** The display blinks once, as a calculator does when it accepts a number. */
  private blink(): void {
    if (prefersReducedMotion()) return;
    const el = this.lcd().nativeElement;
    // jsdom and some old browsers have no Element.animate: the blink is decoration, so skip it.
    if (typeof el.animate !== 'function') return;
    el.animate(
      [{ opacity: 1 }, { opacity: 0.15 }, { opacity: 1 }, { opacity: 0.15 }, { opacity: 1 }],
      { duration: FLASH_MS },
    );
  }
}
