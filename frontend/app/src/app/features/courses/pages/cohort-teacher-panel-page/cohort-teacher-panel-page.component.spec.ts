import { Component, input, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  ActivatedRoute,
  convertToParamMap,
  provideRouter,
  withComponentInputBinding,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { BehaviorSubject } from 'rxjs';

import { TeacherPanelPageComponent } from '../../../admin/slices/16-teacher-panel/pages/teacher-panel-page/teacher-panel-page.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CohortTeacherPanelPageComponent } from './cohort-teacher-panel-page.component';

/** Stands in for the panel: only what the tab hands it matters here. */
@Component({ selector: 'app-teacher-panel-page', template: '' })
class TeacherPanelStubComponent {
  readonly courseId = input<string | undefined>(undefined);
  readonly inCourse = input(false);
  readonly risk = input<string | undefined>(undefined);
}

describe('CohortTeacherPanelPageComponent', () => {
  let fixture: ComponentFixture<CohortTeacherPanelPageComponent>;
  let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let loaded: WritableSignal<{ id: string } | null>;

  beforeEach(() => {
    params = new BehaviorSubject(convertToParamMap({ cohortId: 'cohort-1' }));
    loaded = signal<{ id: string } | null>({ id: 'cohort-1' });
    TestBed.configureTestingModule({
      imports: [CohortTeacherPanelPageComponent],
      providers: [
        { provide: ActivatedRoute, useValue: { parent: { paramMap: params } } },
        { provide: CohortContextFacade, useValue: { cohort: loaded } },
      ],
    }).overrideComponent(CohortTeacherPanelPageComponent, {
      remove: { imports: [TeacherPanelPageComponent] },
      add: { imports: [TeacherPanelStubComponent] },
    });
    fixture = TestBed.createComponent(CohortTeacherPanelPageComponent);
  });

  const panel = (): TeacherPanelStubComponent | null => {
    const debug = fixture.debugElement.query(
      element => element.componentInstance instanceof TeacherPanelStubComponent,
    );
    return (debug?.componentInstance as TeacherPanelStubComponent | undefined) ?? null;
  };

  it('cohortTeacherPanel_cohortLoaded_showsThePanelOfThatCourseAsATab', () => {
    // GIVEN / WHEN
    fixture.detectChanges();

    // THEN
    expect(panel()?.courseId()).toBe('cohort-1');
    expect(panel()?.inCourse()).toBe(true);
  });

  it('cohortTeacherPanel_layoutStillOnAnotherCohort_drawsNothing', () => {
    // GIVEN: the URL moved to cohort 2 while the layout still holds cohort 1
    params.next(convertToParamMap({ cohortId: 'cohort-2' }));

    // WHEN
    fixture.detectChanges();

    // THEN: the panel never reads the course left behind
    expect(panel()).toBeNull();

    // WHEN: the layout loads cohort 2
    loaded.set({ id: 'cohort-2' });
    fixture.detectChanges();

    // THEN
    expect(panel()?.courseId()).toBe('cohort-2');
  });

  it('cohortTeacherPanel_riskLevelGiven_handsItToThePanel', () => {
    // GIVEN
    fixture.componentRef.setInput('risk', 'RED');

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(panel()?.risk()).toBe('RED');
  });
});

describe('CohortTeacherPanelPageComponent (routed)', () => {
  it('cohortTeacherPanel_urlWithRiskLevel_opensThePanelFilteredByIt', async () => {
    // GIVEN: the tab as the router mounts it, under the layout route of the cohort
    TestBed.configureTestingModule({
      providers: [
        provideRouter(
          [
            {
              path: 'courses/:cohortId',
              children: [{ path: 'teacher-panel', component: CohortTeacherPanelPageComponent }],
            },
          ],
          withComponentInputBinding(),
        ),
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'cohort-1' }) } },
      ],
    }).overrideComponent(CohortTeacherPanelPageComponent, {
      remove: { imports: [TeacherPanelPageComponent] },
      add: { imports: [TeacherPanelStubComponent] },
    });
    const harness = await RouterTestingHarness.create();

    // WHEN: the link of the overview, `?risk=RED`
    await harness.navigateByUrl('/courses/cohort-1/teacher-panel?risk=RED');

    // THEN: the query reaches the panel inside the tab, not only the tab
    const debug = harness.fixture.debugElement.query(
      element => element.componentInstance instanceof TeacherPanelStubComponent,
    );
    const stub = debug?.componentInstance as TeacherPanelStubComponent | undefined;
    expect(stub?.courseId()).toBe('cohort-1');
    expect(stub?.risk()).toBe('RED');
  });
});
