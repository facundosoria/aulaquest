import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, input, Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, Router } from '@angular/router';

import { BehaviorSubject, Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  BreadcrumbService,
  type ParentCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { ChallengeNodeCreatePageComponent } from '../../../roadmap/pages/challenge-node-create-page/challenge-node-create-page.component';
import { ChallengeCreatePageComponent } from './challenge-create-page.component';

const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
const CHALLENGE_ID = 'challenge-123';
const COURSE_RETURN_URL = '/courses/12/sections/34?tab=students#challenges';

@Component({
  selector: 'app-challenge-node-create-page',
  template: '<div data-testid="wizard-host"></div>',
})
class WizardHostStubComponent {
  readonly readOnly = input<unknown>();
  readonly challengeId = input<string | undefined>();
  readonly cohortId = input<string>();
  readonly sectionId = input<string | undefined>();
  readonly nodeId = input<string | undefined>();
  readonly nodeUnitId = input<string | undefined>();
  readonly roadmapId = input<string | undefined>();
  readonly returnUrl = input<string | undefined>();
  readonly readOnlyUsesAi = input<boolean | undefined>();
  readonly backLabelKey = input<string>();
}

describe('ChallengeCreatePageComponent (read-only route host)', () => {
  let component: ChallengeCreatePageComponent;
  let fixture: ComponentFixture<ChallengeCreatePageComponent>;
  let wizard: WizardHostStubComponent;
  const navigate = vi.fn<Router['navigate']>().mockResolvedValue(true);
  const navigateByUrl = vi.fn<Router['navigateByUrl']>().mockResolvedValue(true);

  async function open(
    queryParams: Record<string, string> = {},
    extraProviders: Provider[] = [],
  ): Promise<void> {
    TestBed.resetTestingModule();
    navigate.mockClear();
    navigateByUrl.mockClear();
    const queryParamMap = new BehaviorSubject(convertToParamMap(queryParams));
    await TestBed.configureTestingModule({
      imports: [ChallengeCreatePageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: Router, useValue: { navigate, navigateByUrl, events: new Subject(), url: '/' } },
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ challengeId: CHALLENGE_ID }),
              queryParamMap: queryParamMap.value,
              data: { readOnly: true },
            },
            queryParamMap: queryParamMap.asObservable(),
          },
        },
        ...extraProviders,
      ],
    })
      .overrideComponent(ChallengeCreatePageComponent, {
        remove: { imports: [ChallengeNodeCreatePageComponent] },
        add: { imports: [WizardHostStubComponent] },
      })
      .compileComponents();
    fixture = TestBed.createComponent(ChallengeCreatePageComponent);
    fixture.detectChanges();
    component = fixture.componentInstance;
    wizard = fixture.debugElement.children[0].componentInstance as WizardHostStubComponent;
  }

  function answerCohort(): void {
    const httpMock = TestBed.inject(HttpTestingController);
    for (const req of httpMock.match(r => r.url.includes('/course/course-cohorts/'))) {
      req.flush({
        id: req.request.url.split('/').pop(),
        courseBaseId: 'base-1',
        courseBaseName: 'Programming',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-11-30',
        aiEnabled: true,
      });
    }
  }

  function captureParentCrumb(): { factory: () => ParentCrumb } {
    const captured = { factory: (): ParentCrumb => null };
    vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
      captured.factory = factory;
    });
    return captured;
  }

  beforeEach(() => {
    vi.spyOn(window, 'scrollTo').mockImplementation((): void => {
      // jsdom does not implement window.scrollTo.
    });
  });

  afterEach(() => {
    const controller = TestBed.inject(HttpTestingController);
    controller
      .match(request => request.url.includes('/course/course-cohorts/'))
      .forEach(request => request.flush({}));
    controller.verify({ ignoreCancelled: true });
  });

  it('delegates /challenges/:challengeId/view directly to the shared wizard in readOnly mode', async () => {
    await open({
      origin: 'course',
      courseCohortId: COHORT_ID,
      nodeId: 'node-42',
      nodeUnitId: 'unit-7',
      roadmapId: 'rm-3',
      usesAi: 'false',
      returnUrl: COURSE_RETURN_URL,
    });
    answerCohort();

    expect(wizard.readOnly()).toBe('');
    expect(wizard.challengeId()).toBe(CHALLENGE_ID);
    expect(wizard.cohortId()).toBe(COHORT_ID);
    expect(wizard.nodeId()).toBe('node-42');
    expect(wizard.nodeUnitId()).toBe('unit-7');
    expect(wizard.roadmapId()).toBe('rm-3');
    expect(wizard.readOnlyUsesAi()).toBe(false);
    expect(wizard.returnUrl()).toBe(COURSE_RETURN_URL);
    expect(wizard.backLabelKey()).toBe('challengeForm.backToCourse');
  });

  it('names the node when opened directly from the roadmap canvas without course origin', async () => {
    await open({
      courseCohortId: COHORT_ID,
      nodeId: 'node-42',
      nodeUnitId: 'unit-7',
      returnUrl: COURSE_RETURN_URL,
    });
    answerCohort();

    expect(wizard.backLabelKey()).toBe('challengeForm.backToNode');
  });

  it('falls back safely to /courses when returnUrl is absent or unsafe, and names the course when not from a node', async () => {
    await open({ origin: 'course', courseCohortId: COHORT_ID });
    answerCohort();
    expect(component.resolvedReturnUrl()).toBe(`/courses/${COHORT_ID}/general`);
    expect(component.backButtonKey()).toBe('challengeForm.backToCourse');

    await open({ returnUrl: 'https://evil.example/login' });
    expect(component.resolvedReturnUrl()).toBe('/courses');
    expect(component.courseCohortId()).toBe('');
  });

  describe('parent breadcrumb', () => {
    it('binds the course when opened from a course', async () => {
      const crumb = captureParentCrumb();
      await open({ origin: 'course', courseCohortId: COHORT_ID, returnUrl: COURSE_RETURN_URL });
      answerCohort();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(crumb.factory()).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Programming', path: COURSE_RETURN_URL },
      ]);
    });

    it('defaults the path to /courses/:id/general when returnUrl is absent', async () => {
      const crumb = captureParentCrumb();
      await open({ origin: 'course', courseCohortId: COHORT_ID });
      answerCohort();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(crumb.factory()).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Programming', path: `/courses/${COHORT_ID}/general` },
      ]);
    });

    it('keeps the default crumb while the course loads', async () => {
      const crumb = captureParentCrumb();
      await open({ origin: 'course', courseCohortId: COHORT_ID, returnUrl: COURSE_RETURN_URL });

      expect(crumb.factory()).toBeNull();
      answerCohort();
    });

    it('names the course crumb "Curso" when loading the cohort fails', async () => {
      const crumb = captureParentCrumb();
      await open({ origin: 'course', courseCohortId: COHORT_ID, returnUrl: COURSE_RETURN_URL });
      const httpMock = TestBed.inject(HttpTestingController);
      for (const req of httpMock.match(r => r.url.includes('/course/course-cohorts/'))) {
        req.error(new ProgressEvent('Network error'), { status: 500, statusText: 'Server Error' });
      }
      fixture.detectChanges();
      await fixture.whenStable();

      expect(crumb.factory()).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Curso', path: COURSE_RETURN_URL },
      ]);
    });

    it('binds nothing without a course origin', async () => {
      const crumb = captureParentCrumb();
      await open();

      expect(crumb.factory()).toBeNull();
    });
  });
});
