import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  signal,
  ViewEncapsulation,
} from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import {
  AppearanceService,
  GenericFooter,
  GenericSearchField,
  GenericSegmented,
  GenericSubtitle,
  GenericTitle,
  GenericToast,
  ThemeService,
} from '@2026-p4-fe/ui/public-api';
import { SHOWCASE_PAGES, searchComponents } from './catalog';

/**
 * Visual catalog of every component in the library, with live arcade/sober and
 * light/dark switches. Each group of components is a routed page. Run it with `npm run showcase`.
 */
@Component({
  selector: 'tpi-showcase',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // The stylesheet styles the pages rendered inside the router outlet too.
  encapsulation: ViewEncapsulation.None,
  imports: [
    GenericFooter,
    GenericSearchField,
    GenericSegmented,
    GenericSubtitle,
    GenericTitle,
    GenericToast,
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
  ],
  templateUrl: './showcase.html',
  styleUrl: './showcase.css',
})
export class Showcase {
  readonly appearance = inject(AppearanceService);
  readonly theme = inject(ThemeService);
  private readonly router = inject(Router);

  readonly pages = SHOWCASE_PAGES;
  readonly query = signal('');
  readonly results = computed(() => searchComponents(this.query()));

  /**
   * Demo links point to "#…" placeholders. With path routing they would resolve against the base
   * href and leave the current page, so keep them in place and only scroll to a known id.
   */
  onContentClick(event: MouseEvent): void {
    const link = (event.target as HTMLElement).closest('a[href^="#"]');
    if (!link) return;
    event.preventDefault();
    const id = link.getAttribute('href')?.slice(1);
    if (id) document.getElementById(id)?.scrollIntoView();
  }

  /** Opens the first search result, so Enter takes the reader straight to a component. */
  openFirstResult(): void {
    const first = this.results()[0];
    if (!first) return;
    this.query.set('');
    void this.router.navigate(['/', first.page], { fragment: first.section });
  }
}
