import { describe, expect, it } from 'vitest';

import { SECTIONS, GROUPS } from './backoffice-catalog';

import {
  backofficeNavigation,
  isNavItemActive,
  NAVIGATION_BY_ROLE,
  navigationFor,
  navigationForRole,
  NavItem,
  RoleNavigation,
  navItemLink,
  platformNavigation,
  primaryRole,
  ROLES_WITH_CHAT,
} from './navigation';

describe('shell navigation', () => {
  it('gives the chat to students and professors only: admins and gestores have none', () => {
    expect(ROLES_WITH_CHAT).toEqual(['STUDENT', 'PROFESSOR']);
  });

  const primaryPaths = (role: keyof typeof NAVIGATION_BY_ROLE): string[] =>
    NAVIGATION_BY_ROLE[role].primary.map(item => item.path);

  it('offers one Calibración tab, with the test cases inside it', () => {
    const navigation = backofficeNavigation(capability =>
      ['viewAiCalibration', 'viewInstitutionalGoldenSet'].includes(capability),
    );
    expect(navigation.primary.map(item => item.path)).toContain('/admin/llm/golden-set');
    expect(navigation.primary.map(item => item.path)).not.toContain('/admin/llm/golden-set/cases');
  });

  it('includes the base guide and student keys with their capabilities', () => {
    const ai = GROUPS.find(group => group.id === 'ai');

    expect(ai?.sections.map(section => section.id)).toEqual([
      'providers',
      'models',
      'calibration',
      'base-guide',
      'student-keys',
    ]);
    expect(ai?.sections.at(-2)).toEqual({
      id: 'base-guide',
      labelKey: 'admin.backoffice.sections.baseGuide',
      route: '/admin/llm/base-guide',
      capability: 'viewAiCalibration',
    });
    expect(ai?.sections.at(-1)).toEqual({
      id: 'student-keys',
      labelKey: 'admin.backoffice.sections.studentKeys',
      route: '/admin/llm/student-keys',
      capability: 'viewAiModels',
    });
  });

  it('picks the most privileged role of the session', () => {
    expect(primaryRole(['STUDENT', 'ADMIN'])).toBe('ADMIN');
    expect(primaryRole(['PROFESSOR', 'GESTOR'])).toBe('GESTOR');
    expect(primaryRole(['PROFESSOR'])).toBe('PROFESSOR');
  });

  it('falls back to the student navigation without roles', () => {
    expect(primaryRole([])).toBe('STUDENT');
  });

  it('gives students the courses, the store, the game rooms, the wallet and the backpack, in menu order', () => {
    // Mis cursos is the student's home: the courses and the summary widgets.
    expect(primaryPaths('STUDENT')).toEqual([
      '/dashboard',
      '/courses/market',
      '/accounting',
      '/accounting/inventory',
    ]);
    // A home under its own name: the trail says "Mis cursos", not the generic home crumb.
    expect(NAVIGATION_BY_ROLE.STUDENT.primary[0].namedHome).toBe(true);
    expect(NAVIGATION_BY_ROLE.PROFESSOR.primary[0].namedHome).toBeUndefined();
    expect(NAVIGATION_BY_ROLE.STUDENT.secondary).toEqual([]);
  });

  it('gives professors the home, the courses and the game rooms: the rest are tabs of each course', () => {
    expect(primaryPaths('PROFESSOR')).toEqual(['/dashboard', '/courses', '/marketplace']);
    expect(NAVIGATION_BY_ROLE.PROFESSOR.secondary).toEqual([]);
  });

  it('gives admins the overview and one item per Backoffice group', () => {
    expect(primaryPaths('ADMIN')).toEqual([
      '/admin',
      '/admin/users',
      '/courses',
      '/admin/llm/providers',
      '/admin/ai-consumption',
      '/admin/alerts',
      '/admin/reports/builder',
      '/admin/parameters',
    ]);
    expect(NAVIGATION_BY_ROLE.ADMIN.secondary.map(item => item.path)).toEqual([]);
    expect(NAVIGATION_BY_ROLE.ADMIN.primary.find(item => item.path === '/courses')?.labelKey).toBe(
      'admin.backoffice.nav.courses',
    );
  });

  it('never adds Tienda or Sala de Juegos to the admin sidebar', () => {
    const paths = navigationForRole('ADMIN', () => true).primary.map(item => item.path);
    expect(paths).not.toContain('/marketplace');
    expect(paths).not.toContain('/game-rooms');
  });

  it('gives managers only the home, the users and the courses', () => {
    const all = (): boolean => true;
    const noBackoffice = (capability: string): boolean =>
      capability !== 'openBackoffice' && capability !== 'manageOrganizationGit';
    const pathsOf = (navigation: RoleNavigation): string[][] => [
      navigation.primary.map(item => item.path),
      navigation.secondary.map(item => item.path),
    ];

    expect(pathsOf(NAVIGATION_BY_ROLE.GESTOR)).toEqual([
      ['/admin', '/admin/users', '/courses'],
      [],
    ]);
    expect(pathsOf(navigationForRole('GESTOR', all))).toEqual([
      ['/admin', '/admin/users', '/courses'],
      [],
    ]);
    expect(pathsOf(navigationForRole('GESTOR', noBackoffice))).toEqual([
      ['/dashboard', '/courses'],
      [],
    ]);
    expect(
      NAVIGATION_BY_ROLE.GESTOR.primary.find(item => item.path === '/admin/users')?.labelKey,
    ).toBe('admin.backoffice.sections.users');
    expect(pathsOf(navigationForRole('ADMIN', all))[1]).toEqual([]);
  });

  it('builds the session navigation as the rail does, also without Backoffice access', () => {
    const noBackoffice = (capability: string): boolean =>
      capability !== 'openBackoffice' && capability !== 'manageOrganizationGit';
    const professorWithUsers = (capability: string): boolean =>
      capability === 'openBackoffice' || capability === 'readUsers';

    for (const role of ['ADMIN', 'GESTOR'] as const) {
      expect(navigationFor([role], noBackoffice)).toEqual(navigationForRole(role, noBackoffice));
      expect(navigationFor([role], () => true)).toEqual(navigationForRole(role, () => true));
    }
    expect(navigationFor(['GESTOR'], noBackoffice).primary.map(item => item.path)).toEqual([
      '/dashboard',
      '/courses',
    ]);
    expect(navigationFor(['PROFESSOR', 'STUDENT'], professorWithUsers)).toEqual(
      navigationForRole('PROFESSOR', professorWithUsers),
    );
  });

  it('leaves out the groups the session cannot open and leads to the first section it can', () => {
    const gestor = backofficeNavigation(capability =>
      ['readUsers', 'manageWhitelist'].includes(capability),
    );

    expect(gestor.primary.map(item => item.path)).toEqual(['/admin', '/admin/users', '/courses']);
    expect(backofficeNavigation(() => false).primary.map(item => item.path)).toEqual([
      '/admin',
      '/courses',
    ]);
  });

  it('adds granted Backoffice destinations to a role navigation by permission', () => {
    const professor = navigationForRole(
      'PROFESSOR',
      capability => capability === 'openBackoffice' || capability === 'readUsers',
    );

    expect(professor.primary).toEqual(NAVIGATION_BY_ROLE.PROFESSOR.primary);
    expect(professor.secondary.map(item => item.path)).toContain('/admin/users');
  });

  it('offers the teacher panel from the existing Backoffice menu when reports are granted', () => {
    const professor = navigationForRole(
      'PROFESSOR',
      capability => capability === 'openBackoffice' || capability === 'openTeacherPanel',
    );

    expect(professor.secondary.flatMap(item => item.match ?? [item.path])).toContain(
      '/admin/reports/teacher',
    );
  });

  // #1716: an ADMIN with only the organization-wide report code reads the panel of every course.
  it('offers the teacher panel to whoever can open it, with the capability of its route', () => {
    const paths = (granted: readonly string[]): string[] =>
      backofficeNavigation(capability => granted.includes(capability)).primary.map(
        item => item.path,
      );
    const entry = (granted: readonly string[]): boolean =>
      backofficeNavigation(capability => granted.includes(capability))
        .primary.flatMap(item => item.match ?? [item.path])
        .includes('/admin/reports/teacher');

    expect(entry(['openTeacherPanel'])).toBe(true);
    // Neither code of the panel: the entry is left out, as the route would turn the person away.
    expect(entry(['openBackoffice'])).toBe(false);
    expect(entry(['viewTeacherPanel'])).toBe(false);
    expect(paths([])).not.toContain('/admin/reports/teacher');
  });

  it('gives a PROFESSOR without the Backoffice no teacher panel item: it lives in the course tab', () => {
    // GIVEN: the course report code, and no Backoffice
    const professor = navigationForRole(
      'PROFESSOR',
      capability => capability === 'openTeacherPanel',
    );

    // THEN: only the professor's own items
    expect(professor).toEqual(NAVIGATION_BY_ROLE.PROFESSOR);
  });

  it('keeps the teacher panel out of the menu of whoever cannot open it', () => {
    expect(navigationForRole('PROFESSOR', () => false)).toEqual(NAVIGATION_BY_ROLE.PROFESSOR);
    expect(navigationForRole('STUDENT', () => false)).toEqual(NAVIGATION_BY_ROLE.STUDENT);
  });

  it('does not repeat the teacher panel when a Backoffice group already leads there', () => {
    const professor = navigationForRole(
      'PROFESSOR',
      capability => capability === 'openBackoffice' || capability === 'openTeacherPanel',
    );

    const entries = professor.secondary.filter(item =>
      (item.match ?? [item.path]).includes('/admin/reports/teacher'),
    );
    expect(entries.length).toBe(1);
  });

  it('leads a Git-only Backoffice person to settings and offers no Git tab', () => {
    const gitOnly = navigationForRole('ADMIN', capability =>
      ['manageOrganizationGit', 'openSystemSettings'].includes(capability),
    );

    expect(gitOnly.primary.map(item => item.path)).toEqual(['/dashboard', '/admin/settings']);
    expect(gitOnly.primary.flatMap(item => item.match ?? [item.path])).toContain('/admin/settings');
    expect(gitOnly.primary.flatMap(item => item.match ?? [item.path])).not.toContain(
      '/admin/git-integration',
    );
    expect(gitOnly.secondary.map(item => item.path)).toEqual(['/courses']);

    const gestorGitOnly = navigationForRole('GESTOR', capability =>
      ['manageOrganizationGit', 'openSystemSettings'].includes(capability),
    );

    // The manager's rail is only its home, the users and the courses (redesign mock).
    expect(gestorGitOnly.primary.map(item => item.path)).toEqual(['/dashboard', '/courses']);
    expect(gestorGitOnly.secondary).toEqual([]);
  });

  it('hides Backoffice navigation from an ADMIN when a ready policy denies entry', () => {
    const admin = navigationForRole('ADMIN', () => false);

    expect(admin.primary.map(item => item.path)).toEqual(['/dashboard', '/courses']);
    expect(admin.secondary).toEqual([]);
  });

  it('offers no platform audit entry, even with every capability', () => {
    const paths = platformNavigation(() => true).primary.map(item => item.path);

    expect(paths).not.toContain('/platform/audit');
  });

  it('reaches the base packs from the permissions item, not from its own menu entry', () => {
    const paths = platformNavigation(() => true).primary.map(item => item.path);
    const permissions = platformNavigation(() => true).primary.find(
      item => item.path === '/platform/permissions',
    );

    expect(paths).not.toContain('/platform/base-packs');
    expect(permissions?.match).toContain('/platform/base-packs');
  });

  it('offers the legal terms entry only with the terms capability', () => {
    const withTerms = platformNavigation(capability => capability === 'manageTerms').primary;
    const without = platformNavigation(capability => capability !== 'manageTerms').primary;

    expect(withTerms.map(item => item.path)).toEqual(['/platform/legal/terms']);
    expect(without.map(item => item.path)).not.toContain('/platform/legal/terms');
  });

  it('lights up only the owning platform item on every platform destination', () => {
    const items = platformNavigation(() => true).primary;

    for (const owner of items) {
      const matched = (owner.match ?? []).filter(
        (base): base is string => typeof base === 'string',
      );
      for (const path of [owner.path, ...matched]) {
        const active = items.filter(item => isNavItemActive(item, path));
        expect(active.map(item => item.path)).toEqual([owner.path]);
      }
    }
  });

  it('keeps the owning platform item lit on the subpages of its destination', () => {
    const items = platformNavigation(() => true).primary;
    const activeOn = (url: string): string[] =>
      items.filter(item => isNavItemActive(item, url)).map(item => item.path);

    expect(activeOn('/platform/accounts/7/access')).toEqual(['/platform/accounts']);
    expect(activeOn('/platform/organizations/3')).toEqual(['/platform']);
    expect(activeOn('/platform/help-manuals/anything')).toEqual(['/platform/help-manuals']);
  });

  it('never offers the legal terms entry in the organization Backoffice', () => {
    expect(SECTIONS.map(section => section.route)).not.toContain('/admin/legal/terms');
  });

  it('keeps platform navigation inside the platform consoles with no course destination', () => {
    const paths = platformNavigation(() => true).primary.map(item => item.path);

    expect(paths.every(path => path.startsWith('/platform'))).toBe(true);
    expect(paths).not.toContain('/courses');
  });

  it('keeps every route of a role reachable only once', () => {
    for (const navigation of Object.values(NAVIGATION_BY_ROLE)) {
      const paths = [...navigation.primary, ...navigation.secondary].map(item => item.path);
      expect(new Set(paths).size).toBe(paths.length);
    }
  });
});

describe('isNavItemActive', () => {
  const byPath = (role: keyof typeof NAVIGATION_BY_ROLE, path: string): NavItem =>
    NAVIGATION_BY_ROLE[role].primary.find(item => item.path === path)!;
  const overview = byPath('ADMIN', '/admin');
  const accounts = byPath('ADMIN', '/admin/users');
  const monitoring = byPath('ADMIN', '/admin/alerts');
  const courses = byPath('PROFESSOR', '/courses');

  it('matches the item route and its subpages, ignoring query and fragment', () => {
    expect(isNavItemActive(courses, '/courses')).toBe(true);
    expect(isNavItemActive(courses, '/courses/12/edit?tab=1#top')).toBe(true);
    expect(isNavItemActive(courses, '/courses-archive')).toBe(false);
    expect(isNavItemActive(courses, '/o/tup/courses/12/edit?tab=1#top')).toBe(true);
  });

  it('lights a group on any of its sections, not only on the one it leads to', () => {
    expect(isNavItemActive(accounts, '/admin/users')).toBe(true);
    expect(isNavItemActive(accounts, '/admin/users/3/role')).toBe(true);
    expect(isNavItemActive(accounts, '/admin/whitelist')).toBe(true);
    expect(isNavItemActive(monitoring, '/admin/reports/kpis')).toBe(true);
    expect(isNavItemActive(monitoring, '/admin/reports/builder')).toBe(false);
  });

  it('lights the overview only outside the sections of a group', () => {
    expect(isNavItemActive(overview, '/admin')).toBe(true);
    expect(isNavItemActive(overview, '/admin/audit')).toBe(false);
    expect(isNavItemActive(overview, '/admin/users/3/role')).toBe(false);
    expect(isNavItemActive(overview, '/admin/llm/golden-set/launch')).toBe(false);
  });

  it('keeps the overview active on admin screens without a group of their own', () => {
    expect(isNavItemActive(overview, '/admin/notification-triggers')).toBe(true);
  });

  it('lights exactly one item per role for every route and subpage of the role', () => {
    for (const navigation of Object.values(NAVIGATION_BY_ROLE)) {
      const items = [...navigation.primary, ...navigation.secondary];
      for (const { path } of items) {
        const active = items.filter(item => isNavItemActive(item, `${path}/sub`));
        expect(active.map(item => item.path)).toEqual([path]);
      }
    }
  });
  const activeFor = (role: keyof typeof NAVIGATION_BY_ROLE, url: string): string[] =>
    [...NAVIGATION_BY_ROLE[role].primary, ...NAVIGATION_BY_ROLE[role].secondary]
      .filter(item => isNavItemActive(item, url))
      .map(item => item.path);

  it('lights the store inside any course, and splits the wallet from the backpack', () => {
    expect(activeFor('STUDENT', '/courses/c-1/market/catalog')).toEqual(['/courses/market']);
    expect(activeFor('STUDENT', '/marketplace')).toEqual(['/courses/market']);
    expect(activeFor('STUDENT', '/accounting')).toEqual(['/accounting']);
    expect(activeFor('STUDENT', '/accounting/movements')).toEqual(['/accounting']);
    expect(activeFor('STUDENT', '/accounting/inventory')).toEqual(['/accounting/inventory']);
  });

  it('links a course section straight to the course on screen, and the rest to its own route', () => {
    const market = NAVIGATION_BY_ROLE.STUDENT.primary.find(
      item => item.path === '/courses/market',
    )!;
    const courses = NAVIGATION_BY_ROLE.STUDENT.primary.find(item => item.path === '/dashboard')!;

    expect(navItemLink(market, 'c-1')).toBe('/courses/c-1/market');
    expect(navItemLink(market, null)).toBe('/courses/market');
    expect(navItemLink(courses, 'c-1')).toBe('/dashboard');
  });

  it('keeps the courses lit on every tab of a course, and on the review of an attempt', () => {
    expect(activeFor('STUDENT', '/dashboard')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/courses')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/courses/c-1/general')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/courses/c-1/progress/attempts')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/courses/c-1/ranking')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/o/tup/courses/c-1/community')).toEqual(['/dashboard']);
    expect(activeFor('STUDENT', '/attempts/a-1/review')).toEqual(['/dashboard']);
    expect(activeFor('PROFESSOR', '/courses/c-1/participants')).toEqual(['/courses']);
    expect(activeFor('PROFESSOR', '/courses/c-1/grades/submissions')).toEqual(['/courses']);
    expect(activeFor('PROFESSOR', '/courses/c-1/market/movements')).toEqual(['/courses']);
    // The manager has no course-section items: the ranking of a course is a page of the course.
    expect(activeFor('GESTOR', '/courses/c-1/ranking')).toEqual(['/courses']);
  });
});
