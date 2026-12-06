import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectionStrategy, Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiConsumptionService } from '../../data-access/course-ai-consumption.service';
import type {
  CourseAiSummary,
  CourseAiDomains,
  CourseAiRoster,
} from '../../data-access/course-ai-consumption.models';
import { CourseAiActivityComponent } from '../course-ai-activity/course-ai-activity.component';
import { CohortAiConsumptionPageComponent } from './cohort-ai-consumption-page.component';

@Component({
  selector: 'app-course-ai-activity',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class ActivityStub {
  readonly range = input<unknown>();
  readonly names = input<unknown>();
  readonly rosterStudents = input<unknown>();
}

@Component({ selector: 'app-course-ai-header', template: '' })
class HeaderStub {}

describe('CohortAiConsumptionPageComponent read-only spending', () => {
  let fixture: ComponentFixture<CohortAiConsumptionPageComponent>;
  const cohort = signal({ id: 'c1', aiEnabled: true });
  const isStudent = signal(false);
  const summary = fakeResource<CourseAiSummary | undefined>(undefined);
  const domains = fakeResource<CourseAiDomains | undefined>(undefined);
  const roster = fakeResource<CourseAiRoster | undefined>(undefined);
  const service = {
    summaryResource: vi.fn((_query: () => unknown) => summary),
    domainsResource: vi.fn((_query: () => unknown) => domains),
    studentsRosterResource: vi.fn((_query: () => unknown) => roster),
    budgetResource: vi.fn(),
    studentsResource: vi.fn(),
    assign: vi.fn(),
    assignBulk: vi.fn(),
  };
  beforeEach(async () => {
    vi.clearAllMocks();
    cohort.set({ id: 'c1', aiEnabled: true });
    isStudent.set(false);
    for (const r of [summary, domains, roster]) {
      r.error.set(undefined);
      r.isLoading.set(false);
    }
    summary.value.set({
      courseCohortId: 'c1',
      period: { from: '2026-10-01', to: '2026-10-22' },
      estimated: true,
      includeNonAi: false,
      calls: 2,
      tokensIn: 20,
      tokensOut: 10,
      costUsd: '0.0001',
      providers: [],
    });
    domains.value.set({
      period: { from: '2026-10-01', to: '2026-10-22' },
      estimated: true,
      includeNonAi: false,
      items: [],
    });
    roster.value.set({
      students: [],
      complete: true,
      pendingPages: 0,
      failedPages: [],
      expectedCount: 0,
    });
    await TestBed.configureTestingModule({
      imports: [CohortAiConsumptionPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { cohort, isStudent } },
        { provide: CourseAiConsumptionService, useValue: service },
      ],
    })
      .overrideComponent(CohortAiConsumptionPageComponent, {
        remove: { imports: [CourseAiHeaderComponent] },
        add: { imports: [HeaderStub] },
      })
      .overrideComponent(CohortAiConsumptionPageComponent, {
        remove: { imports: [CourseAiActivityComponent] },
        add: { imports: [ActivityStub] },
      })
      .compileComponents();
    fixture = TestBed.createComponent(CohortAiConsumptionPageComponent);
    fixture.detectChanges();
  });
  it('keeps period spending and activity together without allocation forms or budget reads', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Consumo del período');
    expect(host.querySelector('app-course-ai-activity')).not.toBeNull();
    expect(host.querySelector('app-course-credit-administration')).toBeNull();
    expect(host.querySelector('generic-confirm-modal')).toBeNull();
    expect(service.budgetResource).not.toHaveBeenCalled();
    expect(service.studentsResource).not.toHaveBeenCalled();
    const tabs = [...host.querySelectorAll('app-course-ai-section-nav a')];
    expect(tabs.at(-1)?.getAttribute('aria-current')).toBe('page');
  });
  it('keeps the applied range unchanged when draft dates are invalid', () => {
    const page = fixture.componentInstance;
    const initial = page.range();
    page.from.set('2026-10-22');
    page.to.set('2026-10-01');
    page.applyRange();
    expect(page.rangeError()).toBe(true);
    expect(page.range()).toEqual(initial);
    page.setDate('to', '2026-10-23');
    page.applyRange();
    expect(page.range()).toEqual({ from: '2026-10-22', to: '2026-10-23' });
  });
  it('shows navigation and the disabled message without a consumption query', () => {
    cohort.set({ id: 'c1', aiEnabled: false });
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelectorAll('app-course-ai-section-nav a').length).toBe(7);
    expect(host.querySelector('app-course-ai-header')).not.toBeNull();
    expect(host.textContent).toContain('Este curso no tiene IA habilitada');
    expect(service.summaryResource.mock.calls[0][0]()).toBeUndefined();
    expect(service.domainsResource.mock.calls[0][0]()).toBeUndefined();
    expect(service.studentsRosterResource.mock.calls[0][0]()).toBeUndefined();
  });
  it('pauses queries for disabled AI and student contexts', () => {
    const page = fixture.componentInstance;
    cohort.set({ id: 'c1', aiEnabled: false });
    expect(page.query()).toBeUndefined();
    cohort.set({ id: 'c1', aiEnabled: true });
    isStudent.set(true);
    expect(page.query()).toBeUndefined();
  });
  it('distinguishes denied access and reloads both analytics queries', () => {
    const page = fixture.componentInstance;
    expect(page.isDenied(new HttpErrorResponse({ status: 403 }))).toBe(true);
    page.retryAnalytics();
    expect(summary.reload).toHaveBeenCalled();
    expect(domains.reload).toHaveBeenCalled();
  });
  describe('the student roster that names the spending', () => {
    const notice = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.roster-notice');

    it('says nothing while the roster is complete', () => {
      expect(notice()).toBeNull();
    });

    it('says the roster could not load and reloads it, instead of leaving nameless students', () => {
      roster.error.set(new Error('Unavailable'));
      fixture.detectChanges();

      expect(notice()?.textContent).toContain('No pudimos cargar la lista de alumnos');
      notice()?.querySelector('button')?.click();
      expect(roster.reload).toHaveBeenCalledTimes(1);
    });

    it('warns that the names are incomplete when only some roster pages arrived', () => {
      roster.value.set({
        students: [],
        complete: false,
        pendingPages: 0,
        failedPages: [2],
        expectedCount: 40,
      });
      fixture.detectChanges();

      expect(notice()?.textContent).toContain('lista de alumnos está incompleta');
    });

    it('does not warn about an incomplete list while the other roster pages are still arriving', () => {
      roster.value.set({
        students: [],
        complete: false,
        pendingPages: 2,
        failedPages: [],
        expectedCount: 250,
      });
      fixture.detectChanges();

      expect(notice()).toBeNull();
    });
  });

  it('does not read a throwing roster value after failure', () => {
    roster.error.set(new Error('Unavailable'));
    const spy = vi.spyOn(roster, 'value').mockImplementation(() => {
      throw Error('Resource failed');
    });
    expect(fixture.componentInstance.rosterStudents()).toEqual([]);
    spy.mockRestore();
  });
});

describe('CohortAiConsumptionPageComponent with disabled AI', () => {
  it('does not issue consumption or roster HTTP requests', async () => {
    await TestBed.configureTestingModule({
      imports: [CohortAiConsumptionPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal({ id: 'c1', aiEnabled: false }), isStudent: signal(false) },
        },
      ],
    })
      .overrideComponent(CohortAiConsumptionPageComponent, {
        remove: { imports: [CourseAiHeaderComponent] },
        add: { imports: [HeaderStub] },
      })
      .compileComponents();
    const fixture = TestBed.createComponent(CohortAiConsumptionPageComponent);
    fixture.detectChanges();
    TestBed.tick();
    await fixture.whenStable();
    expect(TestBed.inject(HttpTestingController).match(() => true)).toEqual([]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Este curso no tiene IA habilitada',
    );
  });
});
