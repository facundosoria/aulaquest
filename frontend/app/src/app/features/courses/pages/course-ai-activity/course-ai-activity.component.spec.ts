import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import summary from '../../testing/credits/professor-summary.json';
import students from '../../testing/credits/professor-students.json';
import { CourseAiActivityComponent } from './course-ai-activity.component';

const BASE = '/api/llm/courses/' + summary.course_cohort_id + '/ai-consumption/credits';
const ANA = students.items[0].student_id;
const NO_NAME = students.items[1].student_id;
const NO_USAGE = 'student-without-records';
const RECORDS = [
  ...students.items.map(record => ({ student_id: record.student_id, record })),
  { student_id: NO_USAGE, record: null },
];

function roster(items = RECORDS, number = 0, total = items.length, size = 20) {
  return {
    items,
    page: { number, size, total_items: total, total_pages: Math.ceil(total / size) },
  };
}

describe('CourseAiActivityComponent', () => {
  let fixture: ReturnType<typeof TestBed.createComponent<CourseAiActivityComponent>>;
  let http: HttpTestingController;
  const cohort = signal({ id: summary.course_cohort_id, aiEnabled: true });
  beforeEach(async () => {
    cohort.set({ id: summary.course_cohort_id, aiEnabled: true });
    await TestBed.configureTestingModule({
      imports: [CourseAiActivityComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: TokenStoreService, useValue: { userId: signal('teacher') } },
        { provide: CohortContextFacade, useValue: { cohort, isStudent: signal(false) } },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(CourseAiActivityComponent);
    fixture.componentRef.setInput('range', { from: '2026-10-01', to: '2026-10-23' });
    fixture.componentRef.setInput('names', { [ANA]: 'Ana Pérez', [NO_USAGE]: 'Bruno Díaz' });
  });
  afterEach(() => http.verify({ ignoreCancelled: true }));
  function tick(): void {
    fixture.detectChanges();
    TestBed.inject(ApplicationRef).tick();
  }
  async function settle(): Promise<void> {
    await fixture.whenStable();
    tick();
  }
  function request(url: string): ReturnType<HttpTestingController['expectOne']> {
    return http.expectOne(req => req.url === url);
  }
  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }
  async function load(page = roster()): Promise<void> {
    tick();
    const report = request(BASE);
    const list = request(BASE + '/roster');
    expect(report.request.params.get('from')).toBe('2026-10-01');
    expect(list.request.params.get('to')).toBe('2026-10-23');
    expect(list.request.params.get('page')).toBe('0');
    expect(list.request.params.get('size')).toBe('20');
    expect(list.request.params.get('sort')).toBe('cost,desc');
    report.flush(summary);
    list.flush(page);
    await settle();
  }

  it('lists every course student by spend in USD, students without records last, no credits', async () => {
    await load();
    const page = fixture.componentInstance;
    expect(page.rows().map(row => row.id)).toEqual([ANA, NO_NAME, 'student-without-records']);
    expect(page.rows()[0]).toMatchObject({
      name: 'Ana Pérez',
      domains: 'Tutor · Moderador del chat',
    });
    expect(page.rows()[2]).toMatchObject({
      name: 'Bruno Díaz',
      cost: 'Sin uso de IA en el período',
    });
    expect(text()).toContain('Evolución');
    expect(text()).toContain('En qué');
    // Spending is physical cost in USD: no credit balance columns in this section.
    expect(page.columns().map(column => column.key)).toEqual(['name', 'cost', 'domains']);
    expect(page.studentLink(ANA)).toEqual([
      '/courses',
      summary.course_cohort_id,
      'ai-consumption',
      'credits',
      'students',
      ANA,
    ]);
    expect(text()).not.toContain('courseAiCredits.');
    expect(text()).not.toContain('Ver más');
  });

  it('requests one page at a time and preserves the order returned by the backend', async () => {
    await load(roster(RECORDS.slice(0, 2), 0, 21));
    const page = fixture.componentInstance;
    expect(page.rows().map(row => row.id)).toEqual([ANA, NO_NAME]);
    http.expectNone(req => req.url === BASE + '/roster');

    const pager = (fixture.nativeElement as HTMLElement).querySelector('generic-pagination');
    expect(pager).not.toBeNull();
    page.page.set(1);
    tick();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-pagination')).toBe(pager);
    expect(page.rows().map(row => row.id)).toEqual([ANA, NO_NAME]);
    expect(page.students.isLoading()).toBe(true);
    const next = request(BASE + '/roster');
    expect(next.request.params.get('page')).toBe('1');
    next.flush(roster(RECORDS.slice(2), 1, 21));
    await settle();
    expect(page.rows().map(row => row.id)).toEqual([NO_USAGE]);

    page.onSort({ key: 'name', direction: 'asc' });
    tick();
    const sorted = request(BASE + '/roster');
    expect(sorted.request.params.get('page')).toBe('0');
    expect(sorted.request.params.get('sort')).toBe('name,asc');
    sorted.flush(roster());
    await settle();
  });

  it('returns to the last available page when the result shrinks', async () => {
    await load(roster(RECORDS, 0, 42));
    const page = fixture.componentInstance;
    page.page.set(2);
    tick();
    request(BASE + '/roster').flush(roster([], 2, 3));
    let corrected: ReturnType<typeof request> | undefined;
    await vi.waitFor(() => {
      tick();
      corrected ??= http.match(req => req.url === BASE + '/roster')[0];
      expect(corrected?.request.params.get('page')).toBe('0');
    });
    corrected!.flush(roster());
    await settle();
    expect(page.page()).toBe(0);
  });

  it('changes the chart granularity without reloading the student list', async () => {
    await load();
    fixture.componentInstance.setGranularity('week');
    tick();
    const report = request(BASE);
    expect(report.request.params.get('granularity')).toBe('week');
    http.expectNone(req => req.url === BASE + '/roster');
    report.flush(summary);
    await settle();
    expect(fixture.componentInstance.rows()).toHaveLength(3);
  });

  it('passes name search to the backend and shows the returned matches or empty state', async () => {
    await load();
    const page = fixture.componentInstance;
    page.search.set('ana');
    tick();
    http.expectNone(req => req.url === BASE + '/roster');
    page.search.set('ana perez');
    tick();
    http.expectNone(req => req.url === BASE + '/roster');
    const matching = await vi.waitFor(() => {
      tick();
      return request(BASE + '/roster');
    });
    expect(matching.request.params.get('q')).toBe('ana perez');
    matching.flush(roster(RECORDS.slice(0, 1)));
    await settle();
    expect(page.rows().map(row => row.name)).toEqual(['Ana Pérez']);

    page.search.set('zzz');
    (
      await vi.waitFor(() => {
        tick();
        return request(BASE + '/roster');
      })
    ).flush(roster([]));
    await settle();
    expect(page.rows()).toEqual([]);
    expect(text()).toContain('Ningún alumno de la lista coincide');
  });

  it('does not query while the course has AI disabled', () => {
    cohort.set({ id: summary.course_cohort_id, aiEnabled: false });
    tick();
    http.expectNone(() => true);
  });
});
