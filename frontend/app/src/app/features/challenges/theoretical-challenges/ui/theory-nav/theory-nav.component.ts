import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive } from '@angular/router';
import { filter, map, startWith } from 'rxjs';
import { GenericNavTabItem, GenericNavTabLink, GenericNavTabs } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

/**
 * The professor's entry points of the theoretical slice, shown on top of
 * each so any one leads to the others.
 */
@Component({
  selector: 'app-theory-nav',
  imports: [GenericNavTabLink, GenericNavTabs, RouterLink, RouterLinkActive, TPipe],
  template: `
    <generic-nav-tabs
      class="theory-nav"
      [items]="items()"
      [activeId]="activeId()"
      [navLabel]="'theoryNav.aria' | t"
    >
      <ng-template genericNavTabLink let-item>
        <a
          class="tpi-tab"
          [routerLink]="item.href"
          routerLinkActive
          #active="routerLinkActive"
          [attr.aria-current]="active.isActive ? 'page' : null"
        >
          {{ item.label }}
        </a>
      </ng-template>
    </generic-nav-tabs>
  `,
  styleUrls: ['./theory-nav.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryNavComponent {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly url = toSignal(
    this.router.events.pipe(
      filter(event => event instanceof NavigationEnd),
      map(() => this.router.url),
      startWith(this.router.url),
    ),
    { initialValue: this.router.url },
  );

  /** The tab of the page that is open, so the kit marks it (the link alone only sets aria-current). */
  readonly activeId = computed(() => {
    // Whole path segments, not substrings: '/integrity-report' or '?from=/integrity' is not this tab.
    const segments = this.url().split(/[?#]/)[0]?.split('/') ?? [];
    if (segments.includes('integrity')) return 'integrity';
    return segments.includes('recalculation-conflicts') ? 'recalculation' : '';
  });

  /**
   * The entry points, in the order the professor walks them. The AI generator is not one of them
   * (HU120): it works on one course, so it opens from the bank of that course.
   */
  readonly items = computed<GenericNavTabItem[]>(() => {
    this.i18n.lang();
    return [
      {
        id: 'recalculation',
        label: this.i18n.t('theoryNav.recalculation'),
        href: '/challenges/theoretical/recalculation-conflicts',
      },
      {
        id: 'integrity',
        label: this.i18n.t('theoryNav.integrity'),
        href: '/challenges/theoretical/integrity',
      },
    ];
  });
}
