import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BehaviorSubject, of } from 'rxjs';
import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { authInterceptor } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { IntegrityContactHistoryItem } from '../../data-access/integrity-contact.models';
import { IntegrityReviewDetail } from '../../data-access/integrity-review.models';
import { IntegrityReviewService } from '../../data-access/integrity-review.service';
import type { IntegrityFlagStatus } from '../../data-access/integrity-resolution.models';
import { IntegrityReviewDetailPageComponent } from './integrity-review-detail-page.component';

describe('IntegrityReviewDetailPageComponent: contacto con el alumno (HU117)', () => {
  let fixture: ComponentFixture<IntegrityReviewDetailPageComponent>;
  let httpMock: HttpTestingController;
  let params: BehaviorSubject<ParamMap>;
  const globalError = vi.fn();

  const CONTACT_URL = '/corrections/integrity/eval-1/flags/f-1/contact';
  const HISTORY_URL = '/corrections/integrity/eval-1/flags/f-1/contacts';
  const HISTORY: IntegrityContactHistoryItem[] = [
    {
      contactId: 'c-1',
      actorId: 'teacher-1',
      message: 'Pasá por mi consulta.',
      contactedAt: '2026-10-22T14:05:00Z',
    },
  ];

  const initialDetail: IntegrityReviewDetail = {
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
        ],
        events: [
          {
            seq: 1,
            type: 'PASTE',
            clientTs: '2026-10-20T11:00:00Z',
            data: { length: 60, internal: false },
          },
        ],
        snapshots: [],
      },
    ],
  };
  const detail = signal<IntegrityReviewDetail | undefined>(initialDetail);
  const reload = vi.fn();
  const service = {
    challengeTitles: signal(new Map([['challenge-1', 'Parcial de Java']])),
    cohortId: signal(''),
    titleOf: (id: string | null): string | undefined =>
      id === 'challenge-1' ? 'Parcial de Java' : undefined,
    detail: vi.fn(() => ({
      value: detail,
      hasValue: (): boolean => detail() !== undefined,
      isLoading: signal(false),
      error: signal(undefined),
      reload,
    })),
  };

  const setFlagStatus = (status: IntegrityFlagStatus): void => {
    detail.update(
      value =>
        value && {
          ...value,
          questions: value.questions.map(question => ({
            ...question,
            flags: question.flags.map(flag => ({ ...flag, status })),
          })),
        },
    );
    fixture.detectChanges();
  };

  const button = (host: HTMLElement, text: string): HTMLButtonElement =>
    Array.from(host.querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    )!;

  const sendButton = (host: HTMLElement): HTMLButtonElement => button(host, 'Enviar mensaje');

  /** Opens the contact form of the alert, which starts closed, and writes the message. */
  const type = (host: HTMLElement, text: string): void => {
    if (!host.querySelector('textarea')) {
      button(host, 'Contactar al alumno').click();
      fixture.detectChanges();
    }
    const textarea = host.querySelector('textarea')!;
    textarea.value = text;
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  /** Creates the page; the history read it sends on the first render is left for the caller to answer. */
  const create = (): void => {
    fixture = TestBed.createComponent(IntegrityReviewDetailPageComponent);
    fixture.detectChanges();
  };

  /** Creates the page and answers the history read it sent on the first render with `history`. */
  const mount = (history: IntegrityContactHistoryItem[] = []): void => {
    create();
    httpMock
      .expectOne(request => request.method === 'GET' && request.url.endsWith(HISTORY_URL))
      .flush(history);
    fixture.detectChanges();
  };

  beforeEach(() => {
    detail.set(initialDetail);
    reload.mockReset();
    globalError.mockReset();
    params = new BehaviorSubject(convertToParamMap({ evaluationId: 'eval-1' }));
    TestBed.configureTestingModule({
      imports: [IntegrityReviewDetailPageComponent],
      providers: [
        provideSpanishI18n(),
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        provideRouter([]),
        { provide: ToastService, useValue: { error: globalError } },
        {
          provide: TokenStoreService,
          useValue: {
            patchClaims: vi.fn(),
            roles: (): string[] => [],
            organizationId: (): null => null,
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: params.asObservable(),
            queryParamMap: of(convertToParamMap({})),
            snapshot: {
              paramMap: convertToParamMap({ evaluationId: 'eval-1' }),
              queryParamMap: convertToParamMap({}),
            },
          },
        },
        { provide: IntegrityReviewService, useValue: service },
      ],
    });
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    httpMock.verify();
    expect(globalError).not.toHaveBeenCalled();
  });

  it('shows the contact form for an open alert and not for a dismissed one', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-integrity-contact-form')).not.toBeNull();

    setFlagStatus('DISMISSED');

    expect(host.querySelector('app-integrity-contact-form')).not.toBeNull();
    expect(host.textContent).toContain('ya fue descartada o confirmada');
    // A read that succeeded shows no retry action.
    expect(button(host, 'Reintentar')).toBeUndefined();
  });

  it('reads the contact history of an open alert and shows the contacts it has', () => {
    create();
    const request = httpMock.expectOne(
      req => req.method === 'GET' && req.url.endsWith(HISTORY_URL),
    );
    request.flush(HISTORY);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Pasá por mi consulta.');
  });

  it('posts the message to the contact endpoint of the alert, reloads the detail and reads the history again', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Pasá por mi consulta.');
    sendButton(host).click();

    const post = httpMock.expectOne(req => req.url.endsWith(CONTACT_URL));
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ message: 'Pasá por mi consulta.' });
    post.flush({ contactId: 'c-1', flagStatus: 'CONTACTED', notified: true });

    httpMock.expectOne(req => req.method === 'GET' && req.url.endsWith(HISTORY_URL)).flush(HISTORY);
    fixture.detectChanges();

    expect(reload).toHaveBeenCalledTimes(1);
    expect(host.textContent).toContain(
      'El contacto quedó registrado y se solicitó avisar al alumno.',
    );
    expect(host.textContent).toContain('Pasá por mi consulta.');
  });

  it('keeps the message and shows the failure when the back is unavailable', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Hola');
    sendButton(host).click();

    httpMock
      .expectOne(req => req.url.endsWith(CONTACT_URL))
      .flush('boom', { status: 503, statusText: 'Service Unavailable' });
    fixture.detectChanges();

    expect(host.querySelector('textarea')!.value).toBe('Hola');
    expect(host.textContent).toContain('No se pudo completar la solicitud de contacto.');
    expect(reload).not.toHaveBeenCalled();
  });

  it('keeps the page usable with an empty history: the form shows no contacts yet', () => {
    mount([]);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El historial consultado no contiene contactos.',
    );
  });

  it('distinguishes loading, failed history and a successful empty query', () => {
    create();
    const host = fixture.nativeElement as HTMLElement;
    expect(button(host, 'Reintentar')).toBeUndefined();
    expect(host.textContent).not.toContain('no contiene contactos');
    httpMock
      .expectOne(req => req.url.endsWith(HISTORY_URL))
      .flush({}, { status: 500, statusText: 'Failure' });
    fixture.detectChanges();
    expect(host.textContent).toContain('No pudimos consultar los contactos');
    expect(host.textContent).not.toContain('no contiene contactos');
    button(host, 'Reintentar').click();
    fixture.detectChanges();
    httpMock.expectOne(req => req.url.endsWith(HISTORY_URL)).flush([]);
    fixture.detectChanges();
    expect(host.textContent).toContain('El historial consultado no contiene contactos.');
  });

  it('preserves older history as pending when a refresh fails', () => {
    mount(HISTORY);
    const host = fixture.nativeElement as HTMLElement;
    expect(button(host, 'Reintentar')).toBeUndefined();
    type(host, 'Nuevo mensaje');
    sendButton(host).click();
    httpMock.expectOne(req => req.url.endsWith(CONTACT_URL)).error(new ProgressEvent('error'));
    fixture.detectChanges();
    httpMock
      .expectOne(req => req.url.endsWith(HISTORY_URL))
      .flush({}, { status: 503, statusText: 'Failure' });
    fixture.detectChanges();
    expect(host.textContent).toContain('Pasá por mi consulta.');
    expect(host.textContent).toContain('No pudimos consultar los contactos');
    expect(host.textContent).toContain('La consulta anterior está pendiente');
    expect(button(host, 'Reintentar')).toBeTruthy();
  });

  it('refreshes after an uncertain contact without clearing or automatically resending the message', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Conservar este mensaje');
    sendButton(host).click();
    httpMock.expectOne(req => req.url.endsWith(CONTACT_URL)).error(new ProgressEvent('error'));
    fixture.detectChanges();
    expect(host.querySelector('textarea')?.value).toBe('Conservar este mensaje');
    expect(host.textContent).toContain('No pudimos confirmar que el contacto se haya registrado');
    httpMock.expectOne(req => req.url.endsWith(HISTORY_URL)).flush([]);
    fixture.detectChanges();
    httpMock.expectNone(req => req.method === 'POST');
    expect(host.querySelector('textarea')?.value).toBe('Conservar este mensaje');
  });

  it('keeps a rejected draft and blocks another contact when the stable code says the alert is resolved', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.flag-actions')).not.toBeNull();
    type(host, 'Conservar el texto rechazado');
    sendButton(host).click();
    httpMock
      .expectOne(req => req.url.endsWith(CONTACT_URL))
      .flush(
        {
          type: 'about:blank',
          status: 409,
          code: 'THEORY_INTEGRITY_FLAG_RESOLVED',
          detail: 'Internal flag diagnostic',
        },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();
    expect(host.querySelector('textarea')?.value).toBe('Conservar el texto rechazado');
    expect(sendButton(host).disabled).toBe(true);
    expect(host.textContent).not.toContain('Internal flag diagnostic');
    // The alert is already resolved: its decision goes away without a reload.
    expect(host.querySelector('.flag-actions')).toBeNull();
    expect(reload).not.toHaveBeenCalled();
    httpMock.expectNone(req => req.url.endsWith(HISTORY_URL));
  });

  it('never retries a contact POST through the interceptor even with a Retry-After response', () => {
    vi.useFakeTimers();
    mount();
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Conservar sin reenviar');
    sendButton(host).click();
    httpMock
      .expectOne(req => req.url.endsWith(CONTACT_URL))
      .flush(
        {
          type: 'https://example.test/errors/service-unavailable',
          status: 503,
          detail: 'Internal dependency diagnostic',
        },
        { status: 503, statusText: 'Unavailable', headers: { 'Retry-After': '1' } },
      );
    fixture.detectChanges();
    expect(host.textContent).toContain('No se pudo completar la solicitud de contacto.');
    expect(host.textContent).not.toContain('Internal dependency diagnostic');
    expect(host.querySelector('textarea')?.value).toBe('Conservar sin reenviar');
    expect(sendButton(host).disabled).toBe(false);
    vi.advanceTimersByTime(2000);
    httpMock.expectNone(req => req.method === 'POST');
    httpMock.expectNone(req => req.url.endsWith(HISTORY_URL));
  });

  it('lets the teacher retry a failed automatic history refresh without resending the uncertain contact', () => {
    mount(HISTORY);
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Nuevo mensaje sin confirmación');
    sendButton(host).click();
    httpMock.expectOne(req => req.url.endsWith(CONTACT_URL)).error(new ProgressEvent('error'));
    fixture.detectChanges();
    httpMock
      .expectOne(req => req.url.endsWith(HISTORY_URL))
      .flush(
        { type: 'about:blank', status: 500, detail: 'Internal history diagnostic' },
        { status: 500, statusText: 'Failure' },
      );
    fixture.detectChanges();
    expect(host.textContent).toContain('No pudimos consultar los contactos');
    expect(host.textContent).toContain('La consulta anterior está pendiente');
    expect(host.textContent).toContain('Pasá por mi consulta.');
    expect(host.textContent).not.toContain('Internal history diagnostic');
    button(host, 'Reintentar').click();
    fixture.detectChanges();
    httpMock.expectOne(req => req.url.endsWith(HISTORY_URL)).flush([]);
    fixture.detectChanges();
    expect(host.textContent).toContain('El historial consultado no contiene contactos.');
    expect(host.textContent).not.toContain('La consulta anterior está pendiente');
    expect(host.querySelector('textarea')?.value).toBe('Nuevo mensaje sin confirmación');
    httpMock.expectNone(req => req.method === 'POST');
  });

  it('cancels an older history query when a newer one replaces it', () => {
    create();
    const older = httpMock.expectOne(req => req.url.endsWith(HISTORY_URL));
    (fixture.componentInstance as unknown as { loadHistory(id: string): void }).loadHistory('f-1');
    expect(older.cancelled).toBe(true);
    httpMock.expectOne(req => req.url.endsWith(HISTORY_URL)).flush(HISTORY);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Pasá por mi consulta.');
  });

  it('ignores the result of a contact belonging to a previous evaluation', () => {
    mount();
    const host = fixture.nativeElement as HTMLElement;
    type(host, 'Mensaje del intento anterior');
    sendButton(host).click();
    const oldPost = httpMock.expectOne(req => req.url.endsWith(CONTACT_URL));
    params.next(convertToParamMap({ evaluationId: 'eval-2' }));
    detail.set({
      ...initialDetail,
      evaluationId: 'eval-2',
      questions: initialDetail.questions.map(question => ({
        ...question,
        flags: question.flags.map(flag => ({ ...flag, flagId: 'new-flag' })),
      })),
    });
    fixture.detectChanges();
    httpMock.expectOne(req => req.url.endsWith('/eval-2/flags/new-flag/contacts')).flush([]);
    oldPost.flush({ contactId: 'old-contact', flagStatus: 'CONTACTED', notified: true });
    fixture.detectChanges();
    expect(reload).not.toHaveBeenCalled();
    expect(host.textContent).not.toContain('se solicitó avisar al alumno');
    expect(host.textContent).not.toContain('Mensaje del intento anterior');
  });
});
