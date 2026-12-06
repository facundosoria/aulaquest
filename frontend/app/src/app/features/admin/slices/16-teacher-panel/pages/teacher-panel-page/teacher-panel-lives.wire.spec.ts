import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, DebugElement, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { GenericIcon } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { BackofficeStatusService } from '../../../07-admin-dashboard-shell/data-access/backoffice-status.service';
import { KpiDashboardService } from '../../../15-kpi-dashboard/data-access/kpi-dashboard.service';
import { TeacherPanelLivesHeartsComponent } from '../../ui/lives-hearts/lives-hearts.component';
import { withoutCourseInsights } from '../course-insights/course-insights.testing';
import { TeacherPanelPageComponent } from './teacher-panel-page.component';

/** PAR-12 configuration in snake_case as the backend sends it in S3-34 / S3-35. */
interface WireLivesConfig {
  initial_lives: number;
  max_lives: number;
  source: 'COHORT' | 'GLOBAL' | 'FACTORY_DEFAULT';
}

/** One student's activity summary in snake_case as the backend sends it under /api/backoffice/reports/courses/{id}/teacher. */
interface WireStudentSummary {
  course_id: string;
  student_id: string;
  last_activity_at: string | null;
  attempts: number;
  passed: number;
  failed: number;
  lives_exhausted: number;
  current_lives: number | null;
  risk_level: string | null;
  risk_factors: string | null;
  risk_computed_at: string | null;
  previous_risk_level: string | null;
}

/** Teacher panel payload in snake_case as the backend sends it. */
interface WireTeacherPanel {
  course_id: string;
  students: WireStudentSummary[];
  risk_distribution: Record<string, number>;
  course_approval_rate: number | null;
  freshness: null;
  lives_config: WireLivesConfig | null;
}

function wireStudent(overrides: Partial<WireStudentSummary> = {}): WireStudentSummary {
  return {
    course_id: 'CURS-1',
    student_id: 'student-1',
    last_activity_at: '2026-10-20T10:00:00Z',
    attempts: 10,
    passed: 6,
    failed: 4,
    lives_exhausted: 0,
    current_lives: 3,
    risk_level: 'GREEN',
    risk_factors: null,
    risk_computed_at: '2026-10-21T10:00:00Z',
    previous_risk_level: null,
    ...overrides,
  };
}

function wirePanel(overrides: Partial<WireTeacherPanel> = {}): WireTeacherPanel {
  return {
    course_id: 'CURS-1',
    students: [wireStudent()],
    risk_distribution: { GREEN: 1 },
    course_approval_rate: 60,
    freshness: null,
    lives_config: {
      initial_lives: 3,
      max_lives: 5,
      source: 'COHORT',
    },
    ...overrides,
  };
}

/**
 * Cross-testing of S3-34 (BE #205) and S3-35 (Bruno, FE #1080) from the wire to the screen:
 * the TeacherPanelPageComponent fed with the real caseConverterInterceptor and the real
 * TeacherPanelService, receiving snake_case JSON payloads with lives_config and current_lives.
 * Verifies that hearts, "+N" badges, assistive text and global source notes render correctly.
 */
describe('TeacherPanelPageComponent lives with hearts from the wire (S3-34, S3-35)', () => {
  let fixture: ComponentFixture<TeacherPanelPageComponent>;
  let httpTesting: HttpTestingController;

  function flushBackground(): void {
    httpTesting
      .match(req => req.url.startsWith('/api/course/course-cohorts/'))
      .forEach(req =>
        req.flush({
          id: 'CURS-1',
          course_base_name: 'Programación IV',
          status: 'ACTIVE',
          start_date: '2026-08-01',
          end_date: '2026-12-01',
          content: [{ id: 'CURS-1', course_base_name: 'Programación IV' }],
          total_elements: 1,
        }),
      );
    httpTesting
      .match(req => req.url.startsWith('/api/backoffice/reports/health/freshness'))
      .forEach(req => req.flush([]));
    httpTesting
      .match(req => req.url.startsWith('/api/users/profile/'))
      .forEach(req => {
        const id = req.request.url.replace('/api/users/profile/', '');
        req.flush({
          id,
          first_names: 'Estudiante',
          last_names: id,
          email: `${id}@frc.utn.edu.ar`,
          role: 'STUDENT',
          account_status: 'ACTIVE',
          legajo: `L-${id}`,
        });
      });
  }

  async function renderWith(panel: WireTeacherPanel): Promise<void> {
    TestBed.configureTestingModule({
      imports: [TeacherPanelPageComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        // The page reads both to offer the courses the overview already knows. `BackofficeStatus`
        // is provided by the admin shell (one instance shared with the counters in the navigation),
        // so a standalone mount has to stub it; `KpiDashboard` is root-provided, but its resource
        // would request the platform KPIs and leave the test with an open request.
        { provide: BackofficeStatusService, useValue: { alerts: signal([]) } },
        { provide: KpiDashboardService, useValue: { courseKpis: signal([]) } },
      ],
    });
    // The hearts are about the student table: the report engine blocks have their own specs.
    withoutCourseInsights();
    httpTesting = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TeacherPanelPageComponent);
    fixture.componentRef.setInput('courseId', 'CURS-1');
    fixture.detectChanges();
    flushBackground();

    const req = httpTesting.expectOne('/api/backoffice/reports/courses/CURS-1/teacher');
    req.flush(panel);

    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
    flushBackground();
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  afterEach(() => {
    flushBackground();
    httpTesting.verify();
  });

  function heartsComponents(): DebugElement[] {
    return fixture.debugElement.queryAll(By.directive(TeacherPanelLivesHeartsComponent));
  }

  function hostOf(element: DebugElement): HTMLElement {
    return element.nativeElement as HTMLElement;
  }

  it('render_cohortSourceWithNormalLives_drawsHeartsFromSnakeCaseWire', async () => {
    // GIVEN: wire response with 3 current lives and 5 max lives configured for the cohort
    await renderWith(
      wirePanel({
        lives_config: {
          initial_lives: 3,
          max_lives: 5,
          source: 'COHORT',
        },
        students: [wireStudent({ student_id: 'student-normal', current_lives: 3 })],
      }),
    );

    // WHEN
    const heartsList = heartsComponents();
    expect(heartsList.length).toBe(1);

    const heartsEl = heartsList[0];
    const icons = heartsEl
      .queryAll(By.directive(GenericIcon))
      .map(icon => (icon.componentInstance as GenericIcon).name());

    // THEN: 3 full hearts and 2 empty hearts are rendered
    expect(icons).toEqual(['heart', 'heart', 'heart', 'heart-empty', 'heart-empty']);

    // AND: assistive text reads the exact sentence for the group
    const spoken = hostOf(heartsEl).querySelector('.tpi-sr-only')?.textContent?.trim();
    expect(spoken).toBe('3 de 5 vidas');

    // AND: no extra badge is displayed
    expect(hostOf(heartsEl).querySelector('.extra')).toBeNull();

    // AND: no fallback note is shown because the source is the cohort's own PAR-12
    const note = (fixture.nativeElement as HTMLElement).querySelector('.lives-note');
    expect(note).toBeNull();
  });

  it('render_studentWithExtraLives_drawsMaxHeartsAndPlusBadge', async () => {
    // GIVEN: max lives is 3, but the student currently has 5 lives (e.g. PAR-12 was lowered)
    await renderWith(
      wirePanel({
        lives_config: {
          initial_lives: 3,
          max_lives: 3,
          source: 'COHORT',
        },
        students: [wireStudent({ student_id: 'student-extra', current_lives: 5 })],
      }),
    );

    // WHEN
    const heartsList = heartsComponents();
    expect(heartsList.length).toBe(1);

    const heartsEl = heartsList[0];
    const icons = heartsEl
      .queryAll(By.directive(GenericIcon))
      .map(icon => (icon.componentInstance as GenericIcon).name());

    // THEN: exactly 3 full hearts are drawn (the maximum)
    expect(icons).toEqual(['heart', 'heart', 'heart']);

    // AND: extra lives are rendered in the "+2" badge
    const extra = hostOf(heartsEl).querySelector('.extra')?.textContent?.trim();
    expect(extra).toBe('+2');

    // AND: assistive text says the total and the extra
    const spoken = hostOf(heartsEl).querySelector('.tpi-sr-only')?.textContent?.trim();
    expect(spoken).toBe('5 vidas, 2 más que el máximo de 3');
  });

  it('render_studentWithZeroLives_drawsAllHeartsEmpty', async () => {
    // GIVEN: student has 0 lives remaining out of a maximum of 4
    await renderWith(
      wirePanel({
        lives_config: {
          initial_lives: 3,
          max_lives: 4,
          source: 'COHORT',
        },
        students: [wireStudent({ student_id: 'student-zero', current_lives: 0 })],
      }),
    );

    // WHEN
    const heartsList = heartsComponents();
    expect(heartsList.length).toBe(1);

    const heartsEl = heartsList[0];
    const icons = heartsEl
      .queryAll(By.directive(GenericIcon))
      .map(icon => (icon.componentInstance as GenericIcon).name());

    // THEN: all 4 hearts are empty
    expect(icons).toEqual(['heart-empty', 'heart-empty', 'heart-empty', 'heart-empty']);

    // AND: assistive text reads 0 out of 4
    const spoken = hostOf(heartsEl).querySelector('.tpi-sr-only')?.textContent?.trim();
    expect(spoken).toBe('0 de 4 vidas');
  });

  it('render_globalFallbackSource_displaysGlobalLivesNote', async () => {
    // GIVEN: cohort without own PAR-12, falling back to GLOBAL configuration (2/4)
    await renderWith(
      wirePanel({
        lives_config: {
          initial_lives: 2,
          max_lives: 4,
          source: 'GLOBAL',
        },
        students: [wireStudent({ student_id: 'student-global', current_lives: 2 })],
      }),
    );

    // WHEN
    const host = fixture.nativeElement as HTMLElement;
    const note = host.querySelector('.lives-note')?.textContent?.trim();

    // THEN: the explanatory note about the global fallback is rendered
    expect(note).toContain(
      'Las vidas siguen la configuración general de la plataforma: este curso no tiene una propia.',
    );
  });
});
