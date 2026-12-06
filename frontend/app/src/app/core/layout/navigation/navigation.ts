import { inject, Signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router } from '@angular/router';
import { filter, map } from 'rxjs';

import { Role } from '../../models/auth.model';
import { stripOrganizationRoutePrefix } from '../../organization/organization-route.util';
import type { Capability } from '../../services/permissions.service';
import { GROUPS, HOME_SECTION, SECTIONS } from './backoffice-catalog';

/** Icons available in the shell sprite (`nav-icon-sprite`). */
export type NavIconName =
  | 'home'
  | 'book'
  | 'swords'
  | 'trophy'
  | 'coin'
  | 'wallet'
  | 'chat'
  | 'bag'
  | 'store'
  | 'backpack'
  | 'map'
  | 'bot'
  | 'survey'
  | 'sliders'
  | 'key'
  | 'users'
  | 'eye'
  | 'report'
  | 'help'
  | 'trending-up';

/** One destination of the shell navigation. */
export interface NavItem {
  /** Absolute route, also used as the `track` key. */
  readonly path: string;
  /** i18n key of the visible label and accessible name. */
  readonly labelKey: string;
  readonly icon: NavIconName;
  /**
   * Sub-routes owned by sibling items, so a parent such as `/admin` does not light up with them.
   * List a route here only when another menu item owns it: any other subpage (even one rendered
   * outside the Backoffice shell, like `/admin/settings`) keeps the parent active. A prefix is a
   * string; a pattern (a section of every course) is a RegExp.
   */
  readonly excludes?: readonly NavRouteMatcher[];
  /** Further routes that also keep the item active, for an item that stands for a group of screens. */
  readonly match?: readonly NavRouteMatcher[];
  /**
   * The section of every course the item stands for (`/courses/:cohortId/<courseSection>`): the item
   * lights up inside any course there and, with a course on screen, links straight to that course.
   */
  readonly courseSection?: string;
  /**
   * The role's home under its own name (the student's Mis cursos): the trail names it, so the
   * generic home crumb is left out.
   */
  readonly namedHome?: true;
}

/** A route prefix, or a pattern over the whole path for routes that carry an id in the middle. */
export type NavRouteMatcher = string | RegExp;

const isUnder = (url: string, base: NavRouteMatcher): boolean =>
  typeof base === 'string' ? url === base || url.startsWith(`${base}/`) : base.test(url);

/** Whether `url` is the item's route or one of its subpages, and not a sibling's route. */
export function isNavItemActive(item: NavItem, url: string): boolean {
  const path = stripOrganizationRoutePrefix(url);
  const owned =
    isUnder(path, item.path) ||
    !!item.match?.some(base => isUnder(path, base)) ||
    (item.courseSection !== undefined && courseSection(item.courseSection).test(path));
  return owned && !item.excludes?.some(base => isUnder(path, base));
}

/**
 * Where the item leads with a course on screen: the section of that course, with no redirect in
 * between, for an item that stands for a course section; its own route otherwise.
 */
export function navItemLink(item: NavItem, courseId: string | null): string {
  return courseId && item.courseSection ? `/courses/${courseId}/${item.courseSection}` : item.path;
}

/**
 * The same section inside every course (`/courses/:cohortId/<section>` and below), for a menu item
 * that stands for that section wherever the person is.
 */
export function courseSection(section: string): RegExp {
  return new RegExp(`^/courses/[^/]+/${section}(?:/|$)`);
}

/** Current router URL as a signal; call in an injection context. */
export function injectCurrentUrl(): Signal<string> {
  const router = inject(Router);
  return toSignal(
    router.events.pipe(
      filter(event => event instanceof NavigationEnd),
      map(() => router.url),
    ),
    { initialValue: router.url },
  );
}

/**
 * The home pages of the roles (the dashboard and the Backoffice overview): the home crumb already
 * names them, so the trail never repeats them.
 */
export const ROLE_HOME_PATHS: ReadonlySet<string> = new Set(['/dashboard', HOME_SECTION.route]);

/** Navigation of one role: main destinations and the rest of its sections. */
export interface RoleNavigation {
  readonly primary: readonly NavItem[];
  readonly secondary: readonly NavItem[];
}

const dashboard: NavItem = { path: '/dashboard', labelKey: 'navbar.items.dashboard', icon: 'home' };
const courses: NavItem = { path: '/courses', labelKey: 'navbar.items.courses', icon: 'book' };
const adminCourses: NavItem = { ...courses, labelKey: 'admin.backoffice.nav.courses' };

// ── Student: the courses, the store and the economy (redesign mock). Mi progreso, Ranking and
// Comunidad are tabs of each course, so the courses stay lit on them. ──
/**
 * The courses of the student; the store of a course has its own item. The review of an attempt
 * (`/attempts`) belongs to a course too.
 */
const studentCourses: NavItem = {
  ...courses,
  labelKey: 'navbar.items.dashboard',
  icon: 'home',
  // Inicio is the student's home (the courses and the summary widgets): it leads to the
  // dashboard and stays lit on the course list and inside every course.
  path: '/dashboard',
  namedHome: true,
  match: ['/courses', '/attempts'],
  excludes: ['/courses/market', courseSection('market')],
};
/**
 * The store of the last course (Tienda); the old global picker lights it too.
 */
const market: NavItem = {
  path: '/courses/market',
  labelKey: 'navbar.items.marketplace',
  icon: 'store',
  courseSection: 'market',
  match: ['/marketplace'],
};
/**
 * The stores of the courses the staff manages (Tienda): the course picker whose title the
 * breadcrumb repeats. The market of each course stays a tab of the course.
 */
const staffMarket: NavItem = {
  path: '/marketplace',
  labelKey: 'navbar.items.marketplace',
  icon: 'store',
};
/** The inventory of the student (Mochila): a section of the global wallet with its own item. */
const backpack: NavItem = {
  path: '/accounting/inventory',
  labelKey: 'navbar.items.backpack',
  icon: 'backpack',
};
/** The wallet of the student (Billetera) and its movements: a global page that picks the course. */
const wallet: NavItem = {
  path: '/accounting',
  labelKey: 'navbar.items.resources',
  icon: 'wallet',
  excludes: [backpack.path],
};

/** Chat: lives in the top bar, not in the rail, for the roles that have it. */
export const CHAT_ITEM: NavItem = {
  path: '/chat',
  labelKey: 'navbar.items.chat',
  icon: 'chat',
};

/**
 * Roles that get the chat shortcut in the top bar. Admins and gestores have no chat: the backend
 * refuses them every chat route, so the icon, the panel and its polling stay off for them.
 */
export const ROLES_WITH_CHAT: readonly Role[] = ['STUDENT', 'PROFESSOR'];

/**
 * Navigation of the Backoffice roles: the overview, then one rail item per group of sections the
 * role may open (it leads to the group's first section, the rest are tabs inside the screen).
 * Courses stay reachable below; challenges are opened from the roadmap of a course, not from the rail.
 *
 * @param can whether the session holds a capability; groups left without sections are left out.
 */
export function backofficeNavigation(can: (capability: Capability) => boolean): RoleNavigation {
  const overview: NavItem = {
    path: HOME_SECTION.route,
    labelKey: HOME_SECTION.labelKey,
    icon: 'home',
    excludes: SECTIONS.filter(section => section !== HOME_SECTION).map(
      section => section.match ?? section.route,
    ),
  };
  const groups = backofficeGroupItems(can);
  const settingsIndex = groups.findIndex(
    item => item.path.includes('/parameters') || item.path.includes('/settings'),
  );
  const settings = settingsIndex >= 0 ? groups.splice(settingsIndex, 1)[0] : null;
  const ordered = [
    overview,
    ...(groups.length > 0 ? [groups[0]] : []),
    adminCourses,
    ...groups.slice(1),
    ...(settings ? [settings] : []),
  ];
  return { primary: ordered, secondary: [] };
}

/** One rail item per Backoffice group that has at least one permitted screen. */
function backofficeGroupItems(can: (capability: Capability) => boolean): NavItem[] {
  return GROUPS.map(group => ({
    group,
    sections: group.sections.filter(section => !section.capability || can(section.capability)),
  }))
    .filter(({ sections }) => sections.length > 0)
    .map(({ group, sections }): NavItem => ({
      path: sections[0].route,
      labelKey: group.labelKey,
      icon: group.icon,
      match: sections.map(section => section.match ?? section.route),
    }));
}

/** Platform destinations filtered by the capabilities granted to the platform account. */
export function platformNavigation(can: (capability: Capability) => boolean): RoleNavigation {
  const items: readonly { item: NavItem; capability: Capability }[] = [
    {
      item: {
        path: '/platform',
        labelKey: 'organization.platform.navigation.organizations',
        icon: 'home',
        excludes: [
          '/platform/accounts',
          '/platform/permissions',
          '/platform/base-packs',
          '/platform/legal/terms',
          '/platform/help-manuals',
          '/platform/access-denied',
        ],
      },
      capability: 'readPlatformOrganizations',
    },
    {
      item: {
        path: '/platform/accounts',
        labelKey: 'organization.platform.navigation.accounts',
        icon: 'users',
      },
      capability: 'readPlatformAccounts',
    },
    {
      item: {
        path: '/platform/permissions',
        labelKey: 'organization.platform.navigation.permissions',
        icon: 'sliders',
        // The organization base packs are reached from Roles y permisos, not from the menu.
        match: ['/platform/base-packs'],
      },
      capability: 'readPlatformAccess',
    },
    {
      item: {
        path: '/platform/legal/terms',
        labelKey: 'organization.platform.navigation.legalTerms',
        icon: 'report',
      },
      capability: 'manageTerms',
    },
    {
      item: {
        path: '/platform/help-manuals',
        labelKey: 'organization.platform.navigation.helpManuals',
        icon: 'book',
      },
      capability: 'manageHelpManuals',
    },
  ];

  return {
    primary: items.filter(({ capability }) => can(capability)).map(({ item }) => item),
    secondary: [],
  };
}

/** Everything the Backoffice offers, for a role that may open it all. */
const ADMIN_NAVIGATION: RoleNavigation = backofficeNavigation(() => true);

/** The Backoffice group the manager's Usuarios item stands for. */
const ACCOUNTS_GROUP_LABEL = GROUPS.find(group => group.id === 'accounts')?.labelKey;

/**
 * The manager's rail after the redesign: its home, the users (when it may open them) and the
 * courses. The rest of its Backoffice screens are reached from its home.
 */
function managerNavigation(navigation: RoleNavigation): RoleNavigation {
  const [home, ...rest] = navigation.primary;
  const users = rest.find(item => item.labelKey === ACCOUNTS_GROUP_LABEL);
  return {
    primary: [
      home,
      ...(users ? [{ ...users, labelKey: 'admin.backoffice.sections.users' }] : []),
      adminCourses,
    ],
    secondary: [],
  };
}

/**
 * Shell navigation per global role, following the redesign mock. Everything that belongs to a
 * course (progress, ranking, community, grades, AI...) is a tab of the course, not a rail item.
 */
export const NAVIGATION_BY_ROLE: Record<Role, RoleNavigation> = {
  STUDENT: { primary: [studentCourses, market, wallet, backpack], secondary: [] },
  PROFESSOR: { primary: [dashboard, courses, staffMarket], secondary: [] },
  GESTOR: managerNavigation(ADMIN_NAVIGATION),
  ADMIN: ADMIN_NAVIGATION,
};

/** Keeps existing role navigation and adds any Backoffice groups granted to another role. */
export function navigationForRole(
  role: Role,
  can: (capability: Capability) => boolean,
): RoleNavigation {
  // The organization Git grant opens the settings screen without the staff write code; its group
  // shows only the sections the person may open, never the settings of someone else.
  const hasBackoffice = can('openBackoffice');
  const hasOrganizationGit = can('manageOrganizationGit');
  if (role === 'ADMIN' || role === 'GESTOR') {
    if (hasBackoffice) {
      const navigation = backofficeNavigation(can);
      return role === 'GESTOR' ? managerNavigation(navigation) : navigation;
    }
    const granted = hasOrganizationGit ? backofficeGroupItems(can) : [];
    const navigation =
      granted.length > 0
        ? { primary: [dashboard, ...granted], secondary: [adminCourses] }
        : { primary: [dashboard, adminCourses], secondary: [] };
    return role === 'GESTOR' ? managerNavigation(navigation) : navigation;
  }
  // A PROFESSOR reads the teacher panel from the course tab, so it gets no rail item of its own.
  const granted = hasBackoffice || hasOrganizationGit ? backofficeGroupItems(can) : [];
  const base = NAVIGATION_BY_ROLE[role];
  return granted.length > 0 ? { ...base, secondary: [...base.secondary, ...granted] } : base;
}

/** Precedence used when a session carries more than one role. */
const ROLE_PRECEDENCE: readonly Role[] = ['ADMIN', 'GESTOR', 'PROFESSOR', 'STUDENT'];

/** The role whose navigation the shell shows; students by default. */
export function primaryRole(roles: readonly Role[]): Role {
  return ROLE_PRECEDENCE.find(role => roles.includes(role)) ?? 'STUDENT';
}

/**
 * The navigation the shell shows for a session, for its most privileged role. It is the same menu
 * the rail builds with {@link navigationForRole}, so the breadcrumb never names a section the rail
 * hides (an ADMIN or GESTOR without `openBackoffice` gets only the home and the courses).
 */
export function navigationFor(
  roles: readonly Role[],
  can: (capability: Capability) => boolean,
): RoleNavigation {
  return navigationForRole(primaryRole(roles), can);
}
