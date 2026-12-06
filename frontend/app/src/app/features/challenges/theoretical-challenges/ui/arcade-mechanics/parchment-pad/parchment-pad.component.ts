import {
  ChangeDetectionStrategy,
  Component,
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

/** The longest answer the parchment takes, in characters: an open answer is a paragraph or two. */
const MAX_CHARS = 1000;

/** The ink of each skin: dark on the paper, light on the chrome datapad. */
const INK: Readonly<Record<MachineSkin, string>> = {
  classic: '#0e0e12',
  wood: '#1c1410',
  chrome: '#d6f9ff',
  jade: '#17171c',
};

/**
 * The arcade lectern for open answers (OPEN_ANSWER): a parchment in front of the
 * scene where the student writes a text, and a seal to close it. The parchment
 * shows what was written and never says whether it is right; the page grades it.
 *
 * Read-only when `locked`: the parchment shows the saved text and only Escape or
 * "Volver" still leave it.
 */
@Component({
  selector: 'app-parchment-pad',
  imports: [TPipe],
  templateUrl: './parchment-pad.component.html',
  styleUrl: './parchment-pad.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParchmentPadComponent {
  /** The answer saved before, written on the parchment when the pad reopens. */
  readonly value = input<string | null>(null);

  /** The machine's skin: which set of layers and ink to draw. */
  readonly skin = input<MachineSkin>('classic');

  /** Whether the answer is frozen: it shows the parchment and takes no writing. */
  readonly locked = input(false);

  /** The student pressed the seal (or Ctrl+Enter): the text as written. */
  readonly confirm = output<string>();

  /** The student left the pad: Escape, or "Volver". */
  readonly dismissed = output<void>();

  protected readonly maxChars = MAX_CHARS;
  protected readonly dir = computed(() => `${MECHANICS_ART}/lectern/${this.skin()}/`);
  protected readonly ink = computed(() => INK[this.skin()]);
  protected readonly text = signal('');
  protected readonly sealPressed = signal(false);
  protected readonly saved = signal('');
  protected readonly sealFile = computed(
    () => this.dir() + (this.sealPressed() ? 'seal-pressed.png' : 'seal.png'),
  );

  private readonly field = viewChild.required<ElementRef<HTMLTextAreaElement>>('field');
  private readonly injector = inject(Injector);
  private readonly i18n = inject(I18nPort);

  constructor() {
    // A new saved value (the pad reopens on an answer) replaces what is on the parchment.
    effect(() => {
      const saved = this.value();
      untracked(() => this.text.set(saved ?? ''));
    });
    // The student writes at once, without a click first.
    afterNextRender(() => this.field().nativeElement.focus({ preventScroll: true }), {
      injector: this.injector,
    });
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.isComposing) return;
    if (event.key === 'Escape') {
      event.preventDefault();
      this.dismissed.emit();
      return;
    }
    // Enter alone is a new line; Ctrl+Enter (or Cmd+Enter) seals the answer.
    if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      this.submit();
    }
  }

  protected onInput(event: Event): void {
    const el = event.target as HTMLTextAreaElement;
    if (this.locked()) {
      el.value = this.text();
      return;
    }
    this.text.set(el.value);
  }

  /** Presses the seal down, or lifts it: the seal shows the press while the pointer is on it. */
  protected pressSeal(pressed: boolean): void {
    this.sealPressed.set(pressed && !this.locked());
  }

  /** Seals the answer, as Ctrl+Enter does: the "Entregar" button of the machine calls it. */
  send(): void {
    this.submit();
  }

  /** Seals the answer. A blank parchment is no answer, as in the dialog, so nothing is sent. */
  protected submit(): void {
    if (this.locked()) return;
    const text = this.text();
    if (text.trim() === '') {
      this.saved.set(this.i18n.t('pads.sealBlank'));
      return;
    }
    this.saved.set(this.i18n.t('pads.sealed'));
    this.confirm.emit(text);
  }
}
