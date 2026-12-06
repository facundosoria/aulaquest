import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericCard, GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Sign of an unlock celebration: what unlocked, its name and the unit (or course) it belongs to.
 *
 * It is the readable half of the animation (the other half is the gold ring and the camera trip in
 * the 3D engine): the announcement never depends on the ring's colour or motion, because the text
 * is always there and its region is a live one. It is anchored over its target when the engine
 * knows the screen point (`x`/`y`) and falls back to the bottom centre when there is no 3D at all.
 * The page closes it on its own, when the student presses Escape or clicks, or with its button.
 * `prefers-reduced-motion` only turns off the mark's pulse: the sign stays.
 */
@Component({
  selector: 'app-unlock-banner',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericCard, GenericIcon, GenericIconButton, TPipe],
  template: `
    <div
      class="unlock-banner"
      [class.unlock-banner-centred]="x() === null || y() === null"
      [style.left.px]="x()"
      [style.top.px]="y()"
    >
      <generic-card padding="sm">
        <div class="unlock-card">
          <span class="unlock-mark" aria-hidden="true"></span>
          <div class="unlock-copy" role="status" aria-live="polite" aria-atomic="true">
            <p class="unlock-title">
              {{
                (kind() === 'unit' ? 'unlockCelebration.unitTitle' : 'unlockCelebration.nodeTitle')
                  | t
              }}
            </p>
            <p class="unlock-name">{{ name() }}</p>
            @if (unitName()) {
              <p class="unlock-unit">
                {{ 'unlockCelebration.inUnit' | t: { unit: unitName() ?? '' } }}
              </p>
            }
          </div>
          <button
            type="button"
            genericIconButton
            size="sm"
            class="unlock-close"
            [attr.aria-label]="'unlockCelebration.close' | t"
            (click)="closed.emit()"
          >
            <generic-icon name="close" [size]="16" />
          </button>
        </div>
      </generic-card>
    </div>
  `,
  styleUrl: './unlock-banner.component.css',
})
export class UnlockBannerComponent {
  /** What unlocked: a whole unit or one node of the open unit. */
  readonly kind = input.required<'unit' | 'node'>();
  /** Name of the unit or node, already translated by the page. */
  readonly name = input.required<string>();
  /** Unit of the node (or course of the unit) it belongs to; null when there is no name to show. */
  readonly unitName = input<string | null>(null);
  /** Screen point of the target, in canvas pixels; null falls back to the bottom centre. */
  readonly x = input<number | null>(null);
  readonly y = input<number | null>(null);

  /** The student closed the sign (button, click or key). */
  readonly closed = output<void>();
}
