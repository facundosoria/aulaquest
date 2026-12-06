import {
  HttpErrorResponse,
  HttpInterceptorFn,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { catchError, throwError } from 'rxjs';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import { EvidenceChallengeInfoComponent } from './evidence-challenge-info.component';

/** Like the auth interceptor: a problem+json answer reaches the screen as an `ApiError`. */
const problemInterceptor: HttpInterceptorFn = (req, next) =>
  next(req).pipe(
    catchError((error: unknown) => {
      const body = error instanceof HttpErrorResponse ? (error.error as unknown) : null;
      const problem = typeof body === 'object' && body !== null && 'type' in body ? body : null;
      return throwError(() => (problem ? new ApiError(problem as ProblemDetails, null) : error));
    }),
  );

describe('EvidenceChallengeInfoComponent', () => {
  let fixture: ComponentFixture<EvidenceChallengeInfoComponent>;
  let http: HttpTestingController;
  const url = (id = 'a1', tail = ''): string => `/api/practical-challenge/attempts/${id}${tail}`;
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([problemInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([]),
        EvidenceAttemptInfoService,
      ],
    });
    fixture = TestBed.createComponent(EvidenceChallengeInfoComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('attemptId', 'a1');
  });
  afterEach(() => {
    try {
      http.verify({ ignoreCancelled: true });
    } finally {
      fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  const answer = async (
    statement = 'Current instructions, not a historical snapshot.',
    statementFields: Record<string, unknown> = {},
  ): Promise<void> => {
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url()).flush({
      id: 'a1',
      challengeTitle: 'Versioned challenge',
      statement,
      ...statementFields,
    });
    http.expectOne(url('a1', '/correction')).flush({
      attemptId: 'a1',
      status: 'COMPLETED',
      quality: 0,
      dimensions: [
        { dimension: 'CORRECTNESS', state: 'COMPLETED', subScore: 0, weight: 80, contribution: 0 },
      ],
      rubric: null,
    });
    http
      .expectOne(url('a1', '/submission'))
      .flush({ attemptId: 'a1', submittedAt: '2026-10-20T12:00:00Z', filesAvailable: true });
    await settle();
  };

  it('says the statement is the one the student had when the attempt recorded it', async () => {
    await answer('Frozen instructions.', {
      statementFrozen: true,
      statementChallengeSha: 'a'.repeat(40),
    });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Consigna que tenía el alumno al empezar este intento.');
    expect(root.textContent).not.toContain('Consigna actual; puede diferir');
    expect(root.textContent).toContain('Frozen instructions.');
    expect(root.querySelector('generic-callout')).toBeNull();
  });

  it('warns that an attempt older than the snapshot shows the current statement', async () => {
    await answer('Current instructions.', { statementFrozen: false, statementChallengeSha: null });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Consigna actual; puede diferir');
    expect(root.querySelector('generic-callout')?.textContent).toContain(
      'es anterior al registro de la consigna',
    );
  });

  it('retains dimension score cards without weights or grading internals', async () => {
    await answer();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Versioned challenge');
    expect(root.textContent).toContain('Consigna actual; puede diferir');
    expect(root.textContent).toContain('Puntaje técnico sobre 100: 0');
    expect(root.querySelector('generic-callout')).toBeNull();
    expect(root.querySelector('app-dimension-breakdown')).not.toBeNull();
    expect(root.querySelector('app-dimension-breakdown')?.textContent).toContain('Correctitud');
    expect(root.querySelector('app-dimension-breakdown')?.textContent).not.toContain('Peso');
    expect(root.querySelector('app-dimension-breakdown')?.textContent).not.toContain(
      'Aporte a la calidad',
    );
    for (const selector of ['app-rubric-used', 'app-run-telemetry', 'app-findings-list']) {
      expect(root.querySelector(selector)).toBeNull();
    }
    expect(root.querySelector('generic-disclosure')).toBeNull();
    expect(root.textContent).not.toContain('Tu entrega');
    http.expectNone(req => req.url.includes('/workspace'));
  });

  it('sends the teacher to the review to read the code, comment it and grade it', async () => {
    fixture.componentRef.setInput('reviewQueryParams', {
      cohortId: 'cohort-1',
      studentId: 'u1',
      challengeId: 'c1',
      tab: 'technical',
    });
    await answer();
    const root = fixture.nativeElement as HTMLElement;
    const link = root.querySelector<HTMLAnchorElement>('a');
    expect(link?.getAttribute('href')).toBe(
      '/challenges/practical/attempts/a1/review?cohortId=cohort-1&studentId=u1&challengeId=c1&tab=technical',
    );
    expect(link?.textContent?.trim()).toBe('Ver entrega y corregir');
    expect(root.querySelector('generic-select, pre')).toBeNull();
    http.expectNone(url('a1', '/submission/files'));
  });

  it('shows the statement as a Markdown document in its own scrolling card', async () => {
    const fence = '`'.repeat(3);
    await answer(
      [
        '# Biblioteca',
        '',
        'Proyecto de ejemplo en Java 21 para probar el',
        'circuito completo de corrección.',
        '',
        '- préstamos',
        '- devoluciones',
        '',
        fence,
        'mvn verify',
        fence,
      ].join('\n'),
    );
    const root = fixture.nativeElement as HTMLElement;
    const markdown = root.querySelector('app-community-markdown');
    expect(markdown?.querySelector('h4')?.textContent).toContain('Biblioteca');
    expect(markdown?.querySelectorAll('li').length).toBe(2);
    expect(markdown?.querySelector('generic-code-block')?.textContent).toContain('mvn verify');
    expect(markdown?.textContent).not.toContain('# Biblioteca');
    // A written document: text wrapped by hand in the editor flows, it is not cut.
    expect(markdown?.querySelectorAll('br').length).toBe(0);
    expect(markdown?.querySelector('.markdown-html')?.classList.contains('is-document')).toBe(true);
    // It sits in its own card and scrolls there, reachable by keyboard and named for readers.
    const region = root.querySelector('generic-card .statement-scroll');
    expect(region?.getAttribute('role')).toBe('region');
    expect(region?.getAttribute('tabindex')).toBe('0');
    expect(region?.getAttribute('aria-label')).toBe('Consigna del desafío');
  });

  it('says there is no statement instead of leaving the space empty', async () => {
    await answer('');
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('app-community-markdown')).toBeNull();
    expect(root.textContent).toContain('No hay una consigna disponible.');
  });

  it('points to the Entrega tab when it is embedded in the review', async () => {
    fixture.componentRef.setInput('embedded', true);
    await answer();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('a')).toBeNull();
    expect(root.textContent).toContain('están en la pestaña Entrega');
  });

  it('shares summary and detail resources without repeating reads', async () => {
    fixture.componentRef.setInput('summaryOnly', true);
    await answer();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Resultado del intento');
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Consigna actual; puede diferir',
    );
    const detail = TestBed.createComponent(EvidenceChallengeInfoComponent);
    detail.componentRef.setInput('attemptId', 'a1');
    detail.detectChanges();
    await settle();
    http.expectNone(req => req.url.startsWith(url()));
    detail.destroy();
  });

  it('keeps source failures independent on attempt navigation', async () => {
    await answer();
    fixture.componentRef.setInput('attemptId', 'a2');
    await settle();
    http.expectOne(url('a2')).flush({}, { status: 503, statusText: 'Unavailable' });
    http.expectOne(url('a2', '/correction')).flush({}, { status: 404, statusText: 'Not found' });
    http
      .expectOne(url('a2', '/submission'))
      .flush({ attemptId: 'a2', submittedAt: '2026-10-21T12:00:00Z', filesAvailable: false });
    await settle();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).not.toContain('Versioned challenge');
    expect(root.textContent).toContain('No se pudo consultar el desafío');
    expect(root.textContent).toContain('Corrección no disponible');
    expect(root.textContent).toContain('21/10/2026 09:00');
  });

  it('explains a missing correction or delivery that arrives as a problem+json answer', async () => {
    const missing = (instance: string): ProblemDetails => ({
      type: '/problems/resource-not-found',
      title: 'Not found',
      status: 404,
      detail: 'Backend detail.',
      instance,
      requestId: 'request-1',
    });
    fixture.detectChanges();
    TestBed.tick();
    http.expectOne(url()).flush({ id: 'a1', challengeTitle: 'Versioned challenge', statement: '' });
    http
      .expectOne(url('a1', '/correction'))
      .flush(missing('/correction'), { status: 404, statusText: 'Not found' });
    http
      .expectOne(url('a1', '/submission'))
      .flush(missing('/submission'), { status: 404, statusText: 'Not found' });
    await settle();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Corrección no disponible');
    expect(root.textContent).toContain('Esto no indica que el alumno haya fallado');
    expect(root.textContent).toContain('Entrega no disponible');
    expect(root.textContent).not.toContain('No se pudo cargar esta información');
  });
});
