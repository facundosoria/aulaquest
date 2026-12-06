import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericNavTabItem, GenericNavTabLink, GenericNavTabs } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { injectManageMarketLink } from '../../data-access/manage-market-link';

/** A section of the professor's course market, under `/courses/:courseId/market`. */
export type ManageMarketSection = 'store' | 'goals' | 'auctions' | 'chests' | 'movements';

/** Path segment of each section; the store is the course root. */
export const MANAGE_MARKET_SECTION_PATHS: Readonly<Record<ManageMarketSection, string>> = {
  store: '',
  goals: 'goals',
  auctions: 'auctions',
  chests: 'chests',
  movements: 'movements',
};

/**
 * The tabs of the header, in the student market's order (without its showcase), then the movements
 * of the course, which only the staff reads.
 */
const SECTIONS: readonly ManageMarketSection[] = [
  'store',
  'auctions',
  'goals',
  'chests',
  'movements',
];

/**
 * Header of the professor's course market, on one row: the title (left) and one tab per section
 * (centered). The page heading is read only by assistive technology, as in the student market.
 * The tabs are links: each section is its own route.
 */
@Component({
  selector: 'app-manage-market-header',
  imports: [GenericNavTabLink, GenericNavTabs, RouterLink, TPipe],
  template: `
    <header class="head">
      <p class="eyebrow">{{ 'marketplace.professor.nav.eyebrow' | t }}</p>
      <generic-nav-tabs
        class="tabs"
        [items]="items()"
        [activeId]="section()"
        [navLabel]="'marketplace.professor.nav.aria' | t"
      >
        <ng-template genericNavTabLink let-item let-active="active">
          <a class="tpi-tab" [routerLink]="item.href" [attr.aria-current]="active ? 'page' : null">
            {{ item.label }}
          </a>
        </ng-template>
      </generic-nav-tabs>
    </header>
    <h1 class="tpi-sr-only">{{ heading() }}</h1>
  `,
  styleUrl: './manage-market-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageMarketHeaderComponent {
  private readonly i18n = inject(I18nPort);
  private readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  /** Name of the course in view; `null` while it loads. */
  readonly courseName = input<string | null>(null);
  readonly section = input.required<ManageMarketSection>();

  protected readonly displayName = computed(() => {
    this.i18n.lang();
    return this.courseName() ?? this.i18n.t('marketplace.misc.header.course');
  });

  protected readonly heading = computed(() => {
    this.i18n.lang();
    return `${this.i18n.t(`marketplace.professor.nav.${this.section()}`)} · ${this.displayName()}`;
  });

  protected readonly items = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    // RouterLink encodes the URL itself; encoding the id here too would double it.
    const base = this.link(this.courseId()).join('/');
    return SECTIONS.map(section => {
      const path = MANAGE_MARKET_SECTION_PATHS[section];
      return {
        id: section,
        label: this.i18n.t(`marketplace.professor.nav.${section}`),
        href: path ? `${base}/${path}` : base,
      };
    });
  });
}
