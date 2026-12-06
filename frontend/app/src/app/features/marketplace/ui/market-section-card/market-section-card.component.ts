import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  afterRenderEffect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  ButtonVariant,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericIconName,
  GenericItemIcon,
  GenericProgress,
  GenericSkeleton,
  ItemKind,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { ItemIconColor } from '../../data-access/item-icon';
import { ItemArtComponent } from '../item-art/item-art.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

let nextId = 0;

/** A real item of the section that the card highlights instead of its general description. */
export interface MarketFeaturedItem {
  readonly name: string;
  readonly description?: string;
  /** Sprite of the item; it takes the place of the section icon. */
  readonly icon: {
    readonly kind: ItemKind;
    readonly tier: number;
    readonly variant: ItemIconColor;
  };
  /** Short lines under the name; `coins` puts the coin icon before the text. */
  readonly facts: readonly { readonly text: string; readonly coins?: boolean }[];
  /** Completion from 0 to 100; draws a bar under the facts. */
  readonly progress?: number;
  /** Spoken value of the bar, e.g. "800 de 1.000 monedas (80%)". */
  readonly progressValueText?: string;
}

/** Smallest zoom of the content: below it the text would no longer be readable. */
const MIN_SCALE = 0.9;

/**
 * Side card of a market section: auctions, goals, chests. A section that already has its
 * screens passes `link` and shows a link to them; the others say "Próximamente". When the page
 * gives it less height than its content (a small desktop screen that does not scroll), the card
 * keeps its layout and its content shrinks a little; when that is not enough, the card scrolls
 * inside instead of shrinking the text any further.
 */
@Component({
  selector: 'app-market-section-card',
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    GenericProgress,
    GenericSkeleton,
    ItemArtComponent,
    HelpHintComponent,
    TPipe,
  ],
  template: `
    <generic-card padding="sm" [style.zoom]="scale()">
      <section
        #widget
        class="soon-widget"
        [class.scrolls]="scrolls()"
        [attr.tabindex]="scrolls() ? 0 : -1"
        [attr.aria-labelledby]="titleId"
      >
        <header class="heading">
          <div class="title-row">
            <h2 [id]="titleId">{{ heading() }}</h2>
            @if (helpTopic(); as topic) {
              <app-help-hint [topic]="topic" placement="left" />
            }
          </div>
        </header>
        <div #frame class="soon" [class.live]="link()">
          @if (loading()) {
            <generic-skeleton variant="avatar" aria-hidden="true" />
          } @else if (featured(); as item) {
            <app-item-art
              [kind]="item.icon.kind"
              [tier]="item.icon.tier"
              [color]="item.icon.variant"
              [size]="44"
              aria-hidden="true"
            />
          } @else {
            <generic-icon [name]="icon()" [size]="36" />
          }
          <div #text>
            @if (loading()) {
              <div class="loading" aria-hidden="true">
                <generic-skeleton variant="title" />
                <generic-skeleton variant="text" [lines]="2" />
              </div>
            } @else if (link(); as route) {
              @if (featured(); as item) {
                <p class="featured-name">{{ item.name }}</p>
                <ul class="featured-facts">
                  @for (fact of item.facts; track fact.text) {
                    <li>
                      @if (fact.coins) {
                        <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                      }
                      {{ fact.text }}
                    </li>
                  }
                </ul>
                @if (item.progress !== undefined) {
                  <generic-progress
                    class="featured-progress"
                    tone="gold"
                    [value]="item.progress"
                    [max]="100"
                    [label]="'marketplace.goals.student.progressLabel' | t"
                    [valueText]="item.progressValueText ?? null"
                  />
                }
              } @else if (error()) {
                <generic-callout tone="danger" density="compact">
                  <p>{{ 'marketplace.dashboard.loadFailed' | t }}</p>
                  <generic-button variant="ghost" size="sm" (click)="retryClicked()">
                    {{ 'common.actions.retry' | t }}
                  </generic-button>
                </generic-callout>
              } @else {
                <p>{{ description() }}</p>
              }
              <a
                genericButton
                [variant]="buttonVariant()"
                size="sm"
                class="section-link"
                [routerLink]="route"
              >
                {{ linkLabel() }}
              </a>
            } @else {
              <generic-badge tone="gold" appearance="soft" size="md">
                {{ 'marketplace.dashboard.comingSoon' | t }}
              </generic-badge>
              <p>{{ description() }}</p>
            }
          </div>
        </div>
      </section>
    </generic-card>
  `,
  styleUrl: './market-section-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketSectionCardComponent {
  readonly heading = input.required<string>();
  readonly description = input.required<string>();
  readonly icon = input.required<GenericIconName>();
  /** Route of the section's screens; without it the card says "Próximamente". */
  readonly link = input<readonly (string | number)[] | null>(null);
  /** Text of the link, e.g. "Ver metas". */
  readonly linkLabel = input('');
  readonly helpTopic = input<HelpTopic | null>(null);
  /** Visual variant of the section link button; secondary unless a section needs to stand out. */
  readonly buttonVariant = input<ButtonVariant>('secondary');
  /** The section's standout item; without it the card shows its general description. */
  readonly featured = input<MarketFeaturedItem | null>(null);
  /** The section's data is still on its way: the card draws a skeleton instead of its text. */
  readonly loading = input(false);
  /** The section's data failed to load: the card says so instead of showing its description. */
  readonly error = input(false);
  /** The person asked to read the section's data again after a failure. */
  readonly retry = output<void>();

  protected readonly titleId = `market-section-title-${nextId++}`;

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly widget = viewChild.required<ElementRef<HTMLElement>>('widget');
  private readonly frame = viewChild.required<ElementRef<HTMLElement>>('frame');
  private readonly text = viewChild.required<ElementRef<HTMLElement>>('text');
  /** Size of the card; every change starts again from the full size. */
  private readonly size = signal({ width: 0, height: 0 });
  /** Zoom of the card (`zoom` scales lengths, not percentages: the card still fills its box). */
  protected readonly scale = linkedSignal<unknown, number>({
    source: () => [
      this.size(),
      this.description(),
      this.heading(),
      this.featured(),
      this.loading(),
      this.error(),
    ],
    computation: () => 1,
  });
  /** Whether the content still overflows at the smallest zoom, so the card scrolls (focusable). */
  protected readonly scrolls = linkedSignal<unknown, boolean>({
    source: () => [
      this.size(),
      this.description(),
      this.heading(),
      this.featured(),
      this.loading(),
      this.error(),
    ],
    computation: () => false,
  });

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(([entry]) =>
        this.size.set({ width: entry.contentRect.width, height: entry.contentRect.height }),
      );
      observer.observe(this.host.nativeElement);
      destroyRef.onDestroy(() => observer.disconnect());
    });
    // After each render: while the content does not fit the card, shrink it by what is missing (a
    // smaller text needs fewer lines, so it may take a second pass). Reads the size too, so a new
    // size is checked even when the zoom was already 1. At the smallest zoom it scrolls instead.
    afterRenderEffect(() => {
      this.size();
      const scale = this.scale();
      if (this.scrolls()) return;
      const fit = this.fitRatio();
      if (fit >= 1) return;
      if (scale > MIN_SCALE) this.scale.set(Math.max(MIN_SCALE, scale * fit * 0.98));
      else this.scrolls.set(true);
    });
  }

  /**
   * The retry button disappears while the data loads, so focus moves to the card (named by its
   * heading) instead of falling back to the page.
   */
  protected retryClicked(): void {
    this.widget().nativeElement.focus();
    this.retry.emit();
  }

  /**
   * Height the card has over the height its content needs: 1 or more when it fits. The content
   * grows past a short card, so it is measured to the end of the text plus the frame's bottom
   * padding and the card's own padding (the same at the top and the bottom, as rendered).
   */
  private fitRatio(): number {
    const card = this.host.nativeElement.getBoundingClientRect();
    const text = this.text().nativeElement.getBoundingClientRect();
    if (card.height <= 0 || text.height <= 0) return 1;
    const inset = this.widget().nativeElement.getBoundingClientRect().top - card.top;
    const framePadding = parseFloat(getComputedStyle(this.frame().nativeElement).paddingBottom);
    const padding = (Number.isNaN(framePadding) ? 0 : framePadding) * this.scale();
    const needed = text.bottom + padding + inset - card.top;
    return needed > card.height + 0.5 ? card.height / needed : 1;
  }
}
