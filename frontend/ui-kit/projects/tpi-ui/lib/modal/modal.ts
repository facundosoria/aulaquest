import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { normalizeHex, readableFill } from '../theme/accent-color';
import { ArcadeTone, toTone } from '../types';
import { useDialogFocus } from './dialog-focus';

/**
 * Semantic tone or custom hex colour applied to the modal frame, surfaces, and action buttons.
 */
export type GenericModalTone = Exclude<ArcadeTone, 'neutral'> | (string & {});

/** Supported modal sizes. */
export type GenericModalSize = 'sm' | 'md' | 'lg' | 'xl';

/**
 * Generic dialog component supporting projected body, actions in `[footer]`, and a hero slot in `[hero]`.
 * Manages accessibility (focus trap, ARIA APG dialog pattern, Escape and backdrop dismissal),
 * and supports custom theme biome colors via `tone` or CSS custom properties.
 */
@Component({
  selector: 'generic-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './modal.html',
  styleUrl: './modal.css',
  host: {
    '(document:keydown.escape)': 'close()',
  },
})
export class GenericModal {
  /** Two-way binding for whether the dialog is visible. */
  readonly open = model(false);
  /** Primary dialog heading text. */
  readonly title = input('');
  /** Secondary subtitle text below the heading. */
  readonly subtitle = input('');
  /**
   * Semantic tone or raw hex colour (e.g. `#10b981`) that restyles the modal frame, surfaces
   * and action buttons. Clamped to WCAG 2.2 AA (4.5:1) against foreground text.
   * Can also be styled via CSS custom properties: `--modal-frame`, `--modal-surface-1`,
   * `--modal-surface-2`, and `--modal-accent`.
   */
  readonly tone = input<GenericModalTone | null>(null);
  /**
   * Whether the dialog is described by its body (`aria-describedby`). Turn it on for short text
   * bodies; a screen reader would read a form or other complex body out in full on open.
   */
  readonly describedByBody = input(false, { transform: booleanAttribute });
  /** Dialog width tier. */
  readonly size = input<GenericModalSize>('md');
  /** Whether the dialog can be closed via the close button, Escape key, or backdrop click. */
  readonly dismissable = input(true);
  /** Accessible label for the close icon button. */
  readonly closeLabel = input('Cerrar');
  /** Accessible name of the dialog when it has no `title`, e.g. "Filtros". */
  readonly ariaLabel = input('');
  /** Emits when the dialog closes. */
  readonly closed = output<void>();

  /** Id of the body element for `aria-describedby` association. */
  readonly bodyId = uniqueId('generic-modal-body');

  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  /**
   * Computed custom properties generated from the caller-provided tone.
   * Hex tones are clamped via `readableFill` to satisfy WCAG 2.2 AA contrast.
   */
  protected readonly toneStyles = computed<Record<string, string> | null>(() => {
    const rawTone = this.tone();
    if (!rawTone) return null;

    const hex = normalizeHex(rawTone);
    if (hex) {
      const readable = readableFill(hex);
      return {
        '--modal-tone-frame': hex,
        '--modal-tone-accent': readable.fill,
        '--modal-tone-on-accent': readable.on,
        '--modal-tone-surface-1': `color-mix(in srgb, ${hex} 8%, var(--bg-surface))`,
        '--modal-tone-surface-2': `color-mix(in srgb, ${hex} 15%, var(--bg-surface-alt))`,
      };
    }

    const mapped = toTone(rawTone as ArcadeTone);
    if (mapped === 'gold') {
      return {
        '--modal-tone-frame': 'var(--accent-gold-semantic-fill)',
        '--modal-tone-accent': 'var(--accent-gold-semantic-fill)',
        '--modal-tone-on-accent': 'var(--on-accent-gold-semantic)',
        '--modal-tone-surface-1':
          'color-mix(in srgb, var(--accent-gold-semantic-fill) 8%, var(--bg-surface))',
        '--modal-tone-surface-2':
          'color-mix(in srgb, var(--accent-gold-semantic-fill) 15%, var(--bg-surface-alt))',
      };
    }
    if (
      mapped === 'primary' ||
      mapped === 'secondary' ||
      mapped === 'success' ||
      mapped === 'danger'
    ) {
      return {
        '--modal-tone-frame': `var(--accent-${mapped}-fill)`,
        '--modal-tone-accent': `var(--accent-${mapped}-fill)`,
        '--modal-tone-on-accent': `var(--on-accent-${mapped})`,
        '--modal-tone-surface-1': `color-mix(in srgb, var(--accent-${mapped}-fill) 8%, var(--bg-surface))`,
        '--modal-tone-surface-2': `color-mix(in srgb, var(--accent-${mapped}-fill) 15%, var(--bg-surface-alt))`,
      };
    }

    // Unknown tones (typos, `warning`) would produce an invalid color-mix(); fall back to no tone.
    return null;
  });

  constructor() {
    useDialogFocus(this.panel);
  }

  close(): void {
    if (!this.open() || !this.dismissable()) return;
    this.open.set(false);
    this.closed.emit();
  }

  onBackdrop(): void {
    this.close();
  }
}
