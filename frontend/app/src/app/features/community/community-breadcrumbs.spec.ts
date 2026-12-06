import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Route, RouterOutlet } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../core/layout/breadcrumb/breadcrumb.service';
import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { ToastService } from '../../core/services/toast.service';
import { MyAttemptsService } from '../challenges/data-access/my-attempts.service';
import { CohortChallengesService } from './data-access/cohort-challenges.service';
import { CommunityCohortLoader } from './data-access/community-cohort-loader';
import { CommunityService } from './data-access/community.service';
import { CommunityStore } from './data-access/community.store';
import { COMMUNITY_ROUTES } from './community.routes';

/**
 * The course layout around the community: it puts the course in front of the trail, like the real
 * `CohortLayoutPageComponent` does with `bindPageCrumbs(..., 'before')`.
 */
@Component({
  imports: [RouterOutlet],
  template: '<router-outlet />',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class CourseLayoutStub {
  constructor() {
    inject(BreadcrumbService).bindPageCrumbs(
      () => [{ label: 'Algoritmos I', path: '/courses/cohort-100/general' }],
      'before',
    );
  }
}

/** The real community routes (titles and component), without the guards that need a backend. */
function withoutGuards(routes: readonly Route[]): Route[] {
  return routes.map(({ canActivate, canDeactivate, ...route }) => {
    void canActivate;
    void canDeactivate;
    return route;
  });
}

describe('Community breadcrumb trails inside the course layout', () => {
  let harness: RouterTestingHarness;

  const trailAt = async (url: string): Promise<string[]> => {
    await harness.navigateByUrl(url);
    harness.detectChanges();
    return TestBed.inject(BreadcrumbService)
      .items()
      .map(item => item.label);
  };

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          {
            path: 'courses',
            children: [
              {
                path: ':cohortId',
                component: CourseLayoutStub,
                children: [{ path: 'community', children: withoutGuards(COMMUNITY_ROUTES) }],
              },
            ],
          },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: TokenStoreService, useValue: { roles: (): string[] => ['STUDENT'] } },
        { provide: PermissionsService, useValue: { can: (): boolean => false } },
        {
          provide: CommunityService,
          useValue: {
            getPostThread: vi.fn().mockReturnValue(
              of({
                id: 'post-1',
                forumId: 'f-1',
                cohortId: 'cohort-100',
                title: 'Pregunta sobre grafos',
                authorUserId: 'u-99',
              }),
            ),
          },
        },
        { provide: CommunityCohortLoader, useValue: { retry: vi.fn() } },
        { provide: MyAttemptsService, useValue: { listAll: vi.fn().mockReturnValue(of({})) } },
        { provide: CohortChallengesService, useValue: { list: vi.fn().mockReturnValue(of([])) } },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
        CommunityStore,
      ],
    });
    TestBed.inject(CommunityStore).applyCohortData({
      me: {
        userId: 'u-1',
        cohortId: 'cohort-100',
        cohortRole: 'STUDENT',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: { canCreatePosts: true },
      } as never,
      community: {
        id: 'comm-1',
        cohortId: 'cohort-100',
        courseBaseId: 'course-1',
        name: 'Comunidad',
        status: 'ACTIVE',
        createdAt: '2026-10-19T00:00:00Z',
        archivedAt: null,
      },
      forums: [],
    });
    harness = await RouterTestingHarness.create();
  });

  it('shows Comunidad before the question editor', async () => {
    expect(await trailAt('/courses/cohort-100/community/new')).toEqual([
      'Inicio',
      'Algoritmos I',
      'Comunidad',
      'Hacer una pregunta',
    ]);
  });

  it('shows Comunidad before the post edit screen', async () => {
    expect(await trailAt('/courses/cohort-100/community/posts/post-1/edit')).toEqual([
      'Inicio',
      'Algoritmos I',
      'Comunidad',
      'Editar publicación',
    ]);
  });

  it('shows Comunidad before access denied', async () => {
    expect(await trailAt('/courses/cohort-100/community/access-denied')).toEqual([
      'Inicio',
      'Algoritmos I',
      'Comunidad',
      'Acceso denegado',
    ]);
  });
});
