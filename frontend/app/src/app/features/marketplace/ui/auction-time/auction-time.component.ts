import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge, GenericProgress } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  AuctionStage,
  AuctionStageInfo,
  STAGE_BADGES,
  StageClock,
  auctionStage,
} from '../../data-access/auction-stage';
import { CountdownComponent } from '../countdown/countdown.component';

const PROGRESS_TONES: Record<AuctionStage, 'success' | 'gold' | 'danger' | 'primary'> = {
  green: 'success',
  yellow: 'gold',
  red: 'danger',
  bordo: 'danger',
  closed: 'primary',
};

/**
 * Closing time of an auction or a goal: the "ends in" label with its boxed countdown and a bar with the share
 * of the auction time already gone, both tinted by the stage of the auction. `strip` is the short
 * block of the cards; `clock` is the big one of the detail, whose projected content (when it
 * opened and closes) goes under the bar. A closed one says so instead of counting down. With
 * `showStage` the stage is also named by a badge: at the end of the strip, under the bar of the clock.
 * The texts that name the thing (what ended, the bar's label, the stages) default to the auction's.
 */
@Component({
  selector: 'app-auction-time',
  imports: [CountdownComponent, GenericBadge, GenericProgress, NgTemplateOutlet, TPipe],
  host: { '[attr.data-stage]': 'info().stage', '[attr.data-variant]': 'variant()' },
  template: `
    <div class="time">
      <div class="row" [class.has-stage]="showStage() && variant() === 'strip'">
        <span class="term">
          {{
            (closed()
              ? 'marketplace.studentAuctions.statusLabel'
              : 'marketplace.studentAuctions.closesLabel'
            ) | t
          }}
        </span>
        @if (closed()) {
          <strong class="ended">{{ endedKey() | t }}</strong>
        } @else {
          <app-countdown
            [end]="auction().endsAt ?? ''"
            [now]="now()"
            [size]="variant() === 'clock' ? 'lg' : 'md'"
          />
        }
        @if (showStage() && variant() === 'strip') {
          <ng-container [ngTemplateOutlet]="stageBadge" />
        }
      </div>
      @if (!closed()) {
        <generic-progress
          class="elapsed"
          size="sm"
          [tone]="tone()"
          [value]="info().pct"
          [max]="100"
          [ariaLabel]="elapsedKey() | t: { pct: info().pct }"
        />
      }
      @if (showStage() && variant() === 'clock') {
        <ng-container [ngTemplateOutlet]="stageBadge" />
      }
      <ng-content />
    </div>

    <ng-template #stageBadge>
      <generic-badge
        class="stage"
        size="sm"
        [tone]="badge().tone"
        [appearance]="badge().appearance"
      >
        {{ stageKeyPrefix() + info().stage | t }}
      </generic-badge>
    </ng-template>
  `,
  styleUrl: './auction-time.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionTimeComponent {
  /** What has the closing time: an auction, a goal... */
  readonly auction = input.required<StageClock>();
  /** Current instant in epoch milliseconds. */
  readonly now = input.required<number>();
  readonly variant = input<'strip' | 'clock'>('strip');
  readonly showStage = input(false);
  /** Key of what a closed one says in place of the countdown. */
  readonly endedKey = input('marketplace.studentAuctions.ended');
  /** Key of the label of the bar of elapsed time; it takes `pct`. */
  readonly elapsedKey = input('marketplace.studentAuctions.elapsedAria');
  /** Start of the keys that name the stages, which the stage completes. */
  readonly stageKeyPrefix = input('marketplace.studentAuctions.stages.');

  protected readonly info = computed((): AuctionStageInfo =>
    auctionStage(this.auction(), this.now()),
  );
  protected readonly badge = computed(() => STAGE_BADGES[this.info().stage]);
  protected readonly closed = computed(() => this.info().stage === 'closed');
  protected readonly tone = computed(() => PROGRESS_TONES[this.info().stage]);
}
