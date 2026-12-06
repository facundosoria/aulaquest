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
import { MECHANICS_ART, MachineSkin } from '../machine-skin';
import { MechanicSound } from '../../../../../../core/services/mechanic-sound';

/** Width of one character cell on the carriage, in canvas pixels (the art is drawn at 1x). */
const CHAR_WIDTH = 9;

/** The art is drawn at 112 x 88 and shown at 3x: each sprite pixel is three screen pixels. */
const ART_SCALE = 3;

/** The longest answer the sheet takes. */
const MAX_CHARS = 60;

/** The bell rings once when the student reaches this many characters. */
const WARN_AT = 55;

/** How long the carriage takes to move one character, in milliseconds. */
const TRAVEL_MS = 90;

/** How long the carriage takes to fly back to the start of the line. */
const RETURN_MS = 250;

/** The carriage starts flying back this long after the lever goes down. */
const RETURN_DELAY_MS = 260;

/** How long the lever stays down, in milliseconds. */
const LEVER_MS = 200;

/** How long a pressed key stays sunk, in milliseconds. */
const KEY_MS = 90;

/** How long an erased character fades out, in milliseconds. */
const ERASE_MS = 120;

/** Gap between the typebars when they hit the paper, in milliseconds. */
const STRIKE_STEP_MS = 25;

/** When the typebar lifts off the paper, in milliseconds after the strike starts. */
const STRIKE_END_MS = 75;

/** The sprite of the pressed key is 7 x 7, with its center at (3, 3). */
const KEY_CENTER = 3;

/** Colors of each skin: the paper, its shadow and the metal of the carriage. */
const PALETTES: Readonly<Record<MachineSkin, { paper: string; ps: string; metal: string }>> = {
  classic: { paper: '#f3ead2', ps: '#d6c8a4', metal: '#b8bec8' },
  wood: { paper: '#f0e2c4', ps: '#cdb88d', metal: '#c9a46a' },
  chrome: { paper: '#eef3f8', ps: '#c3cfdf', metal: '#d6e2f0' },
  jade: { paper: '#f3e7d0', ps: '#d9c8a6', metal: '#c8ccd4' },
};

/**
 * The keys in the art's keys.json: each row starts at (left, top) and the key
 * of letter i sits at left + 6 * i + 2, top + 2. The letters are the QWERTY rows.
 */
const ROWS: readonly { n: number; top: number; left: number; letters: string }[] = [
  { n: 10, top: 66, left: 27, letters: 'QWERTYUIOP' },
  { n: 9, top: 60, left: 30, letters: 'ASDFGHJKL' },
  { n: 8, top: 54, left: 33, letters: 'ZXCVBNM' },
];

/** Control characters a pasted text may carry: they have no key and no glyph. */
const isControl = (ch: string): boolean => {
  const code = ch.codePointAt(0) ?? 0;
  return code < 32 || code === 127;
};

/** The text without its control characters. */
const withoutControl = (text: string): string =>
  Array.from(text)
    .filter(ch => !isControl(ch))
    .join('');

/** One character on the sheet. The id tells the view which span it is when the text shifts. */
interface Glyph {
  readonly id: number;
  readonly ch: string;
  /** Ink density: each letter prints a little differently, as a real typebar does. */
  readonly opacity: number;
  /** A pixel of vertical wobble for the same reason. */
  readonly dy: number;
  /** True while a just-erased character fades out. */
  readonly erasing: boolean;
}

/** Where the pressed key's sprite goes, in screen pixels. */
interface KeyPress {
  readonly left: number;
  readonly top: number;
}

/** Whether the user's OS asks for less motion (the carriage then jumps instead of sliding). */
function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

/**
 * The arcade typewriter for short answers (SHORT_ANSWER). Each letter types on
 * a sheet of paper: the carriage moves, a typebar strikes, the key sinks and a
 * click sounds. The sheet shows what was typed and never says whether it is
 * right. Enter sends the text up, and the page grades it.
 *
 * Read-only when `locked`: the sheet shows the saved text and only Escape or
 * "Volver" still leave it.
 */
@Component({
  selector: 'app-typewriter-pad',
  templateUrl: './typewriter-pad.component.html',
  styleUrl: './typewriter-pad.component.css',
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TypewriterPadComponent {
  private readonly i18n = inject(I18nPort);

  /** The answer saved before, shown on the sheet when the pad reopens. */
  readonly value = input<string | null>(null);

  /** The machine's skin: which set of layers and colors to draw. */
  readonly skin = input<MachineSkin>('classic');

  /** Whether the answer is frozen: it shows the sheet and takes no typing. */
  readonly locked = input(false);

  /** The student pressed Enter: the text as typed. */
  readonly confirm = output<string>();

  /** The student left the pad: Escape on an empty sheet, or "Volver". */
  readonly dismissed = output<void>();

  protected readonly dir = computed(() => `${MECHANICS_ART}/typewriter/${this.skin()}/`);
  protected readonly palette = computed(() => PALETTES[this.skin()]);
  protected readonly glyphs = signal<Glyph[]>([]);
  protected readonly typedText = signal('');
  protected readonly position = signal(0);
  protected readonly carriageMs = signal(0);
  protected readonly carriage = computed(() => ({
    transform: `translate3d(${-this.position() * CHAR_WIDTH}px,0,0)`,
    transition: this.carriageMs() ? `transform ${this.carriageMs()}ms linear` : 'none',
  }));
  protected readonly barSrc = signal<string | null>(null);
  protected readonly keyPress = signal<KeyPress | null>(null);
  protected readonly leverDown = signal(false);
  protected readonly carriageFile = computed(
    () => this.dir() + (this.leverDown() ? 'carriage-lever-down.png' : 'carriage.png'),
  );
  protected readonly saved = signal('');

  private readonly sound = inject(MechanicSound);
  private readonly injector = inject(Injector);
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');

  /** The characters on the sheet, in order. */
  private typed: Glyph[] = [];
  /** Characters that were erased and are fading out, at the end of the line. */
  private fading: Glyph[] = [];
  private nextId = 0;
  /** Whether the next strike uses the right-hand typebars, which alternate for a cleaner strike. */
  private sideRight = false;
  private strikeTimers: ReturnType<typeof setTimeout>[] = [];
  private keyTimer: ReturnType<typeof setTimeout> | undefined;
  private leverTimer: ReturnType<typeof setTimeout> | undefined;
  private returnTimer: ReturnType<typeof setTimeout> | undefined;
  /** Every timer still pending, so leaving the page cancels them all. */
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();

  constructor() {
    // A new saved value (the pad reopens on an answer) replaces what is on the sheet.
    effect(() => {
      const saved = this.value();
      untracked(() => this.load(saved ?? ''));
    });
    inject(DestroyRef).onDestroy(() => this.timers.forEach(id => clearTimeout(id)));
    // The student types at once, without a click first (H3).
    afterNextRender(() => this.field().nativeElement.focus({ preventScroll: true }), {
      injector: this.injector,
    });
  }

  /** Sends the text on the sheet, as Enter does: the "Entregar" button of the machine calls it. */
  send(): void {
    if (!this.locked()) {
      this.submit();
    }
  }

  /** Taps on the machine keep the hidden input focused, so the keyboard keeps working. */
  protected onPointerDown(event: MouseEvent): void {
    this.sound.unlock();
    event.preventDefault();
    this.field().nativeElement.focus({ preventScroll: true });
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.isComposing) return;
    this.sound.unlock();
    // Escape always leaves, and only when the sheet is empty does it leave an open pad by itself.
    if (event.key === 'Escape' && (this.locked() || this.typed.length === 0)) {
      event.preventDefault();
      this.dismissed.emit();
      return;
    }
    if (this.locked()) {
      if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey)
        event.preventDefault();
      return;
    }
    if (event.key === 'Enter') {
      event.preventDefault();
      this.submit();
      return;
    }
    if (event.key === 'Backspace') {
      event.preventDefault();
      this.erase();
      return;
    }
    // Any printable character. Control keys (arrows, Tab, F1) have names longer than one character and pass.
    if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault();
      this.type(event.key);
    }
  }

  /** Paste and other input changes: the whole sheet is rebuilt from the field. */
  protected onInput(event: Event): void {
    const el = event.target as HTMLInputElement;
    if (this.locked()) {
      el.value = this.typedText();
      return;
    }
    const chars = Array.from(withoutControl(el.value)).slice(0, MAX_CHARS);
    this.cancel(this.returnTimer);
    this.fading = [];
    this.typed = chars.map(ch => this.makeGlyph(ch));
    this.publish();
    this.move(this.typed.length, 0);
    el.value = this.typedText();
  }

  private load(text: string): void {
    const chars = Array.from(withoutControl(text)).slice(0, MAX_CHARS);
    this.typed = chars.map(ch => this.makeGlyph(ch));
    this.fading = [];
    this.publish();
    this.move(this.typed.length, 0);
  }

  private type(ch: string): void {
    if (this.typed.length >= MAX_CHARS) return;
    this.cancel(this.returnTimer);
    const n = this.typed.length;
    this.typed = [...this.typed, this.makeGlyph(ch)];
    this.publish();
    if (ch === ' ') {
      this.sound.softClac();
    } else {
      this.pressKey(ch);
      this.strike();
      this.sound.clac();
    }
    this.move(n + 1, TRAVEL_MS);
    if (this.typed.length === WARN_AT) this.sound.bell();
  }

  private erase(): void {
    if (this.typed.length === 0) return;
    this.cancel(this.returnTimer);
    const last = this.typed[this.typed.length - 1];
    this.typed = this.typed.slice(0, -1);
    this.fading = [...this.fading, { ...last, erasing: true }];
    this.publish();
    this.after(this.reducedMotion() ? 0 : ERASE_MS, () => {
      this.fading = this.fading.filter(g => g.id !== last.id);
      this.publish();
    });
    this.move(this.typed.length, TRAVEL_MS);
    this.sound.backspace();
  }

  /**
   * Enter: the lever goes down, the bell rings and the carriage flies back to
   * the start of the line and returns to where the text ends.
   */
  private submit(): void {
    const text = this.typedText();
    this.saved.set(
      this.i18n.t('typewriter.saved', { text: text || this.i18n.t('typewriter.empty') }),
    );
    this.sound.bell();
    this.sound.carriageReturn();
    if (!this.reducedMotion()) {
      this.cancel(this.leverTimer);
      this.leverDown.set(true);
      this.leverTimer = this.after(LEVER_MS, () => this.leverDown.set(false));
      const n = this.typed.length;
      this.cancel(this.returnTimer);
      this.move(0, RETURN_MS);
      this.returnTimer = this.after(RETURN_DELAY_MS, () => this.move(n, RETURN_MS));
    }
    this.confirm.emit(text);
  }

  /** The typebars strike one after another, alternating sides so the strike looks mechanical. */
  private strike(): void {
    this.strikeTimers.forEach(id => this.cancel(id));
    this.strikeTimers = [];
    const suffix = this.sideRight ? 'r' : '';
    this.sideRight = !this.sideRight;
    [1, 2, 3].forEach((n, i) => {
      this.strikeTimers.push(
        this.after(i * STRIKE_STEP_MS, () => {
          this.barSrc.set(`${this.dir()}typebar-${n}${suffix}.png`);
        }),
      );
    });
    this.strikeTimers.push(this.after(STRIKE_END_MS, () => this.barSrc.set(null)));
  }

  /** The key sinks where its letter is on the pad; a character with no key sinks a random one. */
  private pressKey(ch: string): void {
    const spot = this.keySpot(ch);
    this.keyPress.set({
      left: (spot.x - KEY_CENTER) * ART_SCALE,
      top: (spot.y - KEY_CENTER) * ART_SCALE,
    });
    this.cancel(this.keyTimer);
    this.keyTimer = this.after(KEY_MS, () => this.keyPress.set(null));
  }

  private keySpot(ch: string): { x: number; y: number } {
    // Accents are dropped so "é" sinks the E key.
    const upper = ch.normalize('NFD').replace(/[̀-ͯ]/g, '').toUpperCase();
    if (upper.length === 1) {
      for (const row of ROWS) {
        const i = row.letters.indexOf(upper);
        if (i >= 0) return { x: row.left + 6 * i + 2, y: row.top + 2 };
      }
    }
    const row = ROWS[Math.floor(Math.random() * ROWS.length)];
    return { x: row.left + 6 * Math.floor(Math.random() * row.n) + 2, y: row.top + 2 };
  }

  private makeGlyph(ch: string): Glyph {
    return {
      id: this.nextId++,
      ch,
      opacity: Number((0.78 + Math.random() * 0.22).toFixed(2)),
      dy: Math.round(Math.random() * 2 - 1),
      erasing: false,
    };
  }

  /** Publishes the sheet: the typed text and the characters, the fading ones last. */
  private publish(): void {
    this.glyphs.set([...this.typed, ...this.fading]);
    this.typedText.set(this.typed.map(g => g.ch).join(''));
  }

  /** Moves the carriage to character n, over `ms` (instantly with reduced motion). */
  private move(n: number, ms: number): void {
    this.carriageMs.set(ms && !this.reducedMotion() ? ms : 0);
    this.position.set(n);
  }

  private reducedMotion(): boolean {
    return prefersReducedMotion();
  }

  private after(ms: number, fn: () => void): ReturnType<typeof setTimeout> {
    const id = setTimeout(() => {
      this.timers.delete(id);
      fn();
    }, ms);
    this.timers.add(id);
    return id;
  }

  private cancel(id: ReturnType<typeof setTimeout> | undefined): void {
    if (id === undefined) return;
    clearTimeout(id);
    this.timers.delete(id);
  }
}
