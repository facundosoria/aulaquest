import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  FakeResource,
  fakeResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CourseAiSettingsComponent } from '../../../courses/pages/course-ai-settings/course-ai-settings.component';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
} from '../../data-access/course-calibration-api';
import { CourseCalibrationPageComponent } from './course-calibration-page.component';

@Component({ selector: 'app-course-ai-settings', template: '' })
class SettingsStub {}

describe('CourseCalibrationPageComponent', () => {
  let fixture: ComponentFixture<CourseCalibrationPageComponent>;
  let queryParams: BehaviorSubject<ParamMap>;
  let cohort: ReturnType<typeof signal<{ id: string } | null>>;

  function render(
    tab: string | null = null,
    canSeeAiGovernance = true,
    canSeeAlerts = canSeeAiGovernance,
  ): HTMLElement {
    queryParams = new BehaviorSubject(convertToParamMap(tab ? { tab } : {}));
    cohort = signal<{ id: string } | null>({ id: 'c1' });
    const list = (): FakeResource<{ items: never[] }> => fakeResource({ items: [] });
    TestBed.configureTestingModule({
      imports: [CourseCalibrationPageComponent],
      providers: [
        provideFakeI18n(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { queryParamMap: queryParams.asObservable() } },
        { provide: CohortContextFacade, useValue: { cohort, canWrite: signal(true) } },
        {
          provide: CourseCalibrationRunsService,
          useValue: {
            activeResource: (): FakeResource<undefined> => fakeResource(undefined),
          },
        },
        {
          provide: CourseRubricsService,
          useValue: { rubricsResource: list, templatesResource: list },
        },
        {
          provide: CourseGoldenSetsService,
          useValue: { goldenSetsResource: list },
        },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'manageAlertThresholds' ? canSeeAlerts : canSeeAiGovernance,
          },
        },
      ],
    });
    TestBed.overrideComponent(CourseCalibrationPageComponent, {
      remove: { imports: [CourseAiSettingsComponent] },
      add: { imports: [SettingsStub] },
    });
    fixture = TestBed.createComponent(CourseCalibrationPageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('opensTheCalibrationTabByDefaultWithNoBackLink', () => {
    const host = render();

    expect(fixture.componentInstance.activeTab()).toBe('calibration');
    expect(host.querySelector('app-calibration-runs-tab')).not.toBeNull();
    // The breadcrumb (Configuración) is the way up.
    expect(host.querySelector('generic-back-link')).toBeNull();
  });

  it('linksToTheAiGovernanceConsoleOfTheCourse', () => {
    const host = render();

    const links = Array.from(host.querySelectorAll<HTMLAnchorElement>('nav.links a'));
    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/admin/ia-governance/calibration/c1',
      '/admin/alerts',
    ]);
  });

  it('keepsTheAlertsLinkAwayFromATeacherWhoCannotOpenTheAlertsScreen', () => {
    const host = render(null, true, false);

    const links = Array.from(host.querySelectorAll<HTMLAnchorElement>('nav.links a'));
    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/admin/ia-governance/calibration/c1',
    ]);
  });

  it('hidesTheAiGovernanceLinksFromWhoCannotOpenTheConsole', () => {
    const host = render(null, false);

    expect(host.querySelector('nav.links')).toBeNull();
  });

  it('theTabQueryParamOpensTheRubricOrTheGoldenSetTab', () => {
    const host = render('golden-set');
    expect(host.querySelector('app-golden-set-versions-tab')).not.toBeNull();

    queryParams.next(convertToParamMap({ tab: 'rubric' }));
    fixture.detectChanges();
    expect(host.querySelector('app-rubric-versions-tab')).not.toBeNull();

    queryParams.next(convertToParamMap({ tab: 'otra-cosa' }));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeTab()).toBe('calibration');
  });

  it('pickingATabWritesItInTheUrlSoEditorsCanLinkBack', () => {
    render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.selectTab('rubric');
    fixture.componentInstance.selectTab('desconocida');

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0][1]).toMatchObject({ queryParams: { tab: 'rubric' } });
  });

  it('waitsForTheCohortWithSkeletons', () => {
    const host = render();
    cohort.set(null);
    fixture.detectChanges();

    expect(host.querySelector('generic-tabs')).toBeNull();
    expect(host.querySelector('generic-skeleton')).not.toBeNull();
  });
});
