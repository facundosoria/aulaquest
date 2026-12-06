import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { AttendanceStatusColor } from '../../../data-access/attendance/attendance.models';

interface ChipColors {
  background: string;
  text: string;
}

/**
 * Each color of a status is drawn with its own fixed colors, so a chip always looks like the
 * color the professor picked, whatever the theme. The letter is always shown, so the color is
 * never the only cue.
 */
const CHIP_COLORS: Record<AttendanceStatusColor, ChipColors> = {
  GREEN: { background: '#15803d', text: '#ffffff' },
  RED: { background: '#b91c1c', text: '#ffffff' },
  AMBER: { background: '#facc15', text: '#1f1f1f' },
  ORANGE: { background: '#c2410c', text: '#ffffff' },
  BLUE: { background: '#1d4ed8', text: '#ffffff' },
  VIOLET: { background: '#7e22ce', text: '#ffffff' },
  GRAY: { background: '#4b5563', text: '#ffffff' },
};

/** Status of an attendance list: its color, its letter and, optionally, its name. */
@Component({
  selector: 'app-attendance-status-chip',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span
      class="chip"
      [class.with-name]="!!name()"
      [style.background]="colors().background"
      [style.color]="colors().text"
    >
      <span class="letter">{{ letter() }}</span>
      @if (name()) {
        <span class="name">{{ name() }}</span>
      }
    </span>
  `,
  styles: `
    :host {
      display: inline-flex;
    }

    .chip {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 0.35rem;
      min-width: 1.75rem;
      height: 1.75rem;
      padding-inline: 0.4rem;
      border-radius: var(--radius-control, 0.375rem);
      font-size: 0.8125rem;
      line-height: 1;
      white-space: nowrap;
    }

    .chip.with-name {
      padding-inline: 0.6rem;
    }

    .letter {
      font-weight: 700;
    }

    .name {
      font-weight: 500;
    }
  `,
})
export class AttendanceStatusChipComponent {
  readonly letter = input.required<string>();
  readonly color = input.required<AttendanceStatusColor>();
  /** Shown next to the letter when set. */
  readonly name = input<string>('');

  protected readonly colors = computed<ChipColors>(() => CHIP_COLORS[this.color()]);
}
