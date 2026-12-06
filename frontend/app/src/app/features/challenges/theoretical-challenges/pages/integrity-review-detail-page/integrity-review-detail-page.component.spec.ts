import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { WritableSignal, signal } from '@angular/core';
import { ActivatedRoute, ParamMap, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { IntegrityReviewDetail } from '../../data-access/integrity-review.models';
import { IntegrityReviewService } from '../../data-access/integrity-review.service';
import { IntegrityResolution } from '../../data-access/integrity-resolution.models';
import { ApiError } from '../../../../../core/models/problem-details.model';
import {
  IntegrityReviewDetailPageComponent,
  integrityContactErrorKey,
  resolutionErrorKey,
} from './integrity-review-detail-page.component';

describe('integrity rejection selection', () => {
  const raw = (status: number, body: Record<string, unknown>): HttpErrorResponse =>
    new HttpErrorResponse({ status, error: { status, ...body } });
  const wrapped = (status: number, body: Record<string, unknown>): ApiError =>
    new ApiError(
      {
        type: 'about:blank',
        status,
        title: '',
        detail: 'diagnostic',
        instance: '',
        requestId: '',
        params: {},
        ...body,
      },
      null,
    );
  it.each([raw, wrapped])(
    'separates a resolved alert from an unknown conflict in both HTTP representations',
    make => {
      const resolved = make(409, { code: 'THEORY_INTEGRITY_FLAG_RESOLVED' });
      const conflict = make(409, { code: 'CONFLICT', detail: 'la alerta ya fue resuelta' });
      expect(integrityContactErrorKey(resolved)).toBe('integrityContactUi.resolved');
      expect(resolutionErrorKey(resolved)).toBe('errors.byCode.THEORY_INTEGRITY_FLAG_RESOLVED');
      expect(integrityContactErrorKey(conflict)).toBe('integrityContactUi.conflict');
      expect(resolutionErrorKey(conflict)).toBe('integrityResolution.errors.conflict');
      expect(integrityContactErrorKey(make(403, {}))).toBe('integrityContactUi.forbidden');
      expect(resolutionErrorKey(make(403, {}))).toBe('integrityResolution.errors.forbidden');
      expect(integrityContactErrorKey(make(404, {}))).toBe('integrityContactUi.notAvailable');
      expect(resolutionErrorKey(make(404, {}))).toBe('integrityResolution.errors.notFound');
    },
  );
  it.each([raw, wrapped])(
    'uses field rules for validation and does not label every server failure uncertain',
    make => {
      expect(
        integrityContactErrorKey(
          make(400, {
            errors: [
              {
                field: 'message',
                code: 'VALIDATION_TOO_LONG',
                params: { rule: 'integrity.message.too_long', max: 500 },
              },
            ],
          }),
        ),
      ).toBe('integrityContactUi.invalid');
      expect(
        integrityContactErrorKey(
          make(400, {
            errors: [
              { field: 'message', code: 'UNKNOWN', params: { rule: 'unknown.future_rule' } },
            ],
          }),
        ),
      ).toBe('integrityContactUi.operationFailed');
      expect(integrityContactErrorKey(make(500, {}))).toBe('integrityContactUi.operationFailed');
      expect(integrityContactErrorKey(make(0, {}))).toBe('integrityContactUi.uncertain');
    },
  );
  it('keeps a non-HTTP failure contextual instead of diagnosing a network outage', () => {
    expect(integrityContactErrorKey(new Error('local error'))).toBe(
      'integrityContactUi.operationFailed',
    );
  });
});

const RESOLUTION: IntegrityResolution = {
  flagId: 'f-1',
  status: 'DISMISSED',
  gradeBefore: 80,
  gradeAfter: 80,
  resolvedFlags: ['f-1'],
};

const buildDetail = (): IntegrityReviewDetail => ({
  evaluationId: 'eval-1',
  challengeId: 'challenge-1',
  contentTitle: 'Parcial',
  attemptLabel: 'Intento 1',
  studentName: 'Ana Pérez',
  submittedAt: '2026-10-20T12:00:00Z',
  questions: [
    {
      itemVersionId: 2,
      order: 2,
      type: 'OPEN_ANSWER',
      statement: 'Segunda',
      flags: [],
      events: [],
      snapshots: [],
    },
    {
      itemVersionId: 1,
      order: 1,
      type: 'OPEN_ANSWER',
      statement: 'Primera',
      flags: [
        {
          flagId: 'f-1',
          code: 'EXTERNAL_PASTE',
          severity: 'REVIEW',
          status: 'OPEN',
          createdAt: '',
          evidenceSeqs: [1],
        },
        {
          flagId: 'f-2',
          code: 'LEFT_EXAM',
          severity: 'REVIEW',
          status: 'DISMISSED',
          createdAt: '',
          evidenceSeqs: [],
        },
      ],
      events: [
        {
          seq: 1,
          type: 'PASTE',
          clientTs: '2026-10-20T11:00:00Z',
          data: { length: 60, internal: false },
        },
        {
          seq: 2,
          type: 'ANSWER_SNAPSHOT',
          clientTs: '2026-10-20T11:00:05Z',
          data: {},
        },
      ],
      snapshots: [],
    },
  ],
});

describe('IntegrityReviewDetailPageComponent', () => {
  let fixture: ComponentFixture<IntegrityReviewDetailPageComponent>;
  let detail: WritableSignal<IntegrityReviewDetail | undefined>;
  let reload: ReturnType<typeof vi.fn>;
  let reloadQueue: ReturnType<typeof vi.fn>;
  let http: HttpTestingController;

  const buttonWith = (host: HTMLElement, text: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll('button')).find(candidate =>
      candidate.textContent?.trim().includes(text),
    );

  // The alert section of one flag, found by its label.
  const flagSection = (host: HTMLElement, label: string): HTMLElement =>
    Array.from(host.querySelectorAll<HTMLElement>('li.flag')).find(
      section => section.getAttribute('aria-label') === label,
    )!;

  // Asks to discard the first open alert and confirms the dialog.
  const discardFirstAlert = (host: HTMLElement): void => {
    buttonWith(host, 'Descartar')!.click();
    fixture.detectChanges();
    const dialog = host.querySelector<HTMLElement>('[role="alertdialog"]')!;
    buttonWith(dialog, 'Confirmar')!.click();
    fixture.detectChanges();
    fixture.detectChanges();
  };

  // The course context the page reads to know whether this professor can write in it.
  const cohort = signal<{ id: string } | null>(null);
  const canWrite = signal(true);
  const failed = signal(false);
  const loading = signal(false);
  // The query of the link, so a test can say which course (if any) the alert was opened from.
  let queryMap: BehaviorSubject<ParamMap>;

  beforeEach(() => {
    cohort.set(null);
    canWrite.set(true);
    failed.set(false);
    loading.set(false);
    queryMap = new BehaviorSubject<ParamMap>(convertToParamMap({}));
    detail = signal<IntegrityReviewDetail | undefined>(buildDetail());
    reload = vi.fn();
    reloadQueue = vi.fn();
    const service = {
      list: { reload: reloadQueue },
      challengeTitles: signal(new Map([['challenge-1', 'Parcial de Java']])),
      cohortId: signal(''),
      titleOf: (id: string | null): string | undefined =>
        id === 'challenge-1' ? 'Parcial de Java' : undefined,
      // Like a real resource: reading `value()` in error throws (a retry reads nothing while it
      // runs), and `hasValue()` says if it can be read.
      detail: vi.fn(() => ({
        value: (): IntegrityReviewDetail | undefined => {
          if (failed() && loading()) return undefined;
          if (failed()) throw new Error('resource in error');
          return detail();
        },
        hasValue: (): boolean => !failed() && detail() !== undefined,
        isLoading: loading,
        error: (): Error | undefined => (failed() ? new Error('boom') : undefined),
        reload,
      })),
    };
    TestBed.configureTestingModule({
      imports: [IntegrityReviewDetailPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        { provide: CohortContextFacade, useValue: { cohort, canWrite, loadCohort: vi.fn() } },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: of(convertToParamMap({ evaluationId: 'eval-1' })),
            queryParamMap: queryMap.asObservable(),
            snapshot: {
              paramMap: convertToParamMap({ evaluationId: 'eval-1' }),
              get queryParamMap(): ParamMap {
                return queryMap.value;
              },
            },
          },
        },
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: IntegrityReviewService, useValue: service },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(IntegrityReviewDetailPageComponent);
    fixture.detectChanges();
    // HU117: the page reads the contact history of each open alert on its first render; these tests do not use it.
    http
      .match(req => req.method === 'GET' && req.url.endsWith('/contacts'))
      .forEach(req => req.flush([]));
    fixture.detectChanges();
  });

  it('shows the question under review, the suspicious badge, and readable event text', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Primera');
    // The second question has nothing recorded: it is only named, without its card.
    expect(text).not.toContain('Segunda');
    expect(text).toContain('Sospechosa');
    expect(text).toContain('Parcial de Java');
    expect(text).toContain('Pegó 60 caracteres de afuera');
    expect(text).toContain('Ana Pérez');
  });

  it('counts only the open alerts as suspicious and says nothing is done while one is open', () => {
    const host = fixture.nativeElement as HTMLElement;
    const badge = host.querySelector('.question-title generic-badge');
    expect(badge?.textContent).toContain('Sospechosa');
    expect(badge?.textContent).not.toContain('2 alertas');
    expect(host.querySelector('.all-reviewed')).toBeNull();
  });

  it('reads a question as reviewed and points back to the queue once every alert is resolved', () => {
    detail.update(
      value =>
        value && {
          ...value,
          questions: value.questions.map(question => ({
            ...question,
            flags: question.flags.map(flag => ({ ...flag, status: 'DISMISSED' as const })),
          })),
        },
    );
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.question-title generic-badge')?.textContent).toContain('Revisada');
    expect(host.textContent).not.toContain('Sospechosa');
    // The header says so where the attempt actions were, so the page grows no taller.
    const reviewed = host.querySelector('app-page .all-reviewed');
    expect(reviewed?.getAttribute('role')).toBe('status');
    expect(reviewed?.textContent).toContain('Intento revisado');
    expect(reviewed?.querySelector('a')?.getAttribute('href')).toBe(
      '/challenges/theoretical/integrity',
    );
  });

  it('keeps the course and the challenge when going back to the queue from a reviewed attempt', () => {
    queryMap.next(convertToParamMap({ cohortId: 'cohort-1', challengeId: 'challenge-2' }));
    detail.update(
      value =>
        value && {
          ...value,
          questions: value.questions.map(question => ({
            ...question,
            flags: question.flags.map(flag => ({ ...flag, status: 'DISMISSED' as const })),
          })),
        },
    );
    fixture.detectChanges();

    const back = (fixture.nativeElement as HTMLElement).querySelector('app-page .all-reviewed a');
    expect(back?.getAttribute('href')).toBe(
      '/challenges/theoretical/integrity?cohortId=cohort-1&challengeId=challenge-2',
    );
  });

  it('names the questions with nothing recorded in one line instead of a card each', () => {
    detail.update(
      value =>
        value && {
          ...value,
          questions: [
            ...value.questions,
            {
              ...value.questions[0],
              itemVersionId: 999,
              order: 3,
              statement: 'Tercera sin actividad',
              flags: [],
              events: [],
              snapshots: [],
            },
          ],
        },
    );
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).not.toContain('Tercera sin actividad');
    expect(host.querySelector('.quiet-questions')?.textContent).toContain(
      'Sin nada registrado para revisar: Pregunta 2, Pregunta 3.',
    );
  });

  it('shows the retry state instead of breaking when the detail fails to load', () => {
    failed.set(true);
    expect(() => fixture.detectChanges()).not.toThrow();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('No pudimos cargar el detalle de este intento');
  });

  it('shows the retry button inside the error state and reads the detail again', () => {
    failed.set(true);
    fixture.detectChanges();

    const retry = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-empty-state button',
    );
    expect(retry).not.toBeNull();
    reload.mockClear();
    retry!.click();

    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('keeps the old failure out of sight under the page loading while a retry runs', () => {
    // Angular keeps error() during the retry until the new read settles.
    failed.set(true);
    loading.set(true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('No pudimos cargar el detalle de este intento');
    expect(host.querySelector('generic-page-loading')!.textContent).toContain(
      'Cargando alertas de integridad…',
    );
  });

  it('shows the unavailable-student label when the name is null', () => {
    detail.update(value => value && { ...value, studentName: null });
    fixture.detectChanges();
    // The student shares the subtitle with the challenge and the date.
    expect((fixture.nativeElement as HTMLElement).querySelector('app-page')?.textContent).toContain(
      'Alumno: Nombre no disponible',
    );
  });

  it('says the text snapshots are no longer kept when retention cleared them (HU118)', () => {
    detail.update(value => value && { ...value, snapshotsPurgedAt: '2026-10-22T12:00:00Z' });
    fixture.detectChanges();
    const notices = (fixture.nativeElement as HTMLElement).querySelectorAll('.snapshots-purged');
    // Only the question with something recorded has a card to say it in.
    expect(notices.length).toBe(1);
    expect(notices[0].textContent).toContain('Las fotos del texto ya no se conservan');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Pegó 60 caracteres de afuera',
    );
  });

  it('titles the captured text as the student answer and shows its last capture', () => {
    detail.update(
      value =>
        value && {
          ...value,
          questions: value.questions.map(question =>
            question.order === 1
              ? {
                  ...question,
                  snapshots: [
                    { seq: 2, clientTs: '2026-10-20T11:00:05Z', text: 'primer borrador' },
                    { seq: 3, clientTs: '2026-10-20T11:05:00Z', text: 'respuesta final' },
                  ],
                }
              : question,
          ),
        },
    );
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    const heading = host.querySelector('h3[id^="playback-"]');
    expect(heading?.textContent?.trim()).toBe('Respuesta del alumno');
    expect(host.querySelector('app-integrity-snapshot-player')?.textContent).toContain(
      'respuesta final',
    );
    expect(host.textContent).not.toContain('integrity.answer');
  });

  it('shows no retention notice while the snapshots are kept (HU118)', () => {
    detail.update(value => value && { ...value, snapshotsPurgedAt: null });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.snapshots-purged')).toBeNull();
  });

  it('keeps the decisions out of the course of the link where the professor cannot write', () => {
    queryMap.next(convertToParamMap({ cohortId: 'cohort-1' }));
    cohort.set({ id: 'cohort-1' });
    canWrite.set(false);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(buttonWith(host, 'Descartar')).toBeUndefined();
  });

  it('does not judge an alert opened without a course by the last course visited', () => {
    cohort.set({ id: 'cohort-1' });
    canWrite.set(false);
    fixture.detectChanges();

    expect(buttonWith(fixture.nativeElement as HTMLElement, 'Descartar')).toBeTruthy();
  });

  it('offers the decisions for an OPEN alert and not for a DISMISSED one (HU116)', () => {
    const host = fixture.nativeElement as HTMLElement;

    const open = flagSection(host, 'Pegado desde afuera');
    expect(buttonWith(open, 'Descartar')?.getAttribute('aria-label')).toBe(
      'Descartar: Pegado desde afuera',
    );
    expect(buttonWith(open, 'Anular pregunta')).toBeUndefined();
    expect(buttonWith(open, 'Anular intento')).toBeUndefined();

    const dismissed = flagSection(host, 'Salió del examen');
    expect(dismissed.querySelector('app-integrity-flag-actions')).toBeNull();
    expect(dismissed.querySelector('button')).toBeNull();
    expect(dismissed.textContent).toContain('Descartada');
  });

  it('offers each annulment once: per question with an open alert and once for the attempt', () => {
    const host = fixture.nativeElement as HTMLElement;

    const voidQuestion = host.querySelectorAll('button[aria-label="Anular pregunta: Pregunta 1"]');
    expect(voidQuestion.length).toBe(1);
    expect(host.querySelectorAll('button[aria-label="Anular pregunta: Pregunta 2"]').length).toBe(
      0,
    );
    const voidAttempt = Array.from(host.querySelectorAll('button')).filter(button =>
      button.textContent?.includes('Anular intento'),
    );
    expect(voidAttempt.length).toBe(1);
  });

  it('voiding a question sends the annulment for its first open alert', () => {
    const host = fixture.nativeElement as HTMLElement;

    host
      .querySelector<HTMLButtonElement>('button[aria-label="Anular pregunta: Pregunta 1"]')!
      .click();
    fixture.detectChanges();
    const dialog = host.querySelector<HTMLElement>('[role="alertdialog"]')!;
    dialog.querySelector('textarea')!.value = 'Pegó la respuesta completa';
    dialog.querySelector('textarea')!.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    buttonWith(dialog, 'Confirmar')!.click();
    fixture.detectChanges();
    fixture.detectChanges();

    const request = http.expectOne(
      req => req.method === 'PATCH' && req.url.endsWith('/integrity/eval-1/flags/f-1'),
    );
    expect(request.request.body).toEqual({
      action: 'ANNUL_ITEM',
      reason: 'Pegó la respuesta completa',
    });
    request.flush({ ...RESOLUTION, status: 'CONFIRMED' });
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('says what backs each alert and marks its events in the timeline', () => {
    const host = fixture.nativeElement as HTMLElement;

    expect(flagSection(host, 'Pegado desde afuera').textContent).toContain(
      'Pegó 60 caracteres de afuera ·',
    );
    expect(host.querySelector('.events .is-evidence')?.textContent).toContain(
      'Evidencia de: Pegado desde afuera',
    );
  });

  it('never shows a raw translation key and leaves the text snapshots to the playback', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).not.toContain('integrity.events');
    expect(text).not.toContain('Se guardó una copia del texto');
  });

  it('links back to the integrity queue', () => {
    const back = (fixture.nativeElement as HTMLElement).querySelector('app-back-link a');

    expect(back?.getAttribute('href')).toBe('/challenges/theoretical/integrity');
  });

  it('a confirmed discard sends the PATCH for that alert and reloads the review and the queue (HU116)', () => {
    const host = fixture.nativeElement as HTMLElement;

    discardFirstAlert(host);

    const request = http.expectOne(
      req =>
        req.method === 'PATCH' &&
        req.url.endsWith('/theoretical-challenge/corrections/integrity/eval-1/flags/f-1'),
    );
    expect(request.request.body).toEqual({ action: 'DISMISS' });
    request.flush(RESOLUTION);
    fixture.detectChanges();

    expect(reload).toHaveBeenCalledTimes(1);
    // The way back to the queue must not show the attempt with its alert still open.
    expect(reloadQueue).toHaveBeenCalledTimes(1);
    http.verify();
  });

  it('reconciles an uncertain resolution with the server without repeating the write', () => {
    const host = fixture.nativeElement as HTMLElement;
    discardFirstAlert(host);
    http.expectOne(req => req.method === 'PATCH').error(new ProgressEvent('error'));
    fixture.detectChanges();
    expect(flagSection(host, 'Pegado desde afuera').textContent).toContain(
      'No pudimos confirmar la resolución de la alerta.',
    );
    expect(reload).toHaveBeenCalledTimes(1);
    http.verify();
  });

  it('a 409 keeps the page, shows the conflict on that alert and does not reload (HU116)', () => {
    const host = fixture.nativeElement as HTMLElement;

    discardFirstAlert(host);
    http
      .expectOne(req => req.method === 'PATCH')
      .flush({ code: 'item.conflict' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();

    expect(flagSection(host, 'Pegado desde afuera').textContent).toContain(
      'La alerta no se puede resolver en este estado.',
    );
    expect(reload).not.toHaveBeenCalled();
    expect(reloadQueue).not.toHaveBeenCalled();
    http.verify();
  });

  it('leaves out of the timeline the input that changed nothing and the tab switch of 0 s (H-37)', () => {
    const question = detail()!.questions[0];
    const at = '2026-10-01T10:00:00.000Z';
    detail.update(
      value =>
        value && {
          ...value,
          questions: [
            {
              ...value.questions[0],
              events: [
                ...value.questions[0].events,
                {
                  seq: 900,
                  type: 'INPUT_DELTA',
                  clientTs: at,
                  data: { inserted: 0, deleted: 0, keystrokes: 0 },
                },
                { seq: 901, type: 'VISIBILITY_HIDDEN', clientTs: at, data: {} },
              ],
            },
            ...value.questions.slice(1),
          ],
        },
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(question).toBeDefined();
    expect(text).not.toContain('Escribió 0 caracteres sin tipear');
    expect(text).not.toContain('Salió de la pestaña durante 0 s');
  });

  it('explains that the attempt annulment waits for the open answers to be corrected (H-56)', () => {
    const host = fixture.nativeElement as HTMLElement;

    buttonWith(host, 'Anular intento')!.click();
    fixture.detectChanges();
    const dialog = host.querySelector<HTMLElement>('[role="alertdialog"]')!;
    const reason = dialog.querySelector('textarea')!;
    reason.value = 'Copió de un apunte del curso';
    reason.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    buttonWith(dialog, 'Confirmar')!.click();
    fixture.detectChanges();
    http
      .expectOne(req => req.method === 'PATCH')
      .flush(
        { code: 'THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();

    expect(host.textContent).toContain(
      'Corregí primero las preguntas abiertas pendientes y volvé a anular el intento.',
    );
    expect(host.textContent).not.toContain('Actualizá la página');
    http.verify();
  });

  it('a 400 shows the invalid-reason message on that alert (HU116)', () => {
    const host = fixture.nativeElement as HTMLElement;

    discardFirstAlert(host);
    http
      .expectOne(req => req.method === 'PATCH')
      .flush(
        {
          code: 'BAD_REQUEST',
          errors: [
            {
              field: 'reason',
              code: 'VALIDATION_REQUIRED',
              params: { rule: 'integrity.reason.required', min: 10 },
            },
          ],
        },
        { status: 400, statusText: 'Bad Request' },
      );
    fixture.detectChanges();

    expect(flagSection(host, 'Pegado desde afuera').textContent).toContain(
      'El motivo no es válido.',
    );
    http.verify();
  });
});
