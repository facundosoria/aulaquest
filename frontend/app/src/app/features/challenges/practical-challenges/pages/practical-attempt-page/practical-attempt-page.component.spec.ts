import { Component, input, signal } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, UrlTree, convertToParamMap, provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { authInterceptor } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import {
  InlineAttemptViewWire,
  InlineResultWire,
  LineRange,
} from '../../data-access/inline-attempt.models';
import { ChallengeType, ResolutionMode } from '../../data-access/practical-challenges.models';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { provideChallengeRetestStub } from '../../retest/data-access/challenge-retest.testing';
import { AttemptEntryComponent } from '../attempt-entry/attempt-entry.component';
import { SqlAttemptComponent } from '../sql-attempt/sql-attempt.component';

import {
  ACTIVATION_PENDING_CODE,
  ACTIVATION_RETRY_DEFAULT_MS,
  ACTIVATION_RETRY_MAX_MS,
  AUTOSAVE_DELAY_MS,
  BROWSER_ATTEMPT_POLL_MS,
  MAX_ACTIVATION_POLLS,
  MAX_BROWSER_ATTEMPT_POLLS,
  MAX_RESULT_POLLS,
  RESULT_POLL_INTERVAL_MS,
  PracticalAttemptPageComponent,
} from './practical-attempt-page.component';

const ATTEMPT = 'attempt-1';
const BASE = `/api/practical-challenge/attempts/${ATTEMPT}`;

@Component({ selector: 'app-attempt-entry', template: 'launch page' })
class EntryStub {
  readonly starting = input(false);
  readonly keepLaunch = input(false);
  readonly attemptId = input<string>();
  readonly attemptResource = input<unknown>();
  readonly challengeResource = input<unknown>();
}

@Component({ selector: 'app-sql-attempt', template: 'sql workspace' })
class SqlStub {
  readonly attemptId = input<string>();
  readonly summaryLink = input<unknown>(null);
  readonly result = signal<unknown>(undefined);
  readonly saveThen = vi.fn((leave: () => void) => leave());
}

@Component({ template: 'login page' })
class LoginStub {}

const bugHunting = (overrides: Partial<InlineAttemptViewWire> = {}): InlineAttemptViewWire => ({
  attempt_id: ATTEMPT,
  challenge_id: 'challenge-1',
  challenge_type: ChallengeType.BugHunting,
  title: 'Encontrá el error',
  statement: 'La suma no incluye el último elemento.',
  source: 'int total = 0;\nfor (int i = 0; i < n - 1; i++) {\n  total += a[i];\n}\n',
  line_count: 4,
  blanks: [],
  answer: { bug_ranges: [], blanks: {} },
  revision: 0,
  saved_at: null,
  status: 'IN_PROGRESS',
  deadline: null,
  submitted_at: null,
  ...overrides,
});

describe('PracticalAttemptPageComponent', () => {
  let fixture: ComponentFixture<PracticalAttemptPageComponent>;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;
  const toast = { error: vi.fn(), success: vi.fn(), info: vi.fn() };

  beforeEach(() => {
    toast.success.mockClear();
    toast.info.mockClear();
    toast.error.mockClear();
    TestBed.configureTestingModule({
      imports: [PracticalAttemptPageComponent],
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([{ path: 'platform/login', component: LoginStub }]),
        provideChallengeRetestStub(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: ToastService, useValue: toast },
      ],
    });
    TestBed.overrideComponent(PracticalAttemptPageComponent, {
      remove: { imports: [AttemptEntryComponent, SqlAttemptComponent] },
      add: { imports: [EntryStub, SqlStub] },
    });
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PracticalAttemptPageComponent);
    fixture.componentRef.setInput('attemptId', ATTEMPT);
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
    // The page reads the course only to name its breadcrumb; most tests never look at it.
    http
      .match(req => req.url.includes('/course-cohorts/'))
      .filter(req => !req.cancelled)
      .forEach(req => req.flush({}));
    http
      .match(req => req.url.includes('/practical-challenge/challenges/'))
      .filter(req => !req.cancelled)
      .forEach(req => req.flush({}));
    http.verify();
  });

  const load = async (view: InlineAttemptViewWire): Promise<void> => {
    fixture.detectChanges();
    http.expectOne(BASE).flush(attemptDetail());
    await settle();
    http.expectOne(`${BASE}/inline`).flush(view);
    await settle();
  };

  const attemptDetail = (
    mode: ResolutionMode = ResolutionMode.Inline,
    attemptId = ATTEMPT,
  ): Record<string, string> => ({
    id: attemptId,
    practical_challenge_id: 'challenge-1',
    challenge_title: 'Encontrá el error',
    statement: 'La suma no incluye el último elemento.',
    status: 'IN_PROGRESS',
    resolution_mode: mode,
    creation_datetime: '2026-10-14T12:00:00Z',
  });

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 4; round++) {
      fixture.detectChanges();
      await Promise.resolve();
    }
    fixture.detectChanges();
  };

  /** The line numbers of the bug marker, one button per line. */
  const lineButtons = (): HTMLButtonElement[] =>
    Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>(
        'app-bug-line-marker button[data-line]',
      ),
    );

  /** Double clicks a line number: the browser sends two clicks of one burst. */
  const doubleClick = (button: HTMLElement): void => {
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 2 }));
  };

  const buttonWithText = (text: string): HTMLElement => {
    const button = Array.from(elementOf(fixture).querySelectorAll<HTMLElement>('button')).find(
      element => element.textContent?.includes(text),
    );
    if (!button) throw new Error(`No button with text ${text}`);
    return button;
  };

  it('keeps the same launch view while the provisional route receives its real attempt', async () => {
    fixture.componentRef.setInput('attemptId', 'pending');
    fixture.detectChanges();
    const launch = elementOf(fixture).querySelector('app-attempt-entry');
    expect(launch).not.toBeNull();
    http.expectNone('/api/practical-challenge/attempts/pending');
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('app-attempt-entry')).toBe(launch);
    http.expectOne(BASE).flush(attemptDetail(ResolutionMode.Workspace));
    await settle();
    expect(elementOf(fixture).querySelector('app-attempt-entry')).toBe(launch);
  });

  it('still opens an inline attempt after the provisional route receives its identity', async () => {
    fixture.componentRef.setInput('attemptId', 'pending');
    fixture.detectChanges();
    fixture.componentRef.setInput('attemptId', ATTEMPT);
    fixture.detectChanges();
    http.expectOne(BASE).flush(attemptDetail(ResolutionMode.Inline));
    await settle();
    http.expectOne(`${BASE}/inline`).flush(bugHunting());
    await settle();
    expect(elementOf(fixture).querySelector('app-attempt-entry')).toBeNull();
    expect(textOf(fixture)).toContain('Encontrá el error');
  });

  /** Marks lines through the workbench, as the student does. */
  const mark = (...ranges: LineRange[]): void => {
    const page = fixture.componentInstance;
    page.updateAnswer({ ...page.answer(), bugRanges: ranges });
  };

  const graded = (attemptId = ATTEMPT): InlineResultWire => ({
    attempt_id: attemptId,
    status: 'GRADED',
    quality: 100,
    items: [],
  });

  it('opens the attempt entry for a workspace attempt, without probing the inline endpoint', async () => {
    fixture.detectChanges();
    http.expectOne(BASE).flush(attemptDetail(ResolutionMode.Workspace));
    await settle();

    expect(textOf(fixture)).toContain('launch page');
    http.expectNone(`${BASE}/inline`);
  });

  it('still opens the attempt entry if an inline attempt answers not-inline', async () => {
    fixture.detectChanges();
    http.expectOne(BASE).flush(attemptDetail());
    await settle();
    http
      .expectOne(`${BASE}/inline`)
      .flush(
        { type: 'https://tpi.utn.frc/errors/not-inline-attempt', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
    await settle();

    expect(textOf(fixture)).toContain('launch page');
  });

  describe('opening a challenge solved in the browser', () => {
    const CHALLENGE = '/api/practical-challenge/challenges/challenge-1';
    const notFound = (): void =>
      http
        .expectOne(BASE)
        .flush(
          { type: 'https://tpi.utn.frc/errors/attempt-not-found', status: 404 },
          { status: 404, statusText: 'Not Found' },
        );

    /** The route names the challenge being opened, as the opening navigation does. */
    const openingChallenge = (): void => {
      vi.spyOn(TestBed.inject(ActivatedRoute).snapshot, 'queryParamMap', 'get').mockReturnValue(
        convertToParamMap({ desafioId: 'challenge-1' }),
      );
    };

    it('shows its own loading instead of the desktop launch view while the Motor answers', async () => {
      const handoff = TestBed.inject(PracticalLaunchHandoff);
      handoff.begin('challenge-1', { retry: vi.fn(), leave: vi.fn() });
      fixture.componentRef.setInput('attemptId', 'pending');
      fixture.detectChanges();
      http.expectOne(CHALLENGE).flush({ id: 'challenge-1', type: ChallengeType.BugHunting });
      await settle();

      expect(textOf(fixture)).toContain('Preparando tu intento');
      expect(elementOf(fixture).querySelector('app-attempt-entry')).toBeNull();

      // A refused opening goes back to the launch view, which explains it and retries it.
      handoff.fail('El desafío no está disponible.');
      await settle();
      expect(textOf(fixture)).toContain('launch page');
    });

    it('keeps the desktop launch view for a challenge solved in the desktop app', async () => {
      TestBed.inject(PracticalLaunchHandoff).begin('challenge-1', {
        retry: vi.fn(),
        leave: vi.fn(),
      });
      fixture.componentRef.setInput('attemptId', 'pending');
      fixture.detectChanges();
      http.expectOne(CHALLENGE).flush({ id: 'challenge-1', type: ChallengeType.SqlQuery });
      await settle();

      expect(textOf(fixture)).toContain('launch page');
    });

    it('waits while Practical registers the attempt, then opens it in the browser', async () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      openingChallenge();
      fixture.detectChanges();
      notFound();
      http.expectOne(CHALLENGE).flush({ id: 'challenge-1', type: ChallengeType.BugHunting });
      await settle();

      expect(textOf(fixture)).toContain('Preparando tu intento');
      expect(textOf(fixture)).not.toContain('launch page');

      vi.advanceTimersByTime(BROWSER_ATTEMPT_POLL_MS);
      await settle();
      http.expectOne(BASE).flush(attemptDetail());
      await settle();
      http.expectOne(`${BASE}/inline`).flush(bugHunting());
      await settle();

      expect(textOf(fixture)).toContain('La suma no incluye el último elemento.');
      expect(textOf(fixture)).not.toContain('launch page');
    });

    it('hands the page to the attempt entry when Practical never registers the attempt', async () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      openingChallenge();
      fixture.detectChanges();
      notFound();
      http.expectOne(CHALLENGE).flush({ id: 'challenge-1', type: ChallengeType.BugHunting });
      await settle();
      for (let read = 0; read < MAX_BROWSER_ATTEMPT_POLLS; read++) {
        vi.advanceTimersByTime(BROWSER_ATTEMPT_POLL_MS);
        await settle();
        notFound();
        await settle();
      }

      // The entry reads the Motor and explains a technical end of the opening.
      expect(textOf(fixture)).toContain('launch page');
    });
  });

  describe('an attempt the Motor opened asynchronously', () => {
    /** Practical's answer while the Motor has not activated the attempt yet. */
    const flushActivationPending = (): void => {
      http.expectOne(`${BASE}/inline`).flush(
        {
          type: 'https://tpi.utn.frc/errors/workspace-activation-pending',
          status: 409,
          title: 'Activation pending',
          code: ACTIVATION_PENDING_CODE,
          params: { retry_after_seconds: 3 },
        },
        { status: 409, statusText: 'Conflict', headers: { 'Retry-After': '3' } },
      );
    };

    it('keeps the loading while the Motor activates it, then opens it with its deadline', async () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      fixture.detectChanges();
      http.expectOne(BASE).flush(attemptDetail());
      await settle();
      flushActivationPending();
      await settle();

      expect(textOf(fixture)).toContain('Preparando tu intento');
      expect(textOf(fixture)).not.toContain('No se pudo cargar el intento');
      expect(toast.error).not.toHaveBeenCalled();
      http.expectNone(`${BASE}/inline`);

      vi.advanceTimersByTime(ACTIVATION_RETRY_DEFAULT_MS);
      await settle();
      flushActivationPending();
      await settle();
      expect(textOf(fixture)).toContain('Preparando tu intento');

      vi.advanceTimersByTime(ACTIVATION_RETRY_DEFAULT_MS);
      await settle();
      http
        .expectOne(`${BASE}/inline`)
        .flush(bugHunting({ deadline: new Date(Date.now() + 5_400_000).toISOString() }));
      await settle();

      expect(textOf(fixture)).toContain('La suma no incluye el último elemento.');
      expect(textOf(fixture)).not.toContain('Preparando tu intento');
      expect(fixture.componentInstance.view()?.deadline).not.toBeNull();
    });

    it('offers a manual retry when the activation outlasts the automatic reads', async () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      fixture.detectChanges();
      http.expectOne(BASE).flush(attemptDetail());
      await settle();
      flushActivationPending();
      await settle();
      for (let read = 0; read < MAX_ACTIVATION_POLLS; read++) {
        vi.advanceTimersByTime(ACTIVATION_RETRY_DEFAULT_MS);
        await settle();
        flushActivationPending();
        await settle();
      }

      expect(textOf(fixture)).toContain('Tu intento todavía se está preparando');
      expect(textOf(fixture)).not.toContain('No se pudo cargar el intento');
      vi.advanceTimersByTime(ACTIVATION_RETRY_MAX_MS);
      await settle();
      http.expectNone(`${BASE}/inline`);

      buttonWithText('Reintentar').click();
      await settle();
      http.expectOne(BASE).flush(attemptDetail());
      await settle();
      http.expectOne(`${BASE}/inline`).flush(bugHunting());
      await settle();
      expect(textOf(fixture)).toContain('La suma no incluye el último elemento.');
    });

    it('still shows a real failure of the inline read as an error', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(attemptDetail());
      await settle();
      http
        .expectOne(`${BASE}/inline`)
        .flush(
          { type: 'https://tpi.utn.frc/errors/internal', status: 500, code: 'PRACTICAL_INTERNAL' },
          { status: 500, statusText: 'Server Error' },
        );
      await settle();

      expect(textOf(fixture)).toContain('No se pudo cargar el intento');
      expect(textOf(fixture)).not.toContain('Preparando tu intento');
    });
  });

  it('opens the SQL workspace for an SQL attempt, which reads its own result', async () => {
    await load(bugHunting({ challenge_type: ChallengeType.SqlQuery, status: 'SUBMITTED' }));

    expect(textOf(fixture)).toContain('sql workspace');
    expect(textOf(fixture)).not.toContain('Encontrá el error');
    http.expectNone(`${BASE}/inline/result`);
  });

  it('takes an SQL attempt as settled once its own screen has the grade', async () => {
    await load(bugHunting({ challenge_type: ChallengeType.SqlQuery, status: 'SUBMITTED' }));
    const sql = fixture.debugElement.query(element => element.name === 'app-sql-attempt')
      .componentInstance as SqlStub;

    expect(fixture.componentInstance.settled()).toBe(false);
    sql.result.set({ quality: 100 });

    expect(fixture.componentInstance.settled()).toBe(true);
  });

  it('says SQL challenges are switched off when the inline read answers it', async () => {
    fixture.detectChanges();
    http.expectOne(BASE).flush(attemptDetail());
    await settle();
    http.expectOne(`${BASE}/inline`).flush(
      {
        type: 'https://tpi.utn.frc/errors/unsupported-language',
        status: 422,
        params: { language: 'SQL' },
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await settle();

    expect(textOf(fixture)).toContain('Los desafíos SQL no están habilitados');
  });

  describe('when the attempt detail does not say how it is solved (practical does not send it)', () => {
    const withoutMode = (): Record<string, string> => {
      const detail = attemptDetail();
      delete detail['resolution_mode'];
      return detail;
    };

    it('asks the inline endpoint and solves an inline attempt in the browser', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(withoutMode());
      await settle();
      http.expectOne(`${BASE}/inline`).flush(bugHunting());
      await settle();

      expect(textOf(fixture)).not.toContain('launch page');
      expect(lineButtons().length).toBe(4);
    });

    it('opens the attempt entry when the inline endpoint answers not-inline', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(withoutMode());
      await settle();
      http
        .expectOne(`${BASE}/inline`)
        .flush(
          { type: 'https://tpi.utn.frc/errors/not-inline-attempt', status: 409 },
          { status: 409, statusText: 'Conflict' },
        );
      await settle();

      expect(textOf(fixture)).toContain('launch page');
    });
  });

  it('shows the challenge in the workbench, with its steps, statement and code', async () => {
    await load(bugHunting());

    const text = textOf(fixture);
    expect(text).toContain('Encontrar el bug · Resolución');
    expect(text).toContain('Encontrá el error');
    expect(text).toContain('Leé la consigna');
    expect(text).toContain('La suma no incluye el último elemento.');
    expect(text).toContain('En curso');
    expect(lineButtons().map(button => button.textContent?.trim())).toEqual(['1', '2', '3', '4']);
  });

  it('marks a block with a click on its first and last lines, and autosaves it', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    lineButtons()[1].click();
    fixture.detectChanges();
    lineButtons()[2].click();
    fixture.detectChanges();
    expect(lineButtons()[1].getAttribute('aria-pressed')).toBe('true');
    expect(lineButtons()[2].getAttribute('aria-pressed')).toBe('true');
    expect(fixture.componentInstance.answer().bugRanges).toEqual([{ from: 2, to: 3 }]);

    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    const save = http.expectOne(`${BASE}/answer`);
    expect(save.request.method).toBe('PUT');
    expect(save.request.body).toEqual({
      revision: 0,
      bug_ranges: [{ from: 2, to: 3 }],
      blanks: {},
    });
    save.flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Respuesta guardada.');
  });

  it('debounces the autosave: edits close together are saved once, 2 s after the last one', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    expect(AUTOSAVE_DELAY_MS).toBe(2000);
    doubleClick(lineButtons()[0]);
    fixture.detectChanges();
    vi.advanceTimersByTime(1500);
    http.expectNone(`${BASE}/answer`);

    doubleClick(lineButtons()[2]);
    fixture.detectChanges();
    vi.advanceTimersByTime(1500);
    http.expectNone(`${BASE}/answer`);

    vi.advanceTimersByTime(500);
    const save = http.expectOne(`${BASE}/answer`);
    expect(save.request.body).toEqual({
      revision: 0,
      bug_ranges: [
        { from: 1, to: 1 },
        { from: 3, to: 3 },
      ],
      blanks: {},
    });
    save.flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });
  });

  it('asks to mark a line before reviewing an empty answer', async () => {
    await load(bugHunting());

    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Marcá al menos una línea antes de entregar.');
    expect(textOf(fixture)).not.toContain('Revisá tu respuesta');
  });

  it('reviews the answer, submits it and shows the grade in place', async () => {
    await load(bugHunting({ answer: { bug_ranges: [{ from: 2, to: 2 }] }, revision: 1 }));

    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Revisá tu respuesta');
    expect(textOf(fixture)).toContain('Líneas marcadas (1): 2.');
    expect(textOf(fixture)).toContain('Después de entregar no vas a poder cambiarla');
    buttonWithText('Sí, entregar').click();
    http.expectOne(`${BASE}/answer/submit`).flush({
      attempt_id: ATTEMPT,
      status: 'GRADED',
      quality: 100,
      submitted_at: '2026-10-14T12:00:00Z',
      items: [{ item_id: 'bugs', correct: true }],
    });
    await settle();

    const text = textOf(fixture);
    expect(text).toContain('Respuesta entregada: 100/100');
    expect(text).toContain('Encontraste exactamente los bugs.');
    expect(text).toContain('Entregado');
    expect(navigate).not.toHaveBeenCalled();
    expect(lineButtons().every(button => button.disabled)).toBe(true);
    const back = elementOf(fixture).querySelector<HTMLAnchorElement>('a[href="/courses"]');
    expect(back?.textContent).toContain('Volver a la unidad');
  });

  it('links back to the roadmap unit the attempt was opened from', async () => {
    // The roadmap opens the attempt with its course and unit as query params.
    await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
    await load(bugHunting({ answer: { bug_ranges: [{ from: 2, to: 2 }] }, revision: 1 }));

    fixture.componentInstance.submit();
    http.expectOne(`${BASE}/answer/submit`).flush({
      attempt_id: ATTEMPT,
      status: 'GRADED',
      quality: 0,
      submitted_at: '2026-10-14T12:00:00Z',
      items: [{ item_id: 'bugs', correct: false }],
    });
    await settle();

    expect(textOf(fixture)).toContain('Las líneas que marcaste no coinciden con los bugs.');
    expect(elementOf(fixture).querySelector('a[href="/roadmap/play/c-1/s-1"]')).not.toBeNull();
  });

  describe('way back to the roadmap while solving', () => {
    const backButton = (): HTMLElement | undefined =>
      Array.from(elementOf(fixture).querySelectorAll<HTMLElement>('.back-bar button')).find(
        button => button.textContent?.includes('Volver al roadmap'),
      );

    it('offers it while the attempt is solved and goes back to the unit it came from', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting());

      backButton()?.click();

      expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c-1', 's-1']);
    });

    it('names the course and goes back to its page when the attempt was opened from there', async () => {
      const router = TestBed.inject(Router);
      await router.navigateByUrl(
        `/?returnUrl=${encodeURIComponent('/courses/c-1/general?sectionId=s-1')}`,
      );
      await load(bugHunting());
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const button = Array.from(
        elementOf(fixture).querySelectorAll<HTMLElement>('.back-bar button'),
      ).find(candidate => candidate.textContent?.includes('Volver al curso'));

      button?.click();

      expect(button).toBeDefined();
      expect(router.serializeUrl(navigateByUrl.mock.calls[0]?.[0] as UrlTree)).toBe(
        '/courses/c-1/general?sectionId=s-1',
      );
    });

    it('does not offer it when the attempt was not opened from a course', async () => {
      await load(bugHunting());

      expect(backButton()).toBeUndefined();
    });

    it('saves the last edits before leaving, and leaves once they are saved', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      mark({ from: 2, to: 2 });
      fixture.detectChanges();

      backButton()?.click();
      const save = http.expectOne(`${BASE}/answer`);
      expect(navigate).not.toHaveBeenCalled();
      save.flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });

      expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c-1', 's-1']);
    });

    it('stays on the attempt when the last edits cannot be saved', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      mark({ from: 2, to: 2 });
      fixture.detectChanges();

      backButton()?.click();
      http
        .expectOne(`${BASE}/answer`)
        .flush({ status: 500 }, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.saveState()).toBe('error');
    });

    it('retries an autosave that failed before leaving, instead of dropping the answer', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      mark({ from: 2, to: 2 });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      http
        .expectOne(`${BASE}/answer`)
        .flush({ status: 500 }, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();
      expect(fixture.componentInstance.saveState()).toBe('error');

      backButton()?.click();
      const retry = http.expectOne(`${BASE}/answer`);
      expect(navigate).not.toHaveBeenCalled();
      retry.flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });

      expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c-1', 's-1']);
    });

    it('sends a single save when the way back is clicked twice', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      mark({ from: 2, to: 2 });
      fixture.detectChanges();

      backButton()?.click();
      backButton()?.click();
      http.expectOne(`${BASE}/answer`).flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });

      http.expectNone(`${BASE}/answer`);
      expect(navigate).toHaveBeenCalledTimes(1);
    });

    it('leaves it to the workbench once the inline attempt is submitted', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting({ status: 'SUBMITTED', submitted_at: '2026-10-14T12:00:00Z' }));
      http.expectOne(`${BASE}/inline/result`).flush({
        attempt_id: ATTEMPT,
        status: 'GRADED',
        quality: 100,
        items: [{ item_id: 'bugs', correct: true }],
      });
      await settle();

      expect(backButton()).toBeUndefined();
      expect(elementOf(fixture).querySelector('a[href="/roadmap/play/c-1/s-1"]')).not.toBeNull();
    });

    it('asks an SQL attempt to save its script before leaving', async () => {
      await TestBed.inject(Router).navigateByUrl('/?courseId=c-1&sectionId=s-1');
      await load(bugHunting({ challenge_type: ChallengeType.SqlQuery }));
      const sql = fixture.debugElement.query(element => element.name === 'app-sql-attempt')
        .componentInstance as SqlStub;

      backButton()?.click();

      expect(sql.saveThen).toHaveBeenCalledOnce();
      expect(navigate).toHaveBeenCalledWith(['/roadmap/play', 'c-1', 's-1']);
    });
  });

  it('shows an attempt that was already submitted, frozen and with its grade', async () => {
    await load(
      bugHunting({
        status: 'SUBMITTED',
        submitted_at: '2026-10-14T12:00:00Z',
        answer: { bug_ranges: [{ from: 3, to: 3 }] },
      }),
    );

    http.expectOne(`${BASE}/inline/result`).flush({
      attempt_id: ATTEMPT,
      status: 'GRADED',
      quality: 0,
      items: [{ item_id: 'bugs', correct: false }],
    });
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(toast.info).not.toHaveBeenCalled();
    expect(textOf(fixture)).toContain('Respuesta entregada: 0/100');
    expect(lineButtons()[2].getAttribute('aria-pressed')).toBe('true');
    expect(lineButtons().every(button => button.disabled)).toBe(true);
  });

  describe('one message per failure, on the page', () => {
    /** A problem+json failure the interceptor would toast unless the request opts out. */
    const failure = { type: '/problems/internal-error', title: 'Boom', status: 500 };
    const failed = { status: 500, statusText: 'Server Error' };

    it('shows a failed attempt read only in its callout', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(failure, failed);
      await settle();

      expect(textOf(fixture)).toContain('No se pudo cargar el intento');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('stops the page loading once the attempt read fails', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(failure, failed);
      await settle();

      expect(textOf(fixture)).not.toContain('Cargando el desafío…');
    });

    it('opens the launch entry when Practical does not expose the attempt yet', async () => {
      fixture.detectChanges();
      http
        .expectOne(BASE)
        .flush(
          { type: 'https://tpi.utn.frc/errors/attempt-not-found', status: 404 },
          { status: 404, statusText: 'Not Found' },
        );
      await settle();

      expect(textOf(fixture)).toContain('launch page');
      expect(textOf(fixture)).not.toContain('No se pudo cargar el intento');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('keeps the generic callout for an authentication failure, not a missing attempt', async () => {
      fixture.detectChanges();
      http
        .expectOne(BASE)
        .flush(
          { type: 'https://tpi.utn.frc/errors/not-authenticated', status: 401 },
          { status: 401, statusText: 'Unauthorized' },
        );
      await settle();

      expect(textOf(fixture)).toContain('No se pudo cargar el intento');
      expect(textOf(fixture)).not.toContain('launch page');
    });

    it('keeps the launch view when the challenge read of a workspace attempt fails', async () => {
      fixture.detectChanges();
      http.expectOne(BASE).flush(attemptDetail(ResolutionMode.Workspace));
      await settle();
      http.expectOne('/api/practical-challenge/challenges/challenge-1').flush(failure, failed);
      await settle();

      // A failed challenge read must not throw: the launch view takes over.
      expect(textOf(fixture)).toContain('launch page');
    });

    it('keeps the launch view when the opening challenge read answers forbidden', async () => {
      vi.spyOn(TestBed.inject(ActivatedRoute).snapshot, 'queryParamMap', 'get').mockReturnValue(
        convertToParamMap({ desafioId: 'challenge-1' }),
      );
      const withoutMode = (): Record<string, string> => {
        const detail = attemptDetail();
        delete detail['resolution_mode'];
        return detail;
      };
      fixture.detectChanges();
      http.expectOne(BASE).flush(withoutMode());
      await settle();
      for (const request of http.match('/api/practical-challenge/challenges/challenge-1')) {
        if (!request.cancelled) {
          request.flush(
            { type: 'https://tpi.utn.frc/errors/forbidden', status: 403 },
            { status: 403, statusText: 'Forbidden' },
          );
        }
      }
      // Without a resolution mode the page also probes the inline endpoint.
      for (const request of http.match(`${BASE}/inline`)) {
        if (!request.cancelled) {
          request.flush(
            { type: 'https://tpi.utn.frc/errors/not-inline-attempt', status: 409 },
            { status: 409, statusText: 'Conflict' },
          );
        }
      }
      await settle();

      expect(textOf(fixture)).toContain('launch page');
    });

    it('shows a failed autosave only in the save status', async () => {
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      mark({ from: 1, to: 1 });
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
      http.expectOne(`${BASE}/answer`).flush(failure, failed);
      fixture.detectChanges();

      expect(textOf(fixture)).toContain('No se pudo guardar');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('shows a failed delivery only in its callout', async () => {
      await load(bugHunting({ answer: { bug_ranges: [{ from: 2, to: 2 }] }, revision: 1 }));
      fixture.componentInstance.submit();
      http.expectOne(`${BASE}/answer/submit`).flush(failure, failed);
      fixture.detectChanges();
      http.expectOne(`${BASE}/inline`).flush(bugHunting());
      await settle();

      expect(textOf(fixture)).toContain('No se pudo entregar');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('shows a failed result read only in its callout', async () => {
      await load(bugHunting({ status: 'SUBMITTED' }));
      http.expectOne(`${BASE}/inline/result`).flush(failure, failed);
      await settle();

      expect(textOf(fixture)).toContain('No se pudo cargar el resultado');
      expect(toast.error).not.toHaveBeenCalled();
    });
  });

  it('reports a save made from another tab', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    doubleClick(lineButtons()[0]);
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    http
      .expectOne(`${BASE}/answer`)
      .flush(
        { type: 'https://tpi.utn.frc/errors/stale-answer', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Hay una versión más nueva');
  });

  it('answers the blanks of a code completion with a select of the options of each one', async () => {
    await load(
      bugHunting({
        challenge_type: ChallengeType.CodeCompletion,
        source: 'if ([[1]]) { max = a[i]; }',
        line_count: 1,
        blanks: [{ blank_id: 'cond', number: 1, options: ['a[i] > max', 'a[i] < max'] }],
      }),
    );
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    expect(textOf(fixture)).toContain('Elegí una opción en cada hueco del código.');
    const code = elementOf(fixture).querySelector('app-blank-answer-view .code');
    expect(code?.textContent).toContain('if (');
    expect(code?.textContent).not.toContain('[[1]]');
    const select = code?.querySelector<HTMLSelectElement>('generic-select select');
    if (!select) throw new Error('No select in the blank');
    expect(Array.from(select.options).map(option => option.textContent?.trim())).toEqual([
      'Hueco 1',
      'a[i] > max',
      'a[i] < max',
    ]);
    expect(select.labels?.[0]?.textContent).toContain('Hueco 1');

    select.value = 'a[i] > max';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('1 de 1 huecos');
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(http.expectOne(`${BASE}/answer`).request.body).toEqual({
      revision: 0,
      bug_ranges: [],
      blanks: { cond: 'a[i] > max' },
    });
  });

  it('lets the student write the blanks of a challenge without options', async () => {
    await load(
      bugHunting({
        challenge_type: ChallengeType.CodeCompletion,
        source: 'if ([[1]]) { max = a[i]; }',
        line_count: 1,
        blanks: [{ blank_id: 'cond', number: 1, kind: 'FREE_TEXT', options: [] }],
      }),
    );
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });

    expect(textOf(fixture)).toContain('Escribí el fragmento que falta en cada hueco.');
    expect(elementOf(fixture).querySelector('generic-select')).toBeNull();
    const code = elementOf(fixture).querySelector('app-blank-answer-view .code');
    expect(code?.textContent).toContain('if (');
    expect(code?.textContent).toContain(') { max = a[i]; }');
    expect(code?.textContent).not.toContain('[[1]]');
    const input = code?.querySelector<HTMLInputElement>('generic-input input');
    if (!input) throw new Error('No blank input in the code');
    expect(input.maxLength).toBe(500);
    expect(input.labels?.[0]?.textContent).toContain('Hueco 1');
    // The kit's inline field: compact, named by a visually hidden label, sized in characters.
    const field = input.closest<HTMLElement>('generic-input');
    expect(field?.classList).toContain('is-inline');
    expect(field?.style.getPropertyValue('--tpi-chars')).toBe('10');
    input.value = 'a[i] > max && a[i] > 0';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(field?.style.getPropertyValue('--tpi-chars')).toBe('24');
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

    expect(http.expectOne(`${BASE}/answer`).request.body).toEqual({
      revision: 0,
      bug_ranges: [],
      blanks: { cond: 'a[i] > max && a[i] > 0' },
    });
  });

  it('asks for every blank before the review, and marks each blank right or wrong once graded', async () => {
    await load(
      bugHunting({
        challenge_type: ChallengeType.CodeCompletion,
        source: 'int [[1]] = [[2]];',
        line_count: 1,
        blanks: [
          { blank_id: 'name', number: 1, options: ['x', 'y'] },
          { blank_id: 'value', number: 2, options: ['1', '2'] },
        ],
        answer: { bug_ranges: [], blanks: { name: 'x' } },
        revision: 1,
      }),
    );

    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Huecos sin responder: 1.');

    fixture.componentInstance.updateAnswer({
      bugRanges: [],
      blanks: { name: 'x', value: '2' },
    });
    fixture.detectChanges();
    buttonWithText('Revisar y entregar').click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Hueco 1: x');
    expect(textOf(fixture)).toContain('Hueco 2: 2');
    buttonWithText('Sí, entregar').click();
    http.expectOne(`${BASE}/answer`).flush({ revision: 2, saved_at: '2026-10-14T12:00:00Z' });
    http.expectOne(`${BASE}/answer/submit`).flush({
      attempt_id: ATTEMPT,
      status: 'GRADED',
      quality: 50,
      items: [
        { item_id: 'name', correct: true },
        { item_id: 'value', correct: false },
      ],
    });
    await settle();

    const text = textOf(fixture);
    expect(text).toContain('Respuesta entregada: 50/100');
    expect(text).toContain('Acertaste 1 de 2 huecos.');
    expect(text).toContain('Correcto');
    expect(text).toContain('Incorrecto');
  });

  it.each([0, 500])(
    'keeps the latest answer and retries saving before delivery after HTTP %s',
    async status => {
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      const page = fixture.componentInstance;
      mark({ from: 2, to: 3 });
      page.submit();
      http.expectOne(`${BASE}/answer`).flush({}, { status, statusText: 'Save failed' });
      http.expectNone(`${BASE}/answer/submit`);
      fixture.detectChanges();
      expect(page.answer().bugRanges).toEqual([{ from: 2, to: 3 }]);
      expect(page.submitting()).toBe(false);
      expect(textOf(fixture)).toContain('Conservamos tus cambios');
      page.submit();
      const retry = http.expectOne(`${BASE}/answer`);
      expect(retry.request.body).toEqual({
        revision: 0,
        bug_ranges: [{ from: 2, to: 3 }],
        blanks: {},
      });
      http.expectNone(`${BASE}/answer/submit`);
      retry.flush({ revision: 1, saved_at: '2026-10-14T12:00:00Z' });
      http
        .expectOne(`${BASE}/answer/submit`)
        .flush({ attempt_id: ATTEMPT, status: 'GRADED', quality: 100, items: [] });
    },
  );

  it('retries an autosave that failed before the student asked to submit', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const page = fixture.componentInstance;
    mark({ from: 1, to: 1 });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    http.expectOne(`${BASE}/answer`).flush({}, { status: 500, statusText: 'Save failed' });
    page.submit();
    http.expectNone(`${BASE}/answer/submit`);
    http.expectOne(`${BASE}/answer`).flush({ revision: 1 });
    http
      .expectOne(`${BASE}/answer/submit`)
      .flush({ attempt_id: ATTEMPT, status: 'GRADED', items: [] });
  });

  it.each(['deadline-passed', 'attempt-frozen'])(
    'still delivers the stored answer when saving reports %s',
    async slug => {
      await load(bugHunting());
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      const page = fixture.componentInstance;
      mark({ from: 1, to: 1 });
      page.submit();
      http
        .expectOne(`${BASE}/answer`)
        .flush({ type: '/problems/' + slug, status: 409 }, { status: 409, statusText: 'Closed' });
      http
        .expectOne(`${BASE}/answer/submit`)
        .flush({ attempt_id: ATTEMPT, status: 'GRADED', items: [] });
    },
  );

  it('does not deliver or overwrite an answer with a stale revision', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const page = fixture.componentInstance;
    mark({ from: 1, to: 1 });
    page.submit();
    http
      .expectOne(`${BASE}/answer`)
      .flush(
        { type: '/problems/stale-answer', status: 409 },
        { status: 409, statusText: 'Conflict' },
      );
    page.submit();
    mark({ from: 1, to: 2 });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    http.expectNone(`${BASE}/answer`);
    http.expectNone(`${BASE}/answer/submit`);
    expect(page.answer().bugRanges).toEqual([{ from: 1, to: 1 }]);
  });

  it('resets the grade and the expired state when the same page opens another attempt', async () => {
    await load(bugHunting());
    const page = fixture.componentInstance;
    page.submit();
    http.expectOne(`${BASE}/answer/submit`).flush(graded());
    page.onTimeUp();
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2' }));
    await settle();
    fixture.detectChanges();
    expect(page.result()).toBeUndefined();
    expect(page.timeUp()).toBe(false);
    expect(page.locked()).toBe(false);
    expect(textOf(fixture)).not.toContain('Respuesta entregada');
  });

  it('cancels the old autosave and does not carry its revision or pending delivery to the next attempt', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const page = fixture.componentInstance;
    mark({ from: 1, to: 1 });
    page.submit();
    const oldSave = http.expectOne(`${BASE}/answer`);
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2', revision: 7 }));
    await settle();
    fixture.detectChanges();
    expect(oldSave.cancelled).toBe(true);
    expect(page.revision()).toBe(7);
    expect(page.submitting()).toBe(false);
    mark({ from: 2, to: 2 });
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    const nextSave = http.expectOne('/api/practical-challenge/attempts/attempt-2/answer');
    expect(nextSave.request.body).toEqual({
      revision: 7,
      bug_ranges: [{ from: 2, to: 2 }],
      blanks: {},
    });
    nextSave.flush({ revision: 8 });
    http.expectNone(`${BASE}/answer/submit`);
    http.expectNone('/api/practical-challenge/attempts/attempt-2/answer/submit');
  });

  it('discards a pending autosave timer when the attempt changes', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    mark({ from: 1, to: 1 });
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2' }));
    await settle();
    fixture.detectChanges();
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    http.expectNone(`${BASE}/answer`);
    http.expectNone('/api/practical-challenge/attempts/attempt-2/answer');
  });

  it('cancels an old grade request when another attempt opens', async () => {
    await load(bugHunting({ status: 'SUBMITTED' }));
    const oldResult = http.expectOne(`${BASE}/inline/result`);
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2' }));
    await Promise.resolve();
    fixture.detectChanges();
    expect(oldResult.cancelled).toBe(true);
    expect(fixture.componentInstance.result()).toBeUndefined();
    expect(fixture.componentInstance.locked()).toBe(false);
  });

  it('cancels a pending submission response when another attempt opens', async () => {
    await load(bugHunting());
    fixture.componentInstance.submit();
    const oldSubmit = http.expectOne(`${BASE}/answer/submit`);
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2' }));
    await settle();
    fixture.detectChanges();
    expect(oldSubmit.cancelled).toBe(true);
    fixture.componentInstance.submit();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/answer/submit')
      .flush(graded('attempt-2'));
    expect(fixture.componentInstance.result()?.attemptId).toBe('attempt-2');
  });

  it('flushes pending edits before the client countdown locks the attempt', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    mark({ from: 2, to: 2 });
    fixture.componentInstance.onTimeUp();
    fixture.detectChanges();
    const save = http.expectOne(`${BASE}/answer`);
    expect(save.request.body).toEqual({
      revision: 0,
      bug_ranges: [{ from: 2, to: 2 }],
      blanks: {},
    });
    expect(fixture.componentInstance.locked()).toBe(true);
    save.flush({ revision: 1, saved_at: new Date().toISOString() });
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/answer`);
    http.expectNone(`${BASE}/answer/submit`);
    expect(textOf(fixture)).toContain('Respuesta entregada: 100/100');
  });

  it('polls for the server deadline freeze and shows the grade once it is graded', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    fixture.componentInstance.onTimeUp();
    fixture.detectChanges();
    expect(fixture.componentInstance.locked()).toBe(true);
    expect(textOf(fixture)).toContain('Se terminó el tiempo');
    http
      .expectOne(`${BASE}/inline/result`)
      .flush({ attempt_id: ATTEMPT, status: 'IN_PROGRESS', items: [] });
    await settle();
    fixture.detectChanges();
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    expect(fixture.componentInstance.result()?.quality).toBe(100);
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/inline/result`);
    http.expectNone(`${BASE}/answer/submit`);
  });

  it('offers a visible retry when reading a submitted result fails', async () => {
    await load(bugHunting({ status: 'SUBMITTED' }));
    http.expectOne(`${BASE}/inline/result`).flush({}, { status: 500, statusText: 'Offline' });
    await settle();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('No se pudo cargar el resultado');
    buttonWithText('Reintentar').click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    expect(fixture.componentInstance.resultUnavailable()).toBe(false);
    expect(textOf(fixture)).toContain('Respuesta entregada: 100/100');
  });

  it('stops automatic polling after an intermediate error and allows manual recovery', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    fixture.componentInstance.onTimeUp();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush({ attempt_id: ATTEMPT, status: 'IN_PROGRESS' });
    await settle();
    fixture.detectChanges();
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush({}, { status: 503, statusText: 'Unavailable' });
    await settle();
    fixture.detectChanges();
    expect(fixture.componentInstance.resultUnavailable()).toBe(true);
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS * MAX_RESULT_POLLS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/inline/result`);
    buttonWithText('Reintentar').click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    expect(fixture.componentInstance.resultUnavailable()).toBe(false);
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/inline/result`);
  });

  it('bounds result polling and lets the student retry after the backend takes longer', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    fixture.componentInstance.onTimeUp();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush({ attempt_id: ATTEMPT, status: 'IN_PROGRESS' });
    await settle();
    fixture.detectChanges();
    for (let poll = 0; poll < MAX_RESULT_POLLS; poll++) {
      vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
      fixture.detectChanges();
      http.expectOne(`${BASE}/inline/result`).flush({ attempt_id: ATTEMPT, status: 'IN_PROGRESS' });
      await settle();
      fixture.detectChanges();
    }
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/inline/result`);
    expect(textOf(fixture)).toContain('No se pudo cargar el resultado');
    buttonWithText('Reintentar').click();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    expect(fixture.componentInstance.result()?.quality).toBe(100);
  });

  it('reads the result immediately when an already-expired attempt opens', async () => {
    await load(bugHunting({ deadline: new Date(Date.now() - 1000).toISOString() }));
    fixture.detectChanges();
    expect(fixture.componentInstance.timeUp()).toBe(true);
    http.expectOne(`${BASE}/inline/result`).flush(graded());
    await settle();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('Respuesta entregada: 100/100');
  });

  it('cancels an expired attempt poll timer when another attempt opens', async () => {
    await load(bugHunting());
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    fixture.componentInstance.onTimeUp();
    fixture.detectChanges();
    http.expectOne(`${BASE}/inline/result`).flush({ attempt_id: ATTEMPT, status: 'IN_PROGRESS' });
    await settle();
    fixture.detectChanges();
    fixture.componentRef.setInput('attemptId', 'attempt-2');
    fixture.detectChanges();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2')
      .flush(attemptDetail(ResolutionMode.Inline, 'attempt-2'));
    await settle();
    http
      .expectOne('/api/practical-challenge/attempts/attempt-2/inline')
      .flush(bugHunting({ attempt_id: 'attempt-2' }));
    await settle();
    fixture.detectChanges();
    vi.advanceTimersByTime(RESULT_POLL_INTERVAL_MS);
    fixture.detectChanges();
    http.expectNone(`${BASE}/inline/result`);
    http.expectNone('/api/practical-challenge/attempts/attempt-2/inline/result');
    expect(fixture.componentInstance.locked()).toBe(false);
  });

  describe('breadcrumb hierarchy', () => {
    it('binds course breadcrumb when courseId query param is present', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      const compFixture = TestBed.createComponent(PracticalAttemptPageComponent);
      compFixture.componentRef.setInput('attemptId', ATTEMPT);
      compFixture.detectChanges();

      expect(bound).toBeDefined();
      // This second page asked for its own attempt; nothing here answers it.
      compFixture.destroy();
      http.match(() => true);
    });
  });
});
