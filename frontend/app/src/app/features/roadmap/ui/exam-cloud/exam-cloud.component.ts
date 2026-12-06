import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Storm cloud drawn above an exam node. The UI kit has no weather icon, so this feature-specific
 * mark composes plain SVG instead of borrowing an unrelated icon: it never depends on colour or on
 * an emoji, and its accessible name is supplied by the caller.
 */
@Component({
  selector: 'app-exam-cloud',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg viewBox="0 0 32 24" role="img" aria-hidden="true" focusable="false">
      <path
        class="cloud"
        d="M8 15a4 4 0 0 1-.4-8A6 6 0 0 1 19 5.5 4.5 4.5 0 0 1 25 10a3.5 3.5 0 0 1-.4 7H8Z"
      />
      <path class="bolt" d="M15 12.5 11.5 18h3l-1.5 4.5 5-6.5h-3l1.5-3.5Z" />
    </svg>
  `,
  styles: `
    :host {
      display: inline-grid;
      place-items: center;
      width: 1.55rem;
      height: 1.2rem;
      color: var(--tpi-text);
    }

    svg {
      width: 100%;
      height: 100%;
      overflow: visible;
    }

    .cloud {
      fill: color-mix(in srgb, var(--tpi-text) 22%, var(--tpi-surface));
      stroke: currentColor;
      stroke-width: 1.2;
      stroke-linejoin: round;
    }

    .bolt {
      fill: var(--tpi-warning);
      stroke: currentColor;
      stroke-width: 0.8;
      stroke-linejoin: round;
    }
  `,
})
export class ExamCloudComponent {}
