import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  booleanAttribute,
  input,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericIcon } from '../icon/icon';
import { GenericSpinner } from '../spinner/spinner';
import { GenericIconName } from '../icon/icon-names';
import { ArcadeSize } from '../types';

/**
 * Visual variant of a button, as in the redesign mock.
 *
 * `scene`, `scene-success` and `scene-danger` are the arcade game's own look (dark scene fill, tone
 * outline, square corners). They use the fixed `--arcade-palette-*` tokens, so they do not change
 * with the theme or the appearance. `outline-success` is a bordered success action (transparent
 * fill, success text and border), e.g. approving a draft.
 */
export type CurrentButtonVariant =
  | 'primary'
  | 'secondary'
  | 'gold'
  | 'success'
  | 'danger'
  | 'ghost'
  | 'quiet'
  | 'link'
  | 'scene'
  | 'scene-success'
  | 'scene-danger'
  | 'outline-success';
/** @deprecated Variant names used before 0.5.0 (`cyan`, `magenta`, `green`). */
export type LegacyButtonVariant = 'cyan' | 'magenta' | 'green';
/** Variant accepted by buttons: the current names plus the legacy ones, which are mapped. */
export type ButtonVariant = CurrentButtonVariant | LegacyButtonVariant;

const LEGACY_VARIANTS: Record<LegacyButtonVariant, CurrentButtonVariant> = {
  cyan: 'primary',
  magenta: 'secondary',
  green: 'success',
};

/** Maps a legacy variant name to the current one; current names pass through. */
export function toButtonVariant(value: ButtonVariant): CurrentButtonVariant {
  return value in LEGACY_VARIANTS
    ? LEGACY_VARIANTS[value as LegacyButtonVariant]
    : (value as CurrentButtonVariant);
}

/** Button with the mock's variants and sizes; styles come from the kit (`tpi-btn`). */
@Component({
  selector: 'generic-button',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, GenericIcon, GenericSpinner],
  templateUrl: './button.html',
  styleUrl: './button.css',
})
export class GenericButton {
  readonly variant = input<CurrentButtonVariant, ButtonVariant>('primary', {
    transform: toButtonVariant,
  });
  readonly size = input<ArcadeSize>('md');
  readonly type = input<'button' | 'submit'>('button');
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Square icon-only button; give it an `ariaLabel`. */
  readonly iconOnly = input(false, { transform: booleanAttribute });
  /** Full-width button. */
  readonly block = input(false, { transform: booleanAttribute });
  readonly ariaLabel = input<string | undefined>(undefined);
  /** Open state of the content this button shows or hides; `null` leaves `aria-expanded` out. */
  readonly ariaExpanded = input<boolean | null>(null);
  /** Id of the element this button controls (e.g. the detail it opens); `null` leaves it out. */
  readonly ariaControls = input<string | null>(null);
  /**
   * Space-separated ids of elements that describe the button, e.g. the reason it is disabled;
   * `null` leaves `aria-describedby` out.
   */
  readonly ariaDescribedBy = input<string | null>(null);
  /** Decorative icon next to the text; the accessible name stays the text (or `ariaLabel`). */
  readonly icon = input<GenericIconName | undefined>(undefined);
  /** Side of the text where `icon` goes. */
  readonly iconPosition = input<'start' | 'end'>('start');
  /** Red text for destructive actions on `ghost` and `quiet` buttons (e.g. "Delete"). */
  readonly destructive = input(false, { transform: booleanAttribute });

  /**
   * Async action in progress: shows a spinner, sets `aria-busy` and blocks activation. The button
   * stays focusable (it is not `disabled`) so focus is not lost.
   */
  readonly busy = input(false, { transform: booleanAttribute });
  /** Toggle state exposed as `aria-pressed`; `null` (default) leaves the attribute out. */
  readonly pressed = input<boolean | null>(null);

  private readonly control = viewChild.required<ElementRef<HTMLButtonElement>>('control');

  /** Swallows activation while `busy`, so neither listeners on the host nor form submit fire. */
  protected onClick(event: Event): void {
    if (!this.busy()) return;
    event.preventDefault();
    event.stopImmediatePropagation();
  }

  /** Moves focus to the native button, so consumers do not query the kit's markup. */
  focus(options?: FocusOptions): void {
    this.control().nativeElement.focus(options);
  }
}
