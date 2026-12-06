import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { ArcadeSize } from '../types';
import { ButtonVariant, toButtonVariant } from '../button/button';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/**
 * Transient copy state of the GenericCopyButton.
 */
export type CopyButtonState = 'idle' | 'copied' | 'error';

/**
 * Reusable button that copies a plain text string to the system clipboard
 * with transient feedback, accessible status announcements and theme-aligned variants.
 */
@Component({
  selector: 'generic-copy-button',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './copy-button.html',
  styleUrl: './copy-button.css',
})
export class GenericCopyButton {
  private readonly destroyRef = inject(DestroyRef);
  private readonly document = inject(DOCUMENT);

  /** The plain text string to copy to the clipboard. */
  readonly value = input.required<string>();

  /** Visual variant: aligned with GenericButton, except `link`. Default 'ghost'. */
  readonly variant = input<Exclude<ButtonVariant, 'link'>>('ghost');

  /** Size: 'sm' | 'md' | 'lg'. Default 'md'. */
  readonly size = input<ArcadeSize>('md');

  /** When true, renders icon only; accessible name taken from label. Default true. */
  readonly iconOnly = input(true, { transform: booleanAttribute });

  /** Visible/accessible label in idle state. Default: 'Copiar'. */
  readonly label = input<string>('Copiar');

  /** Label/tooltip announced and displayed during copied state. Default: 'Copiado'. */
  readonly copiedLabel = input<string>('Copiado');

  /** Error label announced when clipboard writing fails. Default: 'Error al copiar'. */
  readonly errorLabel = input<string>('Error al copiar');

  /** Duration in ms for the copied or error state before restoring idle. Default: 2000. */
  readonly feedbackDuration = input<number>(2000);

  /** Whether the copy button is disabled. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Emits true on successful copy, false on clipboard failure. */
  readonly copyResult = output<boolean>();

  private readonly _state = signal<CopyButtonState>('idle');

  /** Current transient state (read-only). */
  readonly state = this._state.asReadonly();

  private timeoutId: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    this.destroyRef.onDestroy(() => {
      if (this.timeoutId) {
        clearTimeout(this.timeoutId);
        this.timeoutId = null;
      }
    });
  }

  protected readonly currentIcon = computed<GenericIconName>(() => {
    switch (this.state()) {
      case 'copied':
        return 'check';
      case 'error':
        return 'alert';
      default:
        return 'copy';
    }
  });

  protected readonly currentLabel = computed<string>(() => {
    switch (this.state()) {
      case 'copied':
        return this.copiedLabel();
      case 'error':
        return this.errorLabel();
      default:
        return this.label();
    }
  });

  protected readonly liveAnnouncement = computed<string>(() => {
    switch (this.state()) {
      case 'copied':
        return this.copiedLabel();
      case 'error':
        return this.errorLabel();
      default:
        return '';
    }
  });

  protected readonly effectiveVariant = computed<ButtonVariant>(() => {
    const s = this.state();
    if (s === 'copied') return 'success';
    if (s === 'error') return 'danger';
    return toButtonVariant(this.variant());
  });

  /** Copies `value()` to the clipboard and handles transient state feedback. */
  async copy(): Promise<void> {
    if (this.disabled()) return;
    const text = this.value();
    try {
      const clipboard = this.document.defaultView?.navigator?.clipboard;
      if (!clipboard?.writeText) {
        throw new Error('Clipboard API unavailable');
      }
      await clipboard.writeText(text);
      this.setState('copied');
      this.copyResult.emit(true);
    } catch {
      this.setState('error');
      this.copyResult.emit(false);
    }
  }

  private setState(newState: 'copied' | 'error'): void {
    if (this.timeoutId) {
      clearTimeout(this.timeoutId);
      this.timeoutId = null;
    }
    this._state.set(newState);
    const duration = this.feedbackDuration();
    if (duration > 0) {
      this.timeoutId = setTimeout(() => {
        this._state.set('idle');
        this.timeoutId = null;
      }, duration);
    }
  }
}
