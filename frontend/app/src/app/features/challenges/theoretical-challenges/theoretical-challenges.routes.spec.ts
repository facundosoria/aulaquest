import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Route,
  convertToParamMap,
  provideRouter,
  UrlTree,
} from '@angular/router';
import { Observable, of } from 'rxjs';

import { BreadcrumbPath } from '../../../core/layout/breadcrumb/breadcrumb.service';
import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { Role } from '../../../core/models/auth.model';
import { TokenStoreService } from '../../../core/services/token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../../../core/services/user-capabilities.service';
import { unsavedChangesGuard } from '../../../core/guards/unsaved-changes.guard';
import { fakeTokenStore, runCanMatchGuard } from '../../../testing/route-guard.testing';
import { cohortProfessorGuard } from '../../courses/data-access/cohort-professor.guard';
import { PRACTICE_ATTEMPT_ID } from './data-access/practice-attempt';
import { THEORETICAL_CHALLENGES_ROUTES } from './theoretical-challenges.routes';

/** HU86/HU87: the review of a generated draft. */
const DRAFT_REVIEW_PATH = 'generator/:cohortId/requests/:requestId';

const EXPECTED_TITLES: Record<string, string> = {
  generator: 'Generar preguntas con IA',
  'generator/:cohortId/requests/:requestId': 'Revisar preguntas generadas',
  'authoring/:challengeId': 'Mi cuestionario',
  'attempts/:attemptId': 'Desafío teórico',
  'attempts/practica': 'Desafío de práctica',
  'attempts/:attemptId/review': 'Mis respuestas',
  'teacher/attempts/:attemptId': 'Entrega del intento',
  ':challengeId/rectify': 'Rectificar respuestas',
  'quizzes/:contentId/preview': 'Vista previa',
  'history/:challengeId': 'Historial del cuestionario',
  integrity: 'Revisión de integridad',
  'integrity/:evaluationId': 'Detalle de integridad',
  'recalculation-conflicts': 'Conflictos de recálculo',
};

/** Every route, whichever group it sits in. */
const flat = (routes: readonly Route[]): Route[] =>
  routes.flatMap(route => [route, ...flat(route.children ?? [])]);
const ROUTES = flat(THEORETICAL_CHALLENGES_ROUTES);

/** A grouping route snapshot with the params of its child and the query params of the URL. */
const snapshot = (
  childParams: Record<string, string> = {},
  queryParams: Record<string, string> = {},
): ActivatedRouteSnapshot =>
  ({
    firstChild: { paramMap: convertToParamMap(childParams) },
    queryParamMap: convertToParamMap(queryParams),
  }) as unknown as ActivatedRouteSnapshot;

/** Where the crumb of a grouping route goes, whether its path is fixed or built from the route. */
const crumbOf = (group: Route, route: ActivatedRouteSnapshot): string => {
  const path = group.data?.['breadcrumbPath'] as BreadcrumbPath;
  return typeof path === 'function' ? path(route) : path;
};

/**
 * The screens gated by the catalogue code of their action: the role is the fallback while the
 * snapshot is unknown, the code decides once it is ready.
 */
const EXPECTED_GATES: Record<string, { role: Role; permission: string }> = {
  generator: { role: 'PROFESSOR', permission: 'llm.generation.write' },
  [DRAFT_REVIEW_PATH]: { role: 'PROFESSOR', permission: 'llm.generation.write' },
  'attempts/:attemptId': { role: 'STUDENT', permission: 'theoretical-challenge.attempt.write' },
  'attempts/:attemptId/review': {
    role: 'STUDENT',
    permission: 'theoretical-challenge.attempt.read',
  },
  // Grading an attempt and deciding a recalculation conflict are corrections (issue #2287): the
  // route reads the same capability as the course queue, not a role of its own.
  'teacher/attempts/:attemptId': {
    role: 'PROFESSOR',
    permission: 'theoretical-challenge.correction.write',
  },
  'recalculation-conflicts': {
    role: 'PROFESSOR',
    permission: 'theoretical-challenge.correction.write',
  },
};

describe('theoretical screens gated by a catalogue code', () => {
  const tokenStore = fakeTokenStore();
  const snapshotState = signal<CapabilityLoadState>('ready');
  const grants = new Set<string>();

  beforeEach(() => {
    tokenStore.authenticated.set(true);
    snapshotState.set('ready');
    grants.clear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: tokenStore },
        {
          provide: UserCapabilitiesService,
          useValue: {
            state: snapshotState,
            has: (permission: string): boolean => grants.has(permission),
            ensureLoaded: (): Observable<CapabilityLoadState> => of(snapshotState()),
          },
        },
      ],
    });
  });

  for (const [path, { role, permission }] of Object.entries(EXPECTED_GATES)) {
    const guard = (): unknown =>
      runCanMatchGuard(ROUTES.find(route => route.path === path)?.canMatch?.[0]);

    it(`opens ${path} with ${permission} once the snapshot is ready`, () => {
      tokenStore.role.set(role);
      expect(guard() instanceof UrlTree).toBe(true);

      grants.add(permission);
      expect(guard()).toBe(true);
    });

    it(`falls back to the ${role} role for ${path} while the snapshot is unknown`, () => {
      snapshotState.set('error');
      tokenStore.role.set(role);
      expect(guard()).toBe(true);

      tokenStore.role.set(role === 'STUDENT' ? 'PROFESSOR' : 'STUDENT');
      expect(guard() instanceof UrlTree).toBe(true);
    });
  }

  for (const path of ['teacher/attempts/:attemptId', 'recalculation-conflicts']) {
    it(`keeps a GESTOR or ADMIN out of ${path} even with correction.write`, () => {
      // The Motor's `requireCorrector` asks for the PROFESSOR of the course on top of the code.
      grants.add('theoretical-challenge.correction.write');
      const guard = (): unknown =>
        runCanMatchGuard(ROUTES.find(route => route.path === path)?.canMatch?.[0]);

      for (const role of ['GESTOR', 'ADMIN'] as const) {
        tokenStore.role.set(role);
        expect(guard() instanceof UrlTree).toBe(true);
      }
      tokenStore.role.set('PROFESSOR');
      expect(guard()).toBe(true);
    });

    it(`sends whoever cannot correct from ${path} to the dashboard, as the role guard did`, () => {
      // Not the wildcard 404: `permissionGuard` redirects, unlike `hiddenPermissionGuard`.
      tokenStore.role.set('STUDENT');
      const denied = runCanMatchGuard(ROUTES.find(route => route.path === path)?.canMatch?.[0]);

      expect(denied instanceof UrlTree && denied.toString()).toBe('/dashboard');
    });
  }
});

describe('theoretical challenge authorization', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideSpanishI18n()],
    });
  });

  // Quien entra lo decide la capacidad `readTheoreticalChallenges` (tabla de permissions.service.spec.ts:
  // PROFESSOR, GESTOR y ADMIN); acá se verifica que el compositor y el historial la usen.
  it('protege el compositor y el historial con permissionGuard', () => {
    for (const path of ['authoring/:challengeId', 'history/:challengeId']) {
      const route = ROUTES.find(candidate => candidate.path === path);
      expect(route?.canMatch?.length).toBe(1);
      expect(route?.canActivate).toBeUndefined();
    }
  });

  // The onboarding practice quiz never calls the backend, and a student who just signed up has no
  // attempt permission yet: it is the one mounted route left open to any signed-in user.
  it('leaves the practice quiz open to a student without permissions, feeding its attempt id', () => {
    const practice = ROUTES.find(route => route.path === `attempts/${PRACTICE_ATTEMPT_ID}`);
    expect(practice?.canMatch).toBeUndefined();
    expect(practice?.data?.['attemptId']).toBe(PRACTICE_ATTEMPT_ID);
    // It goes before the param route, or `:attemptId` would match it first and ask for the permission.
    const paths = ROUTES.map(route => route.path);
    expect(paths.indexOf(`attempts/${PRACTICE_ATTEMPT_ID}`)).toBeLessThan(
      paths.indexOf('attempts/:attemptId'),
    );
  });

  for (const route of ROUTES.filter(
    route => route.loadComponent && route.path !== `attempts/${PRACTICE_ATTEMPT_ID}`,
  )) {
    it(`protects the mounted ${route.path} route with a capability`, () => {
      // A capability decides, see permissions.service.spec.ts: no route keeps a role of its own.
      expect(route.canMatch?.length).toBe(1);
      // HU123: the review of a request also checks the course, after the capability.
      expect(route.canActivate?.length).toBe(route.path === DRAFT_REVIEW_PATH ? 1 : undefined);
    });

    it(`resolves the ${route.path} route title to its translated heading`, () => {
      expect(typeof route.title).toBe('function');
      const resolved = TestBed.runInInjectionContext(() => (route.title as () => string)());
      expect(resolved.trim().length).toBeGreaterThan(0);
      expect(resolved).toBe(EXPECTED_TITLES[route.path!]);
    });
  }

  it('never puts a guard on a redirect, which the router rejects for the whole slice (NG04014)', () => {
    const guardedRedirects = ROUTES.filter(
      route => route.redirectTo !== undefined && route.canActivate !== undefined,
    ).map(route => route.path);

    expect(guardedRedirects).toEqual([]);
  });

  it('lands the empty path and the old global queue on the challenge catalog, the queue now living in the course (HU36)', () => {
    const root = THEORETICAL_CHALLENGES_ROUTES.find(route => route.path === '');
    const queue = THEORETICAL_CHALLENGES_ROUTES.find(route => route.path === 'corrections');

    expect(root?.redirectTo).toBe('/challenges');
    expect(queue?.redirectTo).toBe('/challenges');
    expect(queue?.loadComponent).toBeUndefined();
  });

  it('lets into the review of a request only a professor of its course (HU123)', () => {
    const review = ROUTES.find(route => route.path === DRAFT_REVIEW_PATH);

    expect(review?.canActivate?.[0]).toBe(cohortProfessorGuard);
  });

  it('mounts the AI generator routes now that it is offered (HU85, HU86/HU87, HU120)', () => {
    const paths = ROUTES.map(route => route.path);

    expect(paths).toContain('generator');
    expect(paths).toContain('generator/:cohortId/requests/:requestId');
  });

  it('sends the old shortcut to a new quiz to the courses: quizzes are created from their node', () => {
    const shortcut = ROUTES.find(route => route.path === 'quizzes/new');

    expect(shortcut?.redirectTo).toBe('/courses');
  });

  it('sends the crumb of each group to a screen the group contains', () => {
    const screens = new Set(ROUTES.filter(route => route.loadComponent).map(route => route.path));
    const groups = ROUTES.filter(route => route.data?.['breadcrumbPath'] !== undefined);

    expect(groups.length).toBeGreaterThan(0);
    for (const group of groups) {
      const target = crumbOf(group, snapshot())
        .replace('/challenges/theoretical/', '')
        .split('?')[0];
      expect(screens.has(target)).toBe(true);
    }
  });

  it('starts the trail of the generator at its own group, not at the challenges of its URL', () => {
    const group = ROUTES.find(route =>
      route.children?.some(child => child.path === 'generator/:cohortId/requests/:requestId'),
    );

    expect(group?.data?.['breadcrumbRoot']).toBe(true);
  });

  it('sends the crumb of the generator group to the generator of the same course (HU120)', () => {
    const group = ROUTES.find(route =>
      route.children?.some(child => child.path === 'generator/:cohortId/requests/:requestId'),
    )!;

    // From the review of a request, the course is the one of its route.
    expect(crumbOf(group, snapshot({ cohortId: 'c-7' }))).toBe(
      '/challenges/theoretical/generator?course=c-7',
    );
    // From the generator itself, the course is the one it opened with.
    expect(crumbOf(group, snapshot({}, { course: 'c-7' }))).toBe(
      '/challenges/theoretical/generator?course=c-7',
    );
  });

  it('asks before leaving a quiz being composed with unsaved changes', () => {
    const route = ROUTES.find(candidate => candidate.path === 'authoring/:challengeId');

    expect(route?.canDeactivate).toEqual([unsavedChangesGuard]);
  });

  it('HU111 - keeps the question bank and its editor only inside the course', () => {
    const paths = ROUTES.map(route => route.path);

    expect(paths).not.toContain('bank');
    expect(paths).not.toContain('questions/new');
    expect(paths).not.toContain('questions/:itemId/edit');
  });
});
