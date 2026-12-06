import { ChangeDetectionStrategy, Component, ElementRef, input, viewChild } from '@angular/core';
import { ArcadeTone, Tone, toTone } from '../types';

/** Heading rendered as `h1`, `h2` or `h3`. The text is projected. */
@Component({
  selector: 'generic-title',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './title.html',
  styleUrl: './title.css',
})
export class GenericTitle {
  /** Heading level, which picks the tag and the size. */
  readonly level = input<1 | 2 | 3>(1);
  /** Text colour. Legacy arcade tone names are accepted and mapped. */
  readonly tone = input<Tone, ArcadeTone>('neutral', { transform: toTone });
  /** Visual size of the title. Set to `display` for hero/challenge titles. */
  readonly size = input<'auto' | 'display'>('auto');
  /** Supported theme font role. Omitting it preserves the appearance-dependent default. */
  readonly fontFamily = input<'display' | 'retro' | null>(null);

  private readonly heading = viewChild.required<ElementRef<HTMLElement>>('heading');

  /** Moves keyboard focus to the heading itself, so assistive tech announces it with its level.
   * The heading is only focusable programmatically (`tabindex="-1"`) while it holds focus. */
  focus(options?: FocusOptions): void {
    const el = this.heading().nativeElement;
    el.setAttribute('tabindex', '-1');
    el.addEventListener('blur', () => el.removeAttribute('tabindex'), { once: true });
    el.focus(options);
  }
}
