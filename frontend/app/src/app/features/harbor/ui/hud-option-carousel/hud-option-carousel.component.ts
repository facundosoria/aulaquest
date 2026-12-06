import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChild,
} from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { AvatarOption } from '../../data-access/avatar-options';

/** Scrollable option cards of the avatar editor tray. Only presentation. */
@Component({
  selector: 'app-hud-option-carousel',
  standalone: true,
  imports: [GenericButtonStyle, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="hud-carousel" [class.compact]="compact()">
      <button
        genericButton
        variant="quiet"
        type="button"
        class="hud-carousel-arrow"
        [title]="'courses.harbor.hud.prevOptions' | t"
        [attr.aria-label]="'courses.harbor.hud.prevOptions' | t"
        (click)="scrollCarousel(-220)"
      >
        <span aria-hidden="true">‹</span>
      </button>

      <div #cardsScroller class="hud-scroller">
        <div class="hud-cards">
          @for (opt of options(); track opt.value) {
            <button
              genericButton
              variant="quiet"
              type="button"
              class="hud-item-card"
              [class.is-selected]="selectedValue() === opt.value"
              [attr.aria-pressed]="selectedValue() === opt.value"
              (mouseenter)="optionHovered.emit(opt.value)"
              (focus)="optionHovered.emit(opt.value)"
              (click)="optionSelected.emit(opt.value)"
            >
              <span class="hud-item-label">{{ opt.key | t }}</span>
            </button>
          }
        </div>
      </div>

      <button
        genericButton
        variant="quiet"
        type="button"
        class="hud-carousel-arrow"
        [title]="'courses.harbor.hud.nextOptions' | t"
        [attr.aria-label]="'courses.harbor.hud.nextOptions' | t"
        (click)="scrollCarousel(220)"
      >
        <span aria-hidden="true">›</span>
      </button>
    </div>

    @if (announcement(); as announced) {
      <p class="hud-live" aria-live="polite">{{ announced | t }}</p>
    }
  `,
  styleUrl: './hud-option-carousel.component.css',
})
export class HudOptionCarouselComponent {
  readonly compact = input(false);
  /** Option cards to render. */
  readonly options = input.required<readonly AvatarOption[]>();

  /** Value of the selected option. */
  readonly selectedValue = input.required<string>();

  /** Announcement key for screen readers, after a pick. */
  readonly announcement = input<string | null>(null);

  /** Emits the picked option value. */
  readonly optionSelected = output<string>();

  /** Emits when an option is hovered or focused for speculative background warmup. */
  readonly optionHovered = output<string>();

  private readonly scroller = viewChild<ElementRef<HTMLDivElement>>('cardsScroller');

  protected scrollCarousel(dx: number): void {
    const el = this.scroller()?.nativeElement;
    if (!el) return;
    const reduceMotion =
      typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    el.scrollBy({ left: dx, behavior: reduceMotion ? 'auto' : 'smooth' });
  }
}
