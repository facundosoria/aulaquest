import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericIcon, GenericPopover, GenericProgress } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import type { StudentLevel } from '../../data-access/roadmap/roadmap.models';

/**
 * Student's level HUD (HU-38): level, XP within the current level and a compact progress bar.
 * A popover explains how much XP is missing for the next level. Purely
 * presentational and panel-less, so it sits inside the host page's own HUD bar — the level is
 * resolved by the backend and arrives ready; nothing is computed from nodes or XP here.
 * While `level` is empty it still shows the total XP when the host provides it, so the student
 * never loses all XP feedback if the level endpoint is unavailable.
 */
@Component({
  selector: 'app-level-hud',
  imports: [GenericIcon, GenericPopover, GenericProgress, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (view(); as v) {
      <div class="level-hud">
        <div class="level-hud-summary">
          <generic-popover
            [triggerLabel]="'levelHud.details' | t: { level: v.level }"
            placement="bottom"
            alignment="center"
            [width]="260"
          >
            <span popoverTrigger class="level-hud-level">
              {{ 'levelHud.level' | t }} {{ v.level }}
              <generic-icon name="chevron" [size]="12" />
            </span>
            <div class="level-hud-details">
              <p class="level-hud-detail-level">{{ 'levelHud.level' | t }} {{ v.level }}</p>
              @if (v.isMax) {
                <p class="level-hud-remaining">{{ 'levelHud.max' | t }}</p>
              } @else {
                <p class="level-hud-remaining">{{ v.remaining }} {{ 'levelHud.xp' | t }}</p>
                <p>{{ 'levelHud.towardLevel' | t: { next: v.level + 1 } }}</p>
              }
            </div>
          </generic-popover>
          <span class="level-hud-amount">
            @if (v.isMax) {
              <strong>{{ v.total }}</strong>
            } @else {
              <strong>{{ v.earned }}</strong>
              / {{ v.required }}
            }
            {{ 'levelHud.xp' | t }}
          </span>
        </div>
        <generic-progress
          class="level-hud-bar"
          [label]="'levelHud.progressLabel' | t"
          [valueText]="v.hint"
          [value]="v.value"
          [max]="v.max"
          tone="gold"
          size="sm"
        />
      </div>
    } @else if (fallbackXp(); as xp) {
      <span class="level-hud-fallback">
        <span class="level-hud-fallback-label">{{ 'levelHud.xpTotal' | t }}</span>
        <span class="level-hud-fallback-value">{{ xp }}</span>
      </span>
    }
  `,
  styleUrl: './level-hud.component.css',
})
export class LevelHudComponent {
  readonly level = input<StudentLevel | null | undefined>();
  readonly xpTotal = input<number | null>(null);

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  protected readonly fallbackXp = computed(() => {
    const total = this.xpTotal();
    if (total === null) return null;
    this.i18n.lang(); // re-format when the language changes
    return this.regionalFormat.number(total);
  });

  protected readonly view = computed(() => {
    const lv = this.level();
    this.i18n.lang(); // re-translate the hint when the language changes
    if (!lv) return null;
    if (lv.nextLevelXp === null || lv.xpToNextLevel === null) {
      return {
        level: lv.level,
        total: this.regionalFormat.number(lv.totalXp),
        earned: '',
        required: '',
        isMax: true,
        remaining: '',
        value: 1,
        max: 1,
        hint: this.i18n.t('levelHud.max'),
      };
    }
    const missing = lv.xpToNextLevel;
    return {
      level: lv.level,
      total: this.regionalFormat.number(lv.totalXp),
      earned: this.regionalFormat.number(lv.totalXp - lv.currentLevelXp),
      required: this.regionalFormat.number(lv.nextLevelXp - lv.currentLevelXp),
      isMax: false,
      remaining: this.regionalFormat.number(missing),
      value: lv.totalXp - lv.currentLevelXp,
      max: lv.nextLevelXp - lv.currentLevelXp,
      hint: this.i18n.t(missing === 1 ? 'levelHud.missingOne' : 'levelHud.missing', {
        xp: this.regionalFormat.number(missing),
        next: lv.level + 1,
      }),
    };
  });
}
