import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { TPipe } from '../../../../../core/i18n';

/**
 * The strip of stages of the launch wizard: one pixel hexagon per stage with a dotted track
 * between them. It owns no state: the wizard says the stage and decides what a pick does.
 */
@Component({
  selector: 'app-launch-stepper',
  imports: [TPipe],
  template: `
    <nav class="wz-steps" [attr.aria-label]="'attemptLaunch.wizard.levels' | t">
      @for (level of levels(); track level) {
        <!-- ui-kit#341: wizard hex step indicator -->
        <button
          type="button"
          class="ws"
          [class.cur]="level === stage()"
          [class.done]="level < stage()"
          [class.spin]="level === spinning()"
          [attr.aria-current]="level === stage() ? 'step' : null"
          [attr.title]="'attemptLaunch.wizard.levelHint.' + level | t"
          (click)="levelPick.emit(level)"
          [attr.data-testid]="'level-' + level"
        >
          <span class="hexw" aria-hidden="true">
            <span class="hex">
              <span class="num">
                @if (level < stage()) {
                  <svg viewBox="0 0 8 8" class="star">
                    <path
                      d="M0 4h1v1H0zM1 5h1v1H1zM2 6h1v1H2zM3 5h1v1H3zM4 4h1v1H4zM5 3h1v1H5zM6 2h1v1H6zM7 1h1v1H7zM1 4h1v1H1zM2 5h1v1H2zM3 4h1v1H3zM4 3h1v1H4zM5 2h1v1H5zM6 1h1v1H6z"
                    />
                  </svg>
                } @else {
                  {{ level }}
                }
              </span>
            </span>
          </span>
          <span class="wt">
            <small class="lv">{{ 'attemptLaunch.wizard.level' | t: { n: level } }}</small>
            <span class="nm">{{ 'attemptLaunch.wizard.stages.' + level | t }}</span>
            <span class="st">
              {{ 'attemptLaunch.wizard.levelState.' + stateOf(level) | t }}
            </span>
          </span>
          @if (level < levels().length) {
            <span class="ws-seg" aria-hidden="true"><i class="ws-seg-fill"></i></span>
          }
        </button>
      }
    </nav>
  `,
  styleUrl: './launch-stepper.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LaunchStepperComponent {
  /** Stage shown by the wizard, from 1. */
  readonly stage = input.required<number>();
  /** The stages, in order. */
  readonly levels = input.required<readonly number[]>();
  /** Stage whose hexagon plays the level-up animation. */
  readonly spinning = input<number | null>(null);
  /** The student pressed the hexagon of a stage. */
  readonly levelPick = output<number>();

  protected stateOf(level: number): 'done' | 'current' | 'pending' {
    if (level < this.stage()) {
      return 'done';
    }
    return level === this.stage() ? 'current' : 'pending';
  }
}
