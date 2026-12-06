import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  Directive,
  TemplateRef,
  computed,
  contentChild,
  inject,
  input,
} from '@angular/core';
import { ActivatedRoute, Params, Router, RouterLink, UrlTree, isActive } from '@angular/router';
import { GenericTabItem } from '../tabs/tabs.models';
import { GenericTabsAlign, GenericTabsLevel } from '../tabs/tabs';
import { GenericIcon } from '../icon/icon';

/** A page link, rather than a tab controlling an in-page panel. */
export interface GenericNavTabItem extends GenericTabItem {
  /** Destination preserved for native browser link actions. */
  href: string;
  /**
   * In-app destination rendered with `routerLink` (no page reload). Wins over `href`, which
   * stays as the fallback for consumers that do not use the router.
   */
  link?: string | UrlTree;
  /** Query parameters added to `link`. */
  queryParams?: Params;
}

/** Context for consumer templates, including RouterLink-enabled anchors. */
export interface GenericNavTabContext {
  /** Navigation item to render. */
  $implicit: GenericNavTabItem;
  /** Whether this item identifies the current page. */
  active: boolean;
}

/** Custom enabled-link template; consumers must render an anchor with aria-current. */
@Directive({ selector: 'ng-template[genericNavTabLink]' })
export class GenericNavTabLink {
  /** Typed template rendered for each enabled navigation item. */
  readonly template = inject<TemplateRef<GenericNavTabContext>>(TemplateRef);

  /** Makes the item and active state available to Angular's template checker. */
  static ngTemplateContextGuard(
    _directive: GenericNavTabLink,
    _context: unknown,
  ): _context is GenericNavTabContext {
    void _context;
    return true;
  }
}

/** Page navigation with real links and native browser keyboard behavior. */
@Component({
  selector: 'generic-nav-tabs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, RouterLink, GenericIcon],
  templateUrl: './nav-tabs.html',
  styleUrl: './nav-tabs.css',
})
export class GenericNavTabs {
  /** Ordered page destinations. */
  readonly items = input<GenericNavTabItem[]>([]);
  /**
   * Identifier of the current page. When omitted, the active item is derived from the router:
   * among the items with a `link` that match the current URL, the longest one wins.
   */
  readonly activeId = input('');
  /** Accessible name of this navigation landmark. */
  readonly navLabel = input.required<string>();
  /** Horizontal alignment of the links. */
  readonly align = input<GenericTabsAlign>('start');
  /** Navigation level: 'primary' (default) or the smaller 'secondary' sub-tabs. */
  readonly level = input<GenericTabsLevel>('primary');
  protected readonly link = contentChild(GenericNavTabLink);

  private readonly router = inject(Router);
  // Same base RouterLink uses, so relative links resolve to the URL they render.
  private readonly route = inject(ActivatedRoute, { optional: true });

  /** Enabled router-linked items with their resolved tree and an "is current" signal. */
  private readonly routed = computed(() => {
    // Re-resolve after each navigation: a reused route may change the params relative links use.
    this.router.lastSuccessfulNavigation();
    return this.items()
      .filter(item => !item.disabled && item.link !== undefined)
      .map(item => {
        const tree = this.treeOf(item);
        // Defaults are subset paths/query params, ignored fragment and matrix params.
        return { id: item.id, tree, active: isActive(tree, this.router) };
      });
  });

  /** Id of the item the router says is current, or '' when none matches. */
  private readonly routedId = computed(() => {
    let best = '';
    let bestScore: [number, number] = [-1, -1];
    for (const { id, tree, active } of this.routed()) {
      if (!active()) continue;
      const path = this.router.serializeUrl(tree).split(/[?#]/)[0];
      const score: [number, number] = [path.length, Object.keys(tree.queryParams).length];
      if (score[0] > bestScore[0] || (score[0] === bestScore[0] && score[1] > bestScore[1])) {
        best = id;
        bestScore = score;
      }
    }
    return best;
  });

  /** Whether the item identifies the current page. */
  protected isActive(item: GenericNavTabItem): boolean {
    return item.id === (this.activeId() || this.routedId());
  }

  /** `routerLink` rejects query params next to a UrlTree, so those are merged into the tree. */
  protected target(item: GenericNavTabItem): string | UrlTree {
    const link = item.link!;
    return typeof link === 'string' || !item.queryParams ? link : this.treeOf(item);
  }

  protected queryOf(item: GenericNavTabItem): Params | undefined {
    return typeof item.link === 'string' ? item.queryParams : undefined;
  }

  private treeOf(item: GenericNavTabItem): UrlTree {
    const link = item.link!;
    if (typeof link === 'string') {
      return this.router.createUrlTree([link], {
        relativeTo: this.route,
        queryParams: item.queryParams,
      });
    }
    // Clone so the consumer's UrlTree is never mutated.
    const tree = this.router.parseUrl(this.router.serializeUrl(link));
    if (item.queryParams) tree.queryParams = { ...tree.queryParams, ...item.queryParams };
    return tree;
  }
}
