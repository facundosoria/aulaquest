import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Degrees between two emotes on the rim, and how many fit on each side of the chosen one. */
const STEP_DEGREES = 20;
const VISIBLE_SIDE = 3;
/** A wheel gesture fires many events: one notch per this long. */
const SPIN_GAP_MS = 140;

export interface EmoteOption {
  value: string;
  label: string;
}

/**
 * The emotes of the student's own character: a big dial half out of the left edge of the scene,
 * so the character stands clear of it. It turns with its arrows, the mouse wheel or the keyboard,
 * and only the stretch of rim inside the screen can be reached.
 */
@Component({
  selector: 'app-ranking-emote-dial',
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './ranking-emote-dial.component.html',
  styleUrls: ['../scene-palette.css', './ranking-emote-dial.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingEmoteDialComponent {
  readonly emotes = input.required<readonly EmoteOption[]>();
  readonly chosen = output<string>();

  private readonly active = signal(0);
  private lastSpin = 0;
  /** Never wraps, so the disc always turns the short way. */
  protected readonly discAngle = signal(0);

  protected readonly slots = computed(() => {
    const total = this.emotes().length;
    return this.emotes().map((emote, index) => {
      // The shortest way round, so the rim has no seam between the last emote and the first.
      const offset = ((index - this.active() + total + total / 2) % total) - total / 2;
      return {
        ...emote,
        index,
        angle: offset * STEP_DEGREES,
        x: Math.cos((offset * STEP_DEGREES * Math.PI) / 180),
        offset,
        current: offset === 0,
        visible: Math.abs(offset) <= VISIBLE_SIDE,
      };
    });
  });

  protected turn(direction: -1 | 1): void {
    const total = this.emotes().length;
    this.active.update(active => (active + direction + total) % total);
    this.discAngle.update(angle => angle - direction * STEP_DEGREES);
    this.chosen.emit(this.emotes()[this.active()].value);
  }

  protected spin(event: WheelEvent): void {
    event.preventDefault();
    const now = event.timeStamp;
    if (!event.deltaY || now - this.lastSpin < SPIN_GAP_MS) return;
    this.lastSpin = now;
    this.turn(event.deltaY > 0 ? 1 : -1);
  }

  protected pick(index: number, value: string): void {
    const offset = this.slots()[index].angle;
    this.discAngle.update(angle => angle - offset);
    this.active.set(index);
    this.chosen.emit(value);
  }
}
