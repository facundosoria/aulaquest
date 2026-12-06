import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericTooltip } from '@2026-p4-fe/ui';

/**
 * Small "?" next to a title. Hovering it, focusing it with the keyboard or tapping it shows the
 * explanation; Escape dismisses it. Same look as the "?" of the fields of the challenges.
 */
@Component({
  selector: 'app-attendance-help',
  standalone: true,
  imports: [GenericTooltip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-tooltip [text]="text()" position="right">
      <!-- ui-kit#102: custom glyph button for help -->
      <button type="button" class="help" [attr.aria-label]="label()">
        <span class="glyph" aria-hidden="true">?</span>
      </button>
    </generic-tooltip>
  `,
  styles: `
    :host {
      display: inline-flex;
    }

    /* A 24px target (WCAG 2.5.8) around a 18px circle, so the "?" is easy to hit and to focus. */
    .help {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 1.5rem;
      min-height: 1.5rem;
      padding: 0;
      border: 0;
      border-radius: 50%;
      background: transparent;
      color: var(--tpi-text-secondary);
      cursor: help;
    }

    .glyph {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 1.125rem;
      height: 1.125rem;
      border: 1.5px solid currentcolor;
      border-radius: 50%;
      font-size: var(--fs-micro);
      font-weight: 700;
      line-height: 1;
    }

    .help:hover {
      color: var(--tpi-primary);
    }

    .help:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
      color: var(--tpi-primary);
    }
  `,
})
export class AttendanceHelpComponent {
  /** What the "?" explains. */
  readonly text = input.required<string>();
  /** Accessible name of the button, for example "Ayuda sobre la tabla". */
  readonly label = input.required<string>();
}
