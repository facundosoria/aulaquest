import {
  DestroyRef,
  Injectable,
  Injector,
  computed,
  inject,
  runInInjectionContext,
  signal,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRouteSnapshot, NavigationEnd, ResolveFn, Router } from '@angular/router';
import { filter, map } from 'rxjs';

import type { GenericBreadcrumbItem } from '@2026-p4-fe/ui';

import { I18nPort } from '../../i18n';
import {
  isPlatformRoute,
  organizationPathPrefix,
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { PermissionsService } from '../../services/permissions.service';
import { TokenStoreService } from '../../services/token-store.service';
import { NavigationHistoryService } from '../navigation/navigation-history.service';
import {
  ROLE_HOME_PATHS,
  isNavItemActive,
  navigationFor,
  navigationForRole,
  NavItem,
  platformNavigation,
  primaryRole,
} from '../navigation/navigation';

/** Where a page puts its crumbs (see `bindPageCrumbs`). */
type CrumbPlacement = 'before' | 'after' | 'section';

interface CrumbSource {
  crumbs: () => readonly PageCrumb[];
  placement: () => CrumbPlacement;
}

/**
 * Where the crumb of a grouping route goes: a fixed URL, or one built from the route when it
 * depends on its params (the course of the screen it stands for).
 */
export type BreadcrumbPath = string | ((route: ActivatedRouteSnapshot) => string);

export type ParentCrumb = PageCrumb | readonly PageCrumb[] | null;

/** A crumb a page adds for data only it knows (a course or section name). */
export interface PageCrumb {
  readonly label: string;
  /** Route the crumb goes to; leave it out for the current page. */
  readonly path?: string;
}

/**
 * Trail shown under the top bar, so no screen draws its own breadcrumb.
 *
 * Built from the router: the shell section that owns the URL, then every route of the active
 * branch that declares a `title` (resolved at navigation time, so it follows the language on the
 * next navigation). A route that only groups others sets `data: { breadcrumbPath }` so its crumb
 * goes to the screen it stands for, not to the URL it happens to sit at. A page whose label comes from loaded data (a course name) adds it with
 * `bindPageCrumbs`.
 */
@Injectable({ providedIn: 'root' })
export class BreadcrumbService {
  private readonly history = inject(NavigationHistoryService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly permissions = inject(PermissionsService);

  private readonly url = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );
  /** One source per page that adds crumbs, in the order the pages were created (outer first). */
  private readonly sources = signal<readonly CrumbSource[]>([]);
  /** Pages that name their own parent crumb; the last one that answers wins. */
  private readonly parents = signal<readonly (() => ParentCrumb)[]>([]);

  readonly trail = computed<PageCrumb[]>(() => {
    const url = this.url();
    this.i18n.lang();
    const trail: PageCrumb[] = [];

    // The same menu the rail shows, so a section the rail hides is not in the trail either.
    const can = (capability: Parameters<PermissionsService['can']>[0]): boolean =>
      this.permissions.can(capability);
    const role = primaryRole(this.tokenStore.roles());
    const menu = isPlatformRoute(url)
      ? platformNavigation(can)
      : role === 'ADMIN' || role === 'GESTOR'
        ? navigationFor(this.tokenStore.roles(), can)
        : navigationForRole(role, can);
    const items = [...menu.primary, ...menu.secondary];
    const path = stripOrganizationRoutePrefix(url);
    // A page of a course belongs to the courses in the trail, whatever menu item lights up for it
    // (Mi progreso, Tienda, Calificaciones...): the course layout names the course and the section.
    // Outside the courses, an item that stands for a course section is a shortcut: it lights up on
    // the pages it also matches (/attempts, /marketplace), but it is not their section in the trail.
    const ownsPath = (item: NavItem): boolean =>
      path === item.path || path.startsWith(`${item.path}/`);
    const section = /^\/courses\/[^/]+(?:\/|$)/.test(path)
      ? (items.find(item => item.path === '/courses' || !!item.match?.includes('/courses')) ??
        items.find(item => isNavItemActive(item, url)))
      : items.find(
          item =>
            isNavItemActive(item, url) && (item.courseSection === undefined || ownsPath(item)),
        );
    // The home page itself, in the rail or not: the home crumb of the trail would only repeat it.
    if (ROLE_HOME_PATHS.has(path)) return [];
    // The home shortcut already is the role's first destination: do not say it twice.
    const sources = this.sources();
    const sectionCrumb: PageCrumb | null =
      section &&
      section.path !== '/platform' &&
      (!ROLE_HOME_PATHS.has(section.path) || section.namedHome)
        ? {
            label: this.i18n.t(section.labelKey),
            path: scopeOrganizationPath(organizationPathPrefix(url), section.path),
          }
        : null;
    if (sectionCrumb && !sources.some(s => s.placement() === 'section')) trail.push(sectionCrumb);

    trail.push(...sources.filter(s => s.placement() !== 'after').flatMap(s => s.crumbs()));

    const root = this.router.routerState.snapshot.root;
    const routes = this.withPageParent(this.routeCrumbs(root));
    // The routes the section stands for: its own and the ones it matches (the student's Mis cursos
    // leads home and stands for /courses too).
    const sectionPaths = section
      ? [section.path, ...(section.match ?? []).filter(route => typeof route === 'string')].map(
          route => scopeOrganizationPath(organizationPathPrefix(url), route),
        )
      : [];
    trail.push(...this.withoutSectionRoute(routes, sectionCrumb, sectionPaths));
    trail.push(...sources.filter(s => s.placement() === 'after').flatMap(s => s.crumbs()));

    // A crumb titled like the one before it (a route named like its section) would repeat it.
    const prefix = organizationPathPrefix(url);
    const named = trail
      .filter((crumb, index) => crumb.label !== trail[index - 1]?.label)
      .map(crumb =>
        crumb.path?.startsWith('/')
          ? { ...crumb, path: scopeOrganizationPath(prefix, crumb.path) }
          : crumb,
      );
    const isChallenge = this.history.isChallengeScreen();
    // A grouping route can have the current screen's URL under a different title.
    // It is not a parent: linking to it would reopen the editor instead of leaving it.
    const resolved = isChallenge
      ? named.filter(
          (crumb, index) =>
            index === named.length - 1 ||
            !crumb.path ||
            stripOrganizationRoutePrefix(crumb.path) !== stripOrganizationRoutePrefix(url),
        )
      : named;
    const origin = this.history.challengeOrigin();
    if (!origin || resolved.length === 0) {
      if (resolved.length === 0 || !isChallenge) return resolved;
      const collapsed = this.collapseLocationTrail(
        resolved.slice(0, -1),
        resolved[resolved.length - 1],
        url,
      );
      const returnUrl = this.history.explicitReturnUrl();
      if (!returnUrl || collapsed.length < 2) return collapsed;
      const returnClean = stripOrganizationRoutePrefix(returnUrl);
      return collapsed.map((crumb, index) =>
        index < collapsed.length - 1 &&
        crumb.path &&
        stripOrganizationRoutePrefix(crumb.path) === returnClean
          ? { ...crumb, path: returnUrl }
          : crumb,
      );
    }
    const ancestors = [
      ...(origin.trail?.slice(0, -1) ?? resolved.slice(0, Math.max(0, resolved.length - 2))),
      { label: origin.label, path: origin.url },
    ];
    return this.collapseLocationTrail(ancestors, resolved[resolved.length - 1], url);
  });

  /** Items for `generic-breadcrumb`; empty on the section's own home page and on unknown routes. */
  readonly items = computed<GenericBreadcrumbItem[]>(() =>
    this.trail().map((crumb, index) => ({ id: String(index), label: crumb.label })),
  );

  /** The closest linkable crumb before the current page, where the page header's back link goes; null on a section home. */
  readonly parent = computed<PageCrumb | null>(() => {
    const trail = this.trail();
    // The nearest ancestor that links somewhere: an unlinked group label is skipped, not a dead end.
    return (
      trail
        .slice(0, -1)
        .filter(crumb => !!crumb.path)
        .at(-1) ?? null
    );
  });

  /**
   * Adds the crumbs of `crumbs` after the route ones, kept in sync and removed when the caller is
   * destroyed. `before` puts them ahead of the route titles; `section` also replaces the shell
   * section for pages whose hierarchy belongs elsewhere. The placement may be a function, for a
   * layout whose screens differ (a course section shown outside the course). Call in an injection
   * context.
   */
  bindPageCrumbs(
    crumbs: () => readonly PageCrumb[],
    placement: CrumbPlacement | (() => CrumbPlacement) = 'after',
  ): void {
    const source: CrumbSource = {
      crumbs,
      placement: typeof placement === 'function' ? placement : (): CrumbPlacement => placement,
    };
    this.sources.update(list => [...list, source]);
    inject(DestroyRef).onDestroy(() => this.sources.update(list => list.filter(s => s !== source)));
  }

  /**
   * Names the parent of the current page when the route cannot: a screen that is reached from
   * different places (a challenge opened from its course) goes back to where its data says. The
   * crumb replaces the route crumb right above the page, or goes ahead of it when there is none.
   * `parent` answers `null` while it is not known, and the route's own crumb stays. Removed when
   * the caller is destroyed. Call in an injection context.
   */
  bindParentCrumb(parent: () => ParentCrumb): void {
    this.parents.update(list => [...list, parent]);
    inject(DestroyRef).onDestroy(() => this.parents.update(list => list.filter(p => p !== parent)));
  }

  private isCrumbList(crumb: NonNullable<ParentCrumb>): crumb is readonly PageCrumb[] {
    return Array.isArray(crumb);
  }

  /**
   * Keeps the challenge breadcrumb as a location hierarchy rather than a navigation log: cuts
   * before any ancestor that already represents the current screen and collapses repeated
   * `(path, label)` loops while preserving distinct crumbs that legitimately share a route
   * (such as a course name and its General tab).
   */
  private collapseLocationTrail(
    ancestors: readonly PageCrumb[],
    current: PageCrumb,
    currentUrl: string,
  ): PageCrumb[] {
    const currentClean = stripOrganizationRoutePrefix(currentUrl);
    const collapsed: PageCrumb[] = [];
    for (const crumb of ancestors) {
      const cleanPath = crumb.path ? stripOrganizationRoutePrefix(crumb.path) : null;
      if (cleanPath && cleanPath === currentClean) break;
      const existingIndex = collapsed.findIndex(
        entry =>
          entry.label === crumb.label &&
          (entry.path ? stripOrganizationRoutePrefix(entry.path) : null) === cleanPath,
      );
      if (existingIndex >= 0) {
        collapsed.splice(existingIndex, collapsed.length - existingIndex, crumb);
      } else if (collapsed.at(-1)?.label !== crumb.label) {
        collapsed.push(crumb);
      }
    }
    if (collapsed.at(-1)?.label === current.label) collapsed.pop();
    return [...collapsed, current];
  }

  /**
   * Leaves out the crumb of the shell section's own route (titled like the section for the browser
   * tab) and the child routes that inherit that title: the section crumb, or the page crumbs that
   * replace it, already stand for it, and crumbs a page binds ahead of the routes would otherwise
   * put it back further down the trail. Matched by path and label, so a later route titled like
   * the section stays.
   */
  private withoutSectionRoute(
    routeTrail: PageCrumb[],
    section: PageCrumb | null,
    sectionPaths: readonly string[],
  ): PageCrumb[] {
    if (!section) return routeTrail;
    const start = routeTrail.findIndex(
      crumb =>
        !!crumb.path &&
        sectionPaths.includes(crumb.path) &&
        (crumb.label === section.label ||
          ROLE_HOME_PATHS.has(stripOrganizationRoutePrefix(section.path ?? ''))),
    );
    if (start < 0) return routeTrail;
    const matchedLabel = routeTrail[start].label;
    let end = start + 1;
    while (routeTrail[end]?.label === matchedLabel) end++;
    return [...routeTrail.slice(0, start), ...routeTrail.slice(end)];
  }

  /** Puts the crumb a page named as its parent in the place of the route crumb above the page. */
  private withPageParent(routeTrail: PageCrumb[]): PageCrumb[] {
    const parent = this.parents()
      .map(answer => answer())
      .filter((crumb): crumb is NonNullable<ParentCrumb> => crumb !== null)
      .at(-1);
    if (!parent || routeTrail.length === 0) return routeTrail;
    const parentList: readonly PageCrumb[] = this.isCrumbList(parent) ? parent : [parent];
    if (parentList.length === 0) return routeTrail;
    const above = routeTrail.length - 2;
    // With a crumb above the page the parent takes its place; with none it goes ahead of the page.
    return above >= 0
      ? [...routeTrail.slice(0, above), ...parentList, ...routeTrail.slice(above + 1)]
      : [...parentList, ...routeTrail];
  }

  /** Navigates to the ancestor behind a clicked item. */
  go(item: GenericBreadcrumbItem): void {
    const trail = this.trail();
    const index = Number(item.id);
    // The last crumb is the current page: no link.
    const path = index < trail.length - 1 ? trail[index].path : undefined;
    if (path) void this.router.navigateByUrl(path);
  }

  /**
   * Whether a route below starts the trail with `data: { breadcrumbRoot: true }`: a screen whose URL
   * sits in one place and whose hierarchy is another, which it binds with `bindPageCrumbs`.
   */
  private trailStartsBelow(node: ActivatedRouteSnapshot): boolean {
    for (let child = node.firstChild; child; child = child.firstChild) {
      if (child.routeConfig?.data?.['breadcrumbRoot']) return true;
    }
    return false;
  }

  private routeCrumbs(node: ActivatedRouteSnapshot, parent = ''): PageCrumb[] {
    const path = [parent, ...node.url.map(segment => segment.path)].filter(Boolean).join('/');
    // A grouping route (`path: ''`) has no URL of its own: `data.breadcrumbPath` says where its crumb goes.
    const breadcrumbPath = node.routeConfig?.data?.['breadcrumbPath'] as BreadcrumbPath | undefined;
    const target = typeof breadcrumbPath === 'function' ? breadcrumbPath(node) : breadcrumbPath;
    const title = node.routeConfig?.title ? this.titleOf(node) : undefined;
    // A group can keep its title (the page title, the tests that every screen has one) and still
    // stay out of the trail, when the screens below it are reached from somewhere else.
    const hidden = node.routeConfig?.data?.['breadcrumbHidden'] === true;
    const own =
      title && !hidden && !this.trailStartsBelow(node)
        ? [{ label: title, path: target ?? `/${path}` }]
        : [];
    return node.firstChild ? [...own, ...this.routeCrumbs(node.firstChild, path)] : own;
  }

  /**
   * The route's title in the current language: a title function is run again, because the one the
   * router resolved at navigation time keeps the language it had then.
   */
  private titleOf(node: ActivatedRouteSnapshot): string | undefined {
    const title = node.routeConfig?.title;
    // A `Resolve` class is left to the router's own resolution.
    if (typeof title !== 'function' || 'resolve' in ((title.prototype as object | undefined) ?? {}))
      return node.title;
    const resolve = title as ResolveFn<string>;
    try {
      const value = runInInjectionContext(this.injector, () =>
        resolve(node, this.router.routerState.snapshot),
      );
      return typeof value === 'string' ? value : node.title;
    } catch {
      return node.title;
    }
  }
}
