import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericAvatar, GenericBadge, GenericCard, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RankingOwnCharacterComponent } from '../../../../ranking/ui/ranking-own-character/ranking-own-character.component';

import type { Wellbeing } from '../../data-access/wellbeing.models';
import {
  formatNumber,
  formatSignedNumber,
  localeOf,
  nextStateMessage,
  relativeTime,
  scorePercent,
  stateView,
} from '../../data-access/wellbeing.view';

/** Hero of the wellbeing screen: score, state, score scale and weekly summary. */
@Component({
  selector: 'app-wellbeing-hero',
  host: { '[class.compact]': 'compact()' },
  standalone: true,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericCard,
    GenericTitle,
    RankingOwnCharacterComponent,
    TPipe,
  ],
  template: `
    <generic-card padding="none" [fill]="compact()">
      <div class="hero">
        <section class="hero__score" aria-live="polite">
          <p class="eyebrow">{{ 'wellbeing.summary.label' | t }}</p>
          <generic-title [level]="2">{{ 'wellbeing.summary.heading' | t }}</generic-title>

          <div class="score-row">
            <span class="score">{{ scoreLabel() }}</span>
            <span class="out-of">{{ 'wellbeing.summary.outOf' | t }}</span>
            @if (scoreDelta(); as delta) {
              <generic-badge [tone]="delta.tone" appearance="soft" size="sm">
                {{ 'wellbeing.summary.weeklyDelta' | t: delta.params }}
              </generic-badge>
            }
          </div>

          <div class="band" aria-hidden="true">
            <div class="band__track">
              <span class="band__marker" [style.left.%]="scorePosition()"></span>
            </div>
            <div class="band__labels">
              <span>{{ 'wellbeing.band.risk' | t }}</span>
              <span>{{ 'wellbeing.band.stable' | t }}</span>
              <span>{{ 'wellbeing.band.healthy' | t }}</span>
            </div>
          </div>

          @if (nextMessageKey(); as key) {
            <p class="next">{{ key | t: nextMessageParams() }}</p>
          }
        </section>

        <div class="hero__figure">
          @if (customPet()) {
            <ng-content select="[wellbeingPet]" />
          } @else {
            <div class="hero__avatar" role="img" [attr.aria-label]="'wellbeing.avatar.alt' | t">
              @defer (on viewport) {
                <app-ranking-own-character [height]="170">
                  <generic-avatar [src]="avatarUrl() ?? undefined" [name]="userName()" size="md" />
                </app-ranking-own-character>
              } @placeholder {
                <generic-avatar [src]="avatarUrl() ?? undefined" [name]="userName()" size="md" />
              }
            </div>
          }
          @if (stateBadge(); as state) {
            <generic-badge [tone]="state.tone" appearance="soft" size="md">
              {{ state.descriptorKey | t }}
            </generic-badge>
          }
        </div>

        @if (!compact()) {
          <aside class="hero__weekly">
            <p class="eyebrow">{{ 'wellbeing.weekly.title' | t }}</p>

            @if (hasWeekly()) {
              <dl class="weekly-grid">
                @if (weeklyXp(); as xp) {
                  <div class="stat">
                    <dt>{{ 'wellbeing.weekly.xp' | t }}</dt>
                    <dd>{{ xp }}</dd>
                  </div>
                }
                @if (weeklyActivities(); as activities) {
                  <div class="stat">
                    <dt>{{ 'wellbeing.weekly.activities' | t }}</dt>
                    <dd>{{ activities }}</dd>
                  </div>
                }
                <div class="stat">
                  <dt>{{ 'wellbeing.weekly.attendance' | t }}</dt>
                  @if (weeklyAttendance(); as attendance) {
                    <dd>{{ attendance }}</dd>
                  } @else {
                    <dd class="stat__empty" [title]="'wellbeing.weekly.noAttendance' | t">—</dd>
                  }
                </div>
              </dl>
            } @else {
              <p class="weekly-empty">{{ 'wellbeing.weekly.empty' | t }}</p>
            }

            @if (updatedLabel(); as updated) {
              <p class="updated">
                <span class="updated__dot" aria-hidden="true"></span>
                {{ 'wellbeing.updated' | t: { time: updated } }}
              </p>
            }
          </aside>
        }
      </div>
    </generic-card>
  `,
  styles: `
    :host {
      display: block;
    }

    .hero {
      display: grid;
      grid-template-columns: minmax(0, 1.32fr) 15rem minmax(0, 1fr);
      align-items: center;
      gap: 1.5rem;
      padding: 1.5rem;
      border-radius: var(--radius-card, 1rem);
      background: linear-gradient(
        135deg,
        color-mix(in srgb, var(--tpi-primary) 9%, var(--tpi-surface)),
        var(--tpi-surface) 55%
      );
    }

    .eyebrow {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.7rem;
      font-weight: 700;
      letter-spacing: 0.12em;
      text-transform: uppercase;
    }

    .hero__score {
      display: grid;
      gap: 0.55rem;
      min-width: 0;
    }

    .hero__score generic-title {
      display: block;
      margin: 0;
    }

    .score-row {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 0.6rem;
      margin-top: 0.15rem;
    }

    .score {
      font-family: var(--font-display, var(--font-ui));
      font-size: clamp(3.4rem, 7vw, 5.5rem);
      font-weight: 800;
      line-height: 0.9;
      color: var(--tpi-text);
    }

    .out-of {
      color: var(--tpi-text-secondary);
      font-size: 0.95rem;
      font-weight: 600;
    }

    .band {
      display: grid;
      gap: 0.4rem;
      margin-top: 0.35rem;
    }

    .band__track {
      position: relative;
      height: 0.45rem;
      border-radius: 999px;
      background: linear-gradient(90deg, var(--tpi-danger), var(--tpi-warning), var(--tpi-success));
    }

    .band__marker {
      position: absolute;
      top: 50%;
      width: 0.35rem;
      height: 1.1rem;
      border-radius: 999px;
      background: var(--tpi-text);
      box-shadow: 0 0 0 3px var(--tpi-surface);
      transform: translate(-50%, -50%);
    }

    .band__labels {
      display: flex;
      justify-content: space-between;
      gap: 0.5rem;
      color: var(--tpi-text-secondary);
      font-size: 0.68rem;
      font-weight: 700;
      letter-spacing: 0.04em;
      text-transform: uppercase;
    }

    .next {
      margin: 0.25rem 0 0;
      color: var(--tpi-text);
      font-size: 0.9rem;
      font-weight: 600;
    }

    .hero__figure {
      display: grid;
      justify-items: center;
      gap: 0.65rem;
    }

    .hero__avatar {
      display: grid;
      place-items: center;
      width: 15rem;
      max-width: 100%;
    }

    .hero__weekly {
      display: grid;
      gap: 0.6rem;
      align-self: stretch;
      align-content: center;
      padding-left: 1.5rem;
      border-left: 1px solid var(--tpi-border);
      min-width: 0;
    }

    .weekly-grid {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 0.75rem;
      margin: 0;
    }

    .stat {
      min-width: 0;
    }

    .stat dt {
      color: var(--tpi-text-secondary);
      font-size: 0.68rem;
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
    }

    .stat dd {
      margin: 0.1rem 0 0;
      color: var(--tpi-text);
      font-size: 1.35rem;
      font-weight: 800;
      line-height: 1.1;
    }

    .stat__empty {
      color: var(--tpi-text-secondary);
    }

    .weekly-empty {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.85rem;
    }

    .updated {
      display: flex;
      align-items: center;
      gap: 0.4rem;
      margin: 0.35rem 0 0;
      color: var(--tpi-text-secondary);
      font-size: 0.75rem;
    }

    .updated__dot {
      width: 0.45rem;
      height: 0.45rem;
      border-radius: 999px;
      background: var(--tpi-success);
    }

    @media (width <= 70rem) {
      .hero {
        grid-template-columns: minmax(0, 1fr) auto;
      }

      .hero__weekly {
        grid-column: 1 / -1;
        padding-left: 0;
        padding-top: 1rem;
        border-top: 1px solid var(--tpi-border);
        border-left: 0;
      }
    }

    @media (width <= 42rem) {
      .hero {
        grid-template-columns: minmax(0, 1fr);
        padding: 1.15rem;
      }

      .hero__figure {
        order: -1;
      }

      .hero__figure generic-badge {
        justify-self: start;
      }

      .weekly-grid {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }
    /* The game menu keeps the same score/state semantics at a compact size. */
    :host(.compact) .hero {
      grid-template-columns: minmax(0, 1fr) 6rem;
      gap: var(--space-3);
      padding: var(--space-3);
      height: 100%;
      box-sizing: border-box;
      align-content: space-evenly;
    }
    :host(.compact) {
      height: 100%;
    }
    :host(.compact) generic-card {
      height: 100%;
    }
    :host(.compact) .score {
      font-size: var(--fs-h1);
    }
    :host(.compact) .hero__figure {
      order: initial;
      gap: var(--space-1);
    }
    :host(.compact) .next {
      font-size: var(--fs-small);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WellbeingHeroComponent {
  readonly compact = input(false);
  readonly customPet = input(false);
  readonly data = input.required<Wellbeing>();
  readonly avatarUrl = input<string | null>(null);
  readonly userName = input('');

  private readonly i18n = inject(I18nPort);

  readonly locale = computed(() => localeOf(this.i18n.lang()));
  readonly stateBadge = computed(() => stateView(this.data().state));
  readonly scoreLabel = computed(() => this.data().score ?? '—');
  readonly scorePosition = computed(() => scorePercent(this.data().score ?? 0));
  readonly weekly = computed(() => this.data().weeklySummary);
  readonly hasWeekly = computed(() => {
    const weekly = this.weekly();
    return (
      !!weekly &&
      (weekly.xpEarned !== null || weekly.activities !== null || weekly.attendance !== null)
    );
  });
  readonly weeklyXp = computed(() => {
    const xp = this.weekly()?.xpEarned ?? null;
    if (xp === null) {
      return null;
    }
    const formatted = formatNumber(xp, this.locale());
    return xp > 0 ? `+${formatted}` : formatted;
  });
  readonly weeklyActivities = computed(() => {
    const activities = this.weekly()?.activities ?? null;
    return activities === null ? null : formatNumber(activities, this.locale());
  });
  readonly weeklyAttendance = computed(() => {
    const attendance = this.weekly()?.attendance ?? null;
    return attendance === null ? null : `${formatNumber(attendance.percentage, this.locale(), 1)}%`;
  });
  readonly scoreDelta = computed(() => {
    const variation = this.weekly()?.scoreVariation ?? null;
    if (variation === null) {
      return null;
    }
    return {
      tone: variation >= 0 ? ('success' as const) : ('danger' as const),
      params: { points: formatSignedNumber(variation, this.locale()) },
    };
  });
  private readonly nextMessage = computed(() =>
    nextStateMessage(this.data().state, this.data().pointsToNextState),
  );
  readonly nextMessageKey = computed(() => this.nextMessage()?.key ?? null);
  readonly nextMessageParams = computed(() => this.nextMessage()?.params ?? {});
  readonly updatedLabel = computed(() => relativeTime(this.data().calculatedAt, this.locale()));
}
