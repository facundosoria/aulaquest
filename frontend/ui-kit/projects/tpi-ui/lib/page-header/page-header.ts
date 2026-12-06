import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  PLATFORM_ID,
  booleanAttribute,
  computed,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { isPlatformBrowser } from '@angular/common';
import { Params, Router, RouterLink, UrlTree } from '@angular/router';
import { GenericIcon } from '../icon/icon';
import { GenericSubtitle } from '../subtitle/subtitle';
import { GenericTitle } from '../title/title';

let nextId = 0;

/**
 * Header of a screen: optional breadcrumb, back link, title, subtitle, meta and actions.
 * Sticks under the top bar on tall windows only (height over 40rem), so 200% zoom keeps
 * reading space.
 *
 * Project `[breadcrumb]` (above the back link), `[meta]` (under the subtitle), `[actions]`
 * (end of the title row) and `[titleAside]` (next to the title heading).
 *
 * @example
 * ```html
 * <generic-page-header
 *   title="Challenge 3"
 *   subtitle="Practical"
 *   backLink="/challenges"
 *   backLabel="Challenges"
 * >
 *   <generic-button actions>Edit</generic-button>
 * </generic-page-header>
 * ```
 */
@Component({
  selector: 'generic-page-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, GenericIcon, GenericTitle, GenericSubtitle],
  templateUrl: './page-header.html',
  styleUrl: './page-header.css',
  host: {
    '[attr.data-width]': "width() === 'full' ? null : width()",
    '[attr.data-sticky]': 'sticky() ? null : "false"',
  },
})
export class GenericPageHeader implements AfterViewInit {
  /** Screen title, rendered as the heading. */
  readonly title = input.required<string>();
  /** Secondary line under the title. */
  readonly subtitle = input<string>();
  /** Heading level of the title: 1 for the screen, 2 when the header sits inside a section. */
  readonly level = input<1 | 2>(1);
  /** In-app destination of the back link, a path or a `UrlTree` (as in `routerLink`). */
  readonly backLink = input<string | UrlTree>();
  /** Name of the back destination, shown as the link text ("Challenges"). */
  readonly backLabel = input<string>();
  /** Query parameters added to the back link. */
  readonly backQueryParams = input<Params>();
  /** Start of the back link's accessible name; the destination name is appended. */
  readonly backPrefix = input('Back to');

  /**
   * Caps the header width with a page-width token and centres it: `narrow`, `default` or `wide`
   * (`--tpi-page-width-*`). `full` (default) keeps the header as wide as its container.
   */
  readonly width = input<'full' | 'narrow' | 'default' | 'wide'>('full');

  /** Whether to hide the back link even when `backLink` and `backLabel` are provided. */
  readonly backHidden = input(false, { transform: booleanAttribute });

  /**
   * Whether the back link is waiting for its destination to resolve; disables navigation
   * and marks the link with `aria-disabled="true"` and `aria-busy="true"`.
   */
  readonly backWaiting = input(false, { transform: booleanAttribute });

  /**
   * Whether the title is visually hidden. Keeps the heading in the DOM for screen readers.
   */
  readonly titleHidden = input(false, { transform: booleanAttribute });

  /**
   * Moves focus to the heading element on view initialization, setting `tabindex="-1"`.
   */
  readonly focusTitle = input(false, { transform: booleanAttribute });

  /**
   * CSS `view-transition-name` applied to the heading element for page transitions.
   */
  readonly titleTransitionName = input<string | null>(null);

  /**
   * Whether the header sticks to the top of the viewport on tall windows.
   * Defaults to `true`. When `false`, the header remains static and transparent.
   */
  readonly sticky = input(true, { transform: booleanAttribute });

  private readonly router = inject(Router);
  private readonly platformId = inject(PLATFORM_ID);
  private readonly heading = viewChild('heading', { read: GenericTitle });

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    // `auxclick` covers the middle button, which opens the href in a new tab without a `click`.
    for (const type of ['click', 'auxclick']) {
      host.addEventListener(type, this.blockWaitingClick, true);
    }
    inject(DestroyRef).onDestroy(() => {
      for (const type of ['click', 'auxclick']) {
        host.removeEventListener(type, this.blockWaitingClick, true);
      }
    });
  }

  protected readonly titleId = `tpi-page-header-${nextId++}`;
  /** `routerLink` rejects query params next to a UrlTree, so those are merged into the tree. */
  protected readonly backTarget = computed(() => {
    const link = this.backLink();
    const query = this.backQueryParams();
    if (link === undefined || typeof link === 'string' || !query) return link;
    const tree = this.router.parseUrl(this.router.serializeUrl(link));
    tree.queryParams = { ...tree.queryParams, ...query };
    return tree;
  });
  protected readonly backQuery = computed(() =>
    typeof this.backLink() === 'string' ? this.backQueryParams() : undefined,
  );
  protected readonly showBack = computed(() => {
    if (this.backHidden()) return false;
    const link = this.backLink();
    const hasLink = typeof link === 'string' ? link.trim().length > 0 : link !== undefined;
    return (hasLink || this.backWaiting()) && !!this.backLabel()?.trim();
  });

  ngAfterViewInit(): void {
    if (isPlatformBrowser(this.platformId) && this.focusTitle()) {
      this.heading()?.focus();
    }
  }

  /** Focuses the heading element. */
  focus(): void {
    this.heading()?.focus();
  }

  /**
   * While waiting, the link keeps its href and focus but activation is blocked. The listener
   * runs in the capture phase so it wins over `RouterLink`'s own click handler.
   */
  private readonly blockWaitingClick = (event: Event): void => {
    if (this.backWaiting() && (event.target as Element | null)?.closest('a.back')) {
      event.preventDefault();
      event.stopPropagation();
    }
  };
}
