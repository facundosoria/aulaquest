import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericIcon, GenericItemIcon, GenericTooltip } from '@2026-p4-fe/ui';

import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  cohortDisplayName,
  readCohortSettings,
} from '../../../courses/data-access/cohort-settings.models';
import { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import {
  catalogManageEligibility,
  formatCohortPeriod,
} from '../../data-access/catalog-manage-eligibility';
import {
  CohortCatalogSummaryState,
  lastUpdatedLabel,
} from '../../data-access/catalog-summary.models';
import { cohortTimeline } from '../../data-access/cohort-timeline';
import {
  STATUS_CONFIGS,
  StatusConfig,
} from '../../../courses/ui/cohort-card/cohort-card.component';

/** Status badge presentation without icon (tone and label), matching the vitrina badge style. */
export type VitrinaStatusConfig = Omit<StatusConfig, 'icon'>;

/**
 * Presentational card of the professor's "Vitrinas" screen: one cohort with
 * its status, offers summary as the key figure, a meta line (period, course
 * progress, role, last update) and the action that leads to its catalog
 * (read-only cohorts view it, they do not manage it). The whole card is one
 * link: the title link stretches over it and the action label describes it.
 * The cards view takes the look of the kit course card of /courses (tinted with the course color,
 * no border, hover glow). The `list` view lays the same content out as a compact row. Framed with
 * the kit's `tpi-card tpi-studs` classes.
 */
@Component({
  selector: 'app-vitrina-card',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericBadge,
    GenericIcon,
    GenericItemIcon,
    GenericTooltip,
    TPipe,
    VisionColorPipe,
  ],
  template: `
    <!-- The key figure, shared by both layouts. Always rendered, empty while the summary loads, so
         the blocks below never move. -->
    <ng-template #stock>
      <p class="vit-stock">
        @if (summary(); as figures) {
          @if (hasOffers()) {
            <span class="vit-figure">
              <b>{{ figures.activeOffers }}</b>
              {{
                (figures.activeOffers === 1
                  ? 'marketplace.misc.vitrina.activeOfferOne'
                  : 'marketplace.misc.vitrina.activeOfferMany'
                ) | t
              }}
            </span>
            @if (figures.inactiveOffers > 0) {
              <span class="vit-paused">
                <b>{{ figures.inactiveOffers }}</b>
                {{
                  (figures.inactiveOffers === 1
                    ? 'marketplace.misc.vitrina.pausedOne'
                    : 'marketplace.misc.vitrina.pausedMany'
                  ) | t
                }}
              </span>
            }
          } @else {
            <span class="vit-figure">
              {{
                (enterMode()
                  ? 'marketplace.misc.vitrina.noOffersStudent'
                  : 'marketplace.misc.vitrina.noOffers'
                ) | t
              }}
            </span>
          }
        } @else if (summary() === null) {
          <span aria-hidden="true">—</span>
          <span class="tpi-sr-only">
            {{ 'marketplace.misc.vitrina.summaryUnavailable' | t }}
          </span>
        }
      </p>
    </ng-template>

    <!-- The way into the catalog, shared by both layouts. In enter mode it is the card's real link,
         stretched across it; otherwise the title link stretches and this label describes it. -->
    <ng-template #action>
      @if (enterMode()) {
        <a
          class="vit-action vit-stretched"
          [id]="actionId()"
          [routerLink]="marketLink()"
          [attr.aria-label]="enterAriaLabel()"
        >
          {{ actionLabel() | t }}
          <generic-icon name="arrow-right" [size]="16" />
        </a>
      } @else {
        <span class="vit-action" [id]="actionId()">
          {{ actionLabel() | t }}
          <generic-icon name="arrow-right" [size]="16" />
        </span>
      }
    </ng-template>

    <!-- Student coin balance of this course; shown only in enter mode once provided. -->
    <ng-template #wallet>
      @if (enterMode() && balance() !== undefined) {
        <p class="vit-wallet">
          <generic-item-icon kind="coin" [size]="18" aria-hidden="true" />
          @if (balanceLabel(); as label) {
            <span>
              <span class="tpi-num">{{ label.amount }}</span>
              {{ label.unit }}
            </span>
          } @else {
            <span aria-hidden="true">—</span>
            <span class="tpi-sr-only">
              {{ 'marketplace.misc.vitrina.shop.balanceUnavailable' | t }}
            </span>
          }
        </p>
      }
    </ng-template>

    @if (view() === 'list') {
      <article class="vit-card tpi-card tpi-studs is-list" [attr.aria-labelledby]="titleId()">
        <div class="vit-head">
          <h2 class="vit-name" [id]="titleId()">
            <!-- The name is clamped to two lines; the tooltip gives the rest only when it is cut. -->
            <generic-tooltip [text]="displayName()" [disabled]="!isClamped()">
              @if (enterMode()) {
                <span #titleLink class="vit-title-text">{{ displayName() }}</span>
              } @else {
                <!-- Stretched over the whole card: its only link, described by the action label. -->
                <a #titleLink [routerLink]="marketLink()" [attr.aria-describedby]="actionId()">
                  {{ displayName() }}
                </a>
              }
            </generic-tooltip>
          </h2>
          <div class="vit-tags">
            <generic-badge
              size="sm"
              [tone]="cohort().status === 'ACTIVE' ? 'success' : 'neutral'"
              [appearance]="cohort().status === 'ACTIVE' ? 'soft' : 'outline'"
            >
              {{ statusLabel() }}
            </generic-badge>
            @if (!enterMode() && !canManage()) {
              <generic-badge size="sm" tone="neutral" appearance="outline">
                <span class="vit-lock">
                  <generic-icon name="lock" [size]="14" />
                  {{ 'marketplace.misc.vitrina.readOnly' | t }}
                </span>
              </generic-badge>
            }
          </div>
        </div>

        <div class="vit-stock-slot">
          <ng-container [ngTemplateOutlet]="stock" />
          <ng-container [ngTemplateOutlet]="wallet" />
        </div>

        <p class="vit-meta">
          <generic-icon name="calendar" [size]="14" />
          <span class="vit-period">{{ period() }}</span>
          @if (progressText(); as progress) {
            <span class="vit-progress-text">{{ progress }}</span>
          }
          @if (roleLabel(); as role) {
            <span class="vit-role">{{ role }}</span>
          }
          @if (updatedLabel(); as updated) {
            <span class="vit-updated">{{ updated }}</span>
          }
        </p>

        <div class="vit-cta">
          <ng-container [ngTemplateOutlet]="action" />
        </div>
      </article>
    } @else {
      <!-- The look of the kit course card on /courses: tinted with the course color, no border.
           The action sits at the bottom as a text link, the same as in the list layout. -->
      <article
        class="vit-card tpi-card tpi-studs is-cards"
        [style.--cohort-color]="color() | visionColor"
        [attr.aria-labelledby]="titleId()"
      >
        <header class="vit-head">
          <h2 class="vit-name" [id]="titleId()">
            <!-- The name is clamped to two lines; the tooltip gives the rest only when it is cut. -->
            <generic-tooltip [text]="displayName()" [disabled]="!isClamped()">
              @if (enterMode()) {
                <span #titleLink class="vit-title-text">{{ displayName() }}</span>
              } @else {
                <!-- Stretched over the whole card: its only link, described by the action label. -->
                <a #titleLink [routerLink]="marketLink()" [attr.aria-describedby]="actionId()">
                  {{ displayName() }}
                </a>
              }
            </generic-tooltip>
          </h2>
          <div class="vit-tags">
            <generic-badge
              size="sm"
              [tone]="statusInfo().tone"
              [appearance]="statusInfo().tone === 'neutral' ? 'outline' : 'soft'"
            >
              {{ statusInfo().label | t }}
            </generic-badge>
            @if (!enterMode() && !canManage()) {
              <generic-badge size="sm" tone="neutral" appearance="outline">
                <span class="vit-lock">
                  <generic-icon name="lock" [size]="14" />
                  {{ 'marketplace.misc.vitrina.readOnly' | t }}
                </span>
              </generic-badge>
            }
          </div>
        </header>

        <div class="vit-body">
          <ng-container [ngTemplateOutlet]="stock" />
          <ng-container [ngTemplateOutlet]="wallet" />

          <div class="vit-meta">
            <p class="vit-line">
              <generic-icon class="vit-line-icon" name="calendar" [size]="14" />
              <span class="vit-period">{{ period() }}</span>
            </p>
            @if (progressText(); as progress) {
              <p class="vit-line">
                <span class="vit-progress-text">{{ progress }}</span>
              </p>
            }
            @if (roleLabel() || updatedLabel()) {
              <p class="vit-line">
                @if (roleLabel(); as role) {
                  <span class="vit-role">{{ role }}</span>
                }
                @if (updatedLabel(); as updated) {
                  <span class="vit-updated">{{ updated }}</span>
                }
              </p>
            }
          </div>
        </div>

        <footer class="vit-foot">
          <ng-container [ngTemplateOutlet]="action" />
        </footer>
      </article>
    }
  `,
  styleUrl: './vitrina-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class VitrinaCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly cohort = input.required<CourseCohortItem>();

  /** Catalog figures: hidden while `undefined` (loading), a dash when `null` (unavailable). */
  readonly summary = input<CohortCatalogSummaryState>(undefined);

  /** Student's coins in this course (enter mode): hidden while `undefined`, a dash when `null`. */
  readonly balance = input<number | null | undefined>(undefined);

  readonly view = input<'cards' | 'list'>('cards');
  readonly enterMode = input(false);

  /** The title link of the layout in view; it is absent until that layout is rendered. */
  private readonly titleLink = viewChild<ElementRef<HTMLElement>>('titleLink');

  /** Whether the two-line clamp cuts the name, measured after every resize or rename of the title. */
  readonly isClamped = signal(false);

  readonly titleId = computed(() => `vitrina-title-${this.cohort().id}`);
  readonly actionId = computed(() => `vitrina-action-${this.cohort().id}`);
  readonly displayName = computed(() => cohortDisplayName(this.cohort()));
  readonly marketLink = computed(() => ['/courses', this.cohort().id, 'market']);

  /** The course color, read exactly as the course card of /courses does. */
  readonly color = computed(() => readCohortSettings(this.cohort().settings).color);

  /** The status badge of the course card of /courses (tone and label, rendered without icon). */
  readonly statusInfo = computed<VitrinaStatusConfig>(
    () => STATUS_CONFIGS[this.cohort().status] ?? STATUS_CONFIGS.DRAFT,
  );
  readonly statusLabel = computed(() => {
    this.i18n.lang();
    const status = this.cohort().status;
    return this.i18n.t(
      `marketplace.misc.vitrina.status.${status in { ACTIVE: 1, DRAFT: 1, ARCHIVED: 1 } ? status : 'DRAFT'}`,
    );
  });
  readonly roleLabel = computed(() => {
    this.i18n.lang();
    if (this.enterMode()) return '';
    const key = `marketplace.misc.vitrina.role.${this.cohort().professorRole}`;
    return this.i18n.has(key) ? this.i18n.t(key) : '';
  });
  readonly period = computed(() =>
    formatCohortPeriod(this.cohort().startDate, this.cohort().endDate, this.format).replace(
      ' — ',
      ' – ',
    ),
  );

  readonly hasOffers = computed(() => {
    const figures = this.summary();
    return !!figures && figures.activeOffers + figures.inactiveOffers > 0;
  });

  /** Known to be empty: the summary arrived and holds no offers. */
  readonly isEmpty = computed(() => !!this.summary() && !this.hasOffers());

  readonly updatedLabel = computed(() => {
    this.i18n.lang();
    return lastUpdatedLabel(this.i18n, this.format, this.summary()?.lastUpdatedAt ?? null);
  });

  readonly canManage = computed(() => catalogManageEligibility(this.cohort()).canManage);

  /** One action style for every card; only its words change. */
  readonly actionLabel = computed(() => {
    if (this.enterMode()) {
      return 'marketplace.misc.vitrina.shop.enter';
    }
    if (!this.canManage()) {
      return 'marketplace.misc.vitrina.view';
    }
    return this.isEmpty() ? 'marketplace.misc.vitrina.build' : 'marketplace.misc.vitrina.manage';
  });

  /** Accessible name of the student CTA: starts with its visible label and names the course. */
  readonly enterAriaLabel = computed(() => {
    this.i18n.lang();
    const action = this.i18n.t(this.actionLabel());
    const course = this.i18n.t('marketplace.misc.vitrina.shop.ofCourse', {
      name: this.displayName(),
    });
    return `${action} ${course}`;
  });

  /** Formatted coin balance and singular/plural unit for enter mode, or `null` when unavailable. */
  readonly balanceLabel = computed(() => {
    this.i18n.lang();
    const coins = this.balance();
    return typeof coins === 'number'
      ? {
          amount: this.format.number(coins),
          unit: this.i18n.t(
            `marketplace.misc.vitrina.shop.${coins === 1 ? 'coinOne' : 'coinMany'}`,
          ),
        }
      : null;
  });

  /**
   * How far the course has run. Status leads over the dates: a draft has not
   * started and an archived cohort is over, even if its dates say otherwise.
   */
  readonly progressText = computed<string | null>(() => {
    this.i18n.lang();
    const { status, startDate, endDate } = this.cohort();
    const finished = this.i18n.t('marketplace.misc.vitrina.courseFinished');
    if (status === 'ARCHIVED') {
      return finished;
    }
    const timeline = cohortTimeline(this.i18n, startDate, endDate);
    if (!timeline) {
      return null;
    }
    if (status === 'DRAFT' || timeline.phase === 'upcoming') {
      // cohortTimeline already validated the yyyy-mm-dd prefix; a datetime may follow it.
      return this.i18n.t('marketplace.misc.vitrina.startsOn', {
        date: this.format.date(startDate, 'UTC'),
      });
    }
    return timeline.phase === 'finished' ? finished : timeline.label;
  });

  constructor() {
    effect(onCleanup => {
      const link = this.titleLink()?.nativeElement;
      if (!link || typeof ResizeObserver === 'undefined') {
        return;
      }
      const observer = new ResizeObserver(() => this.measureClamp(link));
      observer.observe(link);
      onCleanup(() => observer.disconnect());
    });

    // The title keeps a fixed two-line box, so a rename does not resize it: measure it again.
    afterRenderEffect(() => {
      this.displayName();
      const link = this.titleLink()?.nativeElement;
      if (link) {
        this.measureClamp(link);
      }
    });
  }

  private measureClamp(link: HTMLElement): void {
    // Heights are rounded on their own, so at a fractional zoom an exact fit can read 1px over.
    this.isClamped.set(link.scrollHeight - link.clientHeight > 1);
  }
}
