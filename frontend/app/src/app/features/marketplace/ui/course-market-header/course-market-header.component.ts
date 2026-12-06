import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import {
  GenericButtonStyle,
  GenericIcon,
  GenericItemIcon,
  GenericNavTabLink,
  GenericNavTabs,
  GenericTooltip,
  type GenericNavTabItem,
} from '@2026-p4-fe/ui';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { CourseSwitcherComponent } from '../../../../shared/ui/course-switcher/course-switcher.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { filter, map } from 'rxjs';

/** A section of the course market, under `/courses/:courseId/market`. */
export interface CourseMarketSection {
  readonly path: '' | 'catalog' | 'auctions' | 'goals' | 'chests' | 'inventory' | 'orders';
  readonly label: string;
}

export const COURSE_MARKET_SECTIONS: readonly CourseMarketSection[] = [
  { path: '', label: 'marketplace.misc.header.section.showcase' },
  { path: 'catalog', label: 'marketplace.header.tabs.store' },
  { path: 'auctions', label: 'marketplace.misc.header.section.auctions' },
  { path: 'goals', label: 'marketplace.misc.header.section.goals' },
  { path: 'chests', label: 'marketplace.header.tabs.chests' },
  { path: 'inventory', label: 'marketplace.misc.header.section.inventory' },
  { path: 'orders', label: 'marketplace.purchases.title' },
];

/** Shared market header using the approved preview layout and real course data. */
@Component({
  selector: 'app-course-market-header',
  imports: [
    GenericNavTabLink,
    GenericNavTabs,
    RouterLink,
    CourseSwitcherComponent,
    GenericButtonStyle,
    GenericIcon,
    GenericItemIcon,
    HelpHintComponent,
    GenericTooltip,
    TPipe,
  ],
  template: `
    @if (hasHeadTools()) {
      <header class="head">
        <div class="tools">
          <!-- #1369: only when the market was opened from the 3D world, back to the same unit. -->
          @if (returnLink(); as back) {
            <a genericButton variant="secondary" size="sm" [routerLink]="back">
              <generic-icon name="arrow-left" [size]="16" label="" />
              {{ 'marketplace.misc.header.backToWorld' | t }}
            </a>
          }
          <!-- A balance that could not be read is told, not dropped: the actions that depend on it
               would otherwise look disabled for no reason. -->
          @if (walletFailed()) {
            <span class="wallet-failed" role="status">
              {{ 'marketplace.header.wallet.failed' | t }}
              <button
                genericButton
                variant="ghost"
                size="sm"
                type="button"
                (click)="retryWallet.emit()"
              >
                {{ 'common.actions.retry' | t }}
              </button>
            </span>
          }
          <!-- Available coins live in the topbar course pill for students; only reserved coins
               (which the topbar pill does not show) appear here so the balance is never duplicated. -->
          @if (showReservedPill()) {
            <generic-tooltip [text]="'marketplace.header.wallet.tooltip' | t" position="bottom">
              <a class="wallet" routerLink="/accounting">
                <span class="part reserved">
                  <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
                  <generic-icon name="lock" [size]="16" />
                  {{ 'marketplace.header.wallet.reserved' | t: { n: reservedText() } }}
                </span>
              </a>
            </generic-tooltip>
            <app-help-hint [topic]="helpTopics.reservedCoins" />
          }
          <!-- Students pick the course in the pill of the topbar; staff (no inventory) keep this
               picker. Only once the courses are known: an empty list while they load would show
               the name as text and then jump to the dropdown. -->
          @if (!showInventory() && !coursesLoading()) {
            <app-course-switcher
              [courses]="courses()"
              [courseId]="courseId()"
              [currentName]="displayName()"
              (courseChange)="changeCourse($event)"
            />
          }
        </div>
      </header>
    }
    <h1 class="tpi-sr-only">{{ heading() }}</h1>
    <div class="navigation-row">
      <generic-nav-tabs
        [items]="navItems()"
        [activeId]="currentSection()"
        align="center"
        [navLabel]="'marketplace.misc.header.sectionsAria' | t"
      >
        <ng-template genericNavTabLink let-item let-active="active">
          <a class="tpi-tab" [routerLink]="item.href" [attr.aria-current]="active ? 'page' : null">
            {{ item.label }}
          </a>
        </ng-template>
      </generic-nav-tabs>
      <div class="purchase-tracking"><ng-content /></div>
    </div>
  `,
  styleUrl: './course-market-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseMarketHeaderComponent {
  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  readonly courseId = input.required<string>();
  readonly courseName = input<string | null>(null);
  readonly showInventory = input(true);
  readonly balance = input<number | null | undefined>(undefined);
  readonly reservedBalance = input<number | null | undefined>(undefined);
  readonly courses = input<readonly { readonly id: string; readonly name: string }[]>([]);
  /** True while the student's courses load; the course switcher waits for them. */
  readonly coursesLoading = input(false);
  /** Local URL of the 3D world unit the market was opened from, or null. */
  readonly returnTo = input<string | null>(null);
  /** The shared account of this course failed to load, so the balance is unknown. */
  readonly walletFailed = input(false);
  /** The person asked to read the balance again. */
  readonly retryWallet = output<void>();
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  /** The world URL carries its own query string, so the link takes it as a parsed tree. */
  protected readonly returnLink = computed(() => {
    const url = this.returnTo();
    return url ? this.router.parseUrl(url) : null;
  });
  readonly sections = COURSE_MARKET_SECTIONS;
  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  readonly visibleSections = computed(() =>
    this.sections.filter(section => !['orders', 'inventory'].includes(section.path)),
  );
  /** The sections in the language of the interface, as the kit tab bar reads them. */
  protected readonly navItems = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    return this.visibleSections().map(section => ({
      id: section.path,
      label: this.i18n.t(section.label),
      href: this.links()[section.path].join('/'),
    }));
  });
  readonly displayName = computed(() => {
    this.i18n.lang();
    const given = this.courseName();
    if (given) return given;
    return (
      this.courses().find(course => course.id === this.courseId())?.name ??
      this.i18n.t('marketplace.misc.header.course')
    );
  });
  /** The wallet chip is hidden while the balance is unknown or unavailable. */
  protected readonly hasWallet = computed(() => typeof this.balance() === 'number');
  /** Show only reserved coins here: available balance already lives in the topbar course pill. */
  protected readonly showReservedPill = computed(() => this.hasWallet() && this.reserved() > 0);
  /** Omit the empty top tools row when nothing sits in it. */
  protected readonly hasHeadTools = computed(
    () =>
      this.returnLink() !== null ||
      this.walletFailed() ||
      this.showReservedPill() ||
      (!this.showInventory() && !this.coursesLoading()),
  );
  protected readonly coins = computed(() => this.format(this.balance() ?? 0));
  protected readonly reserved = computed(() => this.reservedBalance() ?? 0);
  protected readonly reservedText = computed(() => this.format(this.reserved()));
  protected readonly heading = computed(() => {
    this.i18n.lang();
    const section = this.sections.find(candidate => candidate.path === this.currentSection());
    const label = this.i18n.t(section?.label ?? 'marketplace.misc.header.section.showcase');
    return `${label} · ${this.displayName()}`;
  });
  readonly links = computed(() => {
    const base = ['/courses', this.courseId(), 'market'];
    return Object.fromEntries(
      this.sections.map(section => [section.path, section.path ? [...base, section.path] : base]),
    ) as Record<CourseMarketSection['path'], string[]>;
  });
  private format(amount: number): string {
    return this.regionalFormat.number(amount);
  }
  protected currentSection(): CourseMarketSection['path'] {
    // The segment after `market`, so it holds with or without the organization prefix (`/o/:org`).
    const segments = this.currentUrl().split(/[?#]/)[0].split('/');
    const market = segments.indexOf('market');
    const path = market >= 0 ? (segments[market + 1] ?? '') : '';
    if (path === 'offers') return 'catalog';
    return this.sections.find(section => section.path === path)?.path ?? '';
  }
  protected changeCourse(id: string): void {
    const section = this.currentSection();
    void this.router.navigate(['/courses', id, 'market', ...(section ? [section] : [])]);
  }
}
