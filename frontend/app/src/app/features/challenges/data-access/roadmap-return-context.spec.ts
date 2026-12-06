import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../../core/layout/breadcrumb/breadcrumb.service';
import { PermissionsService } from '../../../core/services/permissions.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { organizationSessionGuard } from '../../../core/organization/organization-context.guard';
import { CoursesService } from '../../courses/data-access/courses.service';
import { RoadmapReturnContext, roadmapReturnTarget } from './roadmap-return-context';

@Component({ template: '' })
class ScreenStub {}

describe('returning from attempts to the roadmap', () => {
  const world = '/o/acme/roadmap/play/course-1/zone-1?roadmap=map-2&node=node-4#tower';
  const sections = JSON.stringify([
    { id: 'unit-1', name: 'Unidad 1' },
    { id: 'zone-1', name: 'Zona 1' },
  ]);
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'o/:slug/attempts', component: ScreenStub, title: 'Mis intentos' },
          {
            path: 'o/:slug/challenges/theoretical/attempts/:id/review',
            component: ScreenStub,
            title: 'Revisión',
          },
          {
            path: '',
            canActivate: [organizationSessionGuard],
            children: [
              { path: 'attempts', component: ScreenStub },
              { path: 'challenges/theoretical/attempts/:id/review', component: ScreenStub },
            ],
          },
        ]),
        provideSpanishI18n(),
        RoadmapReturnContext,
        {
          provide: CoursesService,
          useValue: { getCohortById: () => of({ courseBaseName: 'Programación IV' }) },
        },
        { provide: PermissionsService, useValue: { can: () => true } },
        {
          provide: TokenStoreService,
          useValue: {
            roles: (): string[] => ['STUDENT'],
            hasAnyRole: (): boolean => true,
            isAuthenticated: (): boolean => true,
            organizationId: (): string => 'org-acme',
            organizationSlug: (): string => 'acme',
          },
        },
      ],
    });
    router = TestBed.inject(Router);
  });

  it.each(['/attempts', '/challenges/theoretical/attempts/a-1/review'])(
    'keeps the origin when the real organization guard redirects %s',
    async destination => {
      await router.navigate([destination], {
        queryParams: { returnUrl: world, returnSections: sections },
      });
      expect(router.url.startsWith(`/o/acme${destination}?`)).toBe(true);
      const context = TestBed.inject(RoadmapReturnContext);
      expect(context.target()?.url).toBe(world);
      expect(context.target()?.tree.queryParams['node']).toBe('node-4');
      expect(context.parents()?.at(-1)?.label).toBe('Zona 1');
    },
  );

  it('rejects external destinations, other organizations and unrelated feature paths', () => {
    for (const destination of [
      'https://outside.test/roadmap/play/c/s',
      '//outside.test/roadmap/play/c/s',
      '/o/other/roadmap/play/c/s',
      '/roadmap/play/c/s',
      '/o/acme/courses',
      '/o/acme/roadmap/play/c/s(aux:bad)',
      '/o/acme/roadmap/play/c/s;extra=1',
    ]) {
      expect(roadmapReturnTarget(router, '/o/acme/attempts', destination)).toBeNull();
    }
  });

  it('keeps the exact world URL and nested parents after reload and when opening a review', async () => {
    const list = router.createUrlTree(['/o/acme/attempts'], {
      queryParams: { returnUrl: world, returnSections: sections },
    });
    await router.navigateByUrl(list);
    const context = TestBed.inject(RoadmapReturnContext);
    const breadcrumbs = TestBed.inject(BreadcrumbService);
    TestBed.runInInjectionContext(() => breadcrumbs.bindParentCrumb(() => context.parents()));
    TestBed.tick();
    expect(context.target()?.url).toBe(world);
    expect(context.parents()?.map(crumb => crumb.label)).toEqual([
      'Mis cursos',
      'Programación IV',
      'Roadmap',
      'Unidad 1',
      'Zona 1',
    ]);
    expect(context.parents()?.at(-2)?.path).toBe(
      '/o/acme/roadmap/play/course-1/unit-1?roadmap=map-2',
    );
    expect(breadcrumbs.items().map(crumb => crumb.label)).toEqual([
      'Inicio',
      'Programación IV',
      'Roadmap',
      'Unidad 1',
      'Zona 1',
      'Mis intentos',
    ]);
    await router.navigate(['/o/acme/challenges/theoretical/attempts/a-1/review'], {
      queryParams: context.actionQuery('challenge-1'),
    });
    TestBed.tick();
    expect(context.target()?.url).toBe(world);
    expect(breadcrumbs.items().map(crumb => crumb.label)).toEqual([
      'Mis cursos',
      'Programación IV',
      'Roadmap',
      'Unidad 1',
      'Zona 1',
      'Mis intentos',
      'Revisión',
    ]);
  });

  it('does not add a roadmap parent when the attempts list was opened normally', async () => {
    await router.navigateByUrl('/o/acme/attempts');
    const context = TestBed.inject(RoadmapReturnContext);
    expect(context.target()).toBeNull();
    expect(context.parents()).toBeNull();
    expect(context.actionQuery('c-1')).toEqual({ challengeId: 'c-1' });
  });
});
