import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, input } from '@angular/core';
import { GenericStreakFlame, GenericTooltip } from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Streak HUD: current streak via the institutional `generic-streak-flame`
 * and max streak as a read-only counter (HU-73, T-73.3).
 *
 * Used by the worlds screen (`worlds-page`, next to the level bar) with the student's own progress
 * from `RoadmapStore`, and by the ranking detail with the open student's progress.
 *
 * Known kit gap (T-73.3): `generic-streak-flame` prints its day unit hardcoded in Spanish
 * (`{{ days() === 1 ? 'día' : 'días' }}`), with no input to localize it. The `activeLabel` only
 * fixes the accessible name, so in English the SR hears "3 day streak" while the eye reads
 * "3 días". Until a localized-unit API (e.g. `dayUnit`/`daysUnit`) ships, the visible unit stays
 * Spanish-only. TODO(ui-kit#191): pass the translated unit once the kit exposes it.
 */
@Component({
  selector: 'app-streak',
  imports: [GenericStreakFlame, GenericTooltip, NgTemplateOutlet, TPipe],
  styleUrl: './streak.component.css',
  template: `
    <span class="streak">
      @if (showBest()) {
        <ng-container *ngTemplateOutlet="flame" />
        @if (max() > 0) {
          <!-- Labelled, or the second number reads as the same streak repeated. -->
          <generic-tooltip [text]="'roadmapShell.streakBest' | t: { n: max() }">
            <span class="streak-max tabular">
              {{ 'roadmapShell.streakBestShort' | t: { n: max() } }}
            </span>
          </generic-tooltip>
        }
      } @else if (max() > 0) {
        <!-- Not written beside the flame (a tight header): the record shows on hover instead. -->
        <generic-tooltip [text]="'roadmapShell.streakBest' | t: { n: max() }">
          <ng-container *ngTemplateOutlet="flame" />
        </generic-tooltip>
      } @else {
        <ng-container *ngTemplateOutlet="flame" />
      }
    </span>
    <ng-template #flame>
      <generic-streak-flame
        [days]="current()"
        [active]="current() > 0"
        [activeLabel]="activeFlameLabel"
        [lostLabel]="'roadmapShell.streakLost' | t"
      />
    </ng-template>
  `,
})
export class StreakComponent {
  readonly current = input(0);
  readonly max = input(0);
  /**
   * Draws the best streak next to the flame, labelled; a screen that has no use for it turns it off
   * and the record stays in the tooltip of the flame only.
   */
  readonly showBest = input(true);

  private readonly i18n = inject(I18nPort);

  /**
   * Accessible name the kit announces from its `role="status"` region (WCAG 4.1.2): translated, so
   * it does not fall back to the Spanish-only default of the kit, and carrying the best streak, so
   * a screen reader hears both numbers once. No name is repeated on the wrapper: it is a plain
   * span, and the best streak is already visible text next to the flame. Where the best streak is
   * not drawn (`showBest` off) it is not announced either.
   */
  protected readonly activeFlameLabel = (days: number): string => {
    this.i18n.lang();
    const current = this.i18n.t('roadmapShell.streak', { n: days });
    const best = this.i18n.t('roadmapShell.streakBest', { n: this.max() });
    return this.showBest() ? `${current}. ${best}` : current;
  };
}
