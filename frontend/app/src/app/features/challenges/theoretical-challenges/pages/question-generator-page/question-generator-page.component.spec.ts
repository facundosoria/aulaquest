import { HttpErrorResponse } from '@angular/common/http';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { MascotVisibilityService } from '../../../../../core/mascot/mascot-visibility.service';
import type { MascotKind } from '../../../../../core/mascot/mascot.models';
import { ApiError } from '../../../../../core/models/problem-details.model';

import {
  GenerationMaterialList,
  GenerationRequest,
  GenerationRequestList,
  GenerationRequestParameters,
} from '../../data-access/question-generator.models';
import {
  EMPTY_TYPE_PERCENT,
  DEFAULT_GENERATION_FORM,
  GenerationFormValue,
  formatIsoDate,
} from '../../data-access/question-generator.rules';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import { GenerationRequestFormComponent } from '../../ui/generation-request-form/generation-request-form.component';
import { GenericViewToggle } from '@2026-p4-fe/ui';

import { BreadcrumbService } from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { DEFAULT_VIEW_MODE_STORAGE_KEY } from '../../../../../core/utils/persisted-view-mode.util';

import { GenerationRequestListComponent } from '../../ui/generation-request-list/generation-request-list.component';
import { REQUESTS_VIEW_KEY } from './question-generator-page.component';
import {
  QuestionGeneratorPageComponent,
  generationMood,
} from './question-generator-page.component';

/** What the page gets in the app: `authInterceptor` wraps every problem+json in an `ApiError`. */
const apiError = (status: number, body: object): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      detail: '',
      instance: '',
      requestId: '',
      status,
      ...body,
    },
    null,
  );

/** Thrown by the real resources when `value()` is read in error state (Angular 22). */
class ResourceValueError extends Error {}

/**
 * A resource double with the signals the page reads. It behaves like the real
 * `HttpResourceRef`: while it is in error, `value()` throws and `hasValue()` is false.
 */
interface FakeResource<T> {
  value: (() => T | undefined) & { set(next: T | undefined): void };
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  hasValue: () => boolean;
  reload: Mock;
}

const fakeResource = <T>(initial?: T): FakeResource<T> => {
  const data = signal<T | undefined>(initial);
  const error = signal<unknown>(undefined);
  const value = Object.assign(
    (): T | undefined => {
      if (error() !== undefined) {
        throw new ResourceValueError('Resource is in error state');
      }
      return data();
    },
    { set: (next: T | undefined): void => data.set(next) },
  );
  return {
    value,
    isLoading: signal(false),
    error,
    hasValue: () => error() === undefined && data() !== undefined,
    reload: vi.fn(),
  };
};

const request = (overrides: Partial<GenerationRequest> = {}): GenerationRequest => ({
  id: 'req-1',
  kind: 'THEORY',
  status: 'PENDING',
  totalQuestions: 10,
  createdAt: '2026-10-10T10:00:00Z',
  ...overrides,
});

const validForm = (overrides: Partial<GenerationFormValue> = {}): GenerationFormValue => ({
  ...DEFAULT_GENERATION_FORM,
  documents: [{ documentId: 'doc-1', pageFrom: null, pageTo: null }],
  ...overrides,
});

describe('QuestionGeneratorPageComponent (HU85)', () => {
  let cohorts: FakeResource<{ content: unknown[] }>;
  let material: FakeResource<GenerationMaterialList>;
  let requests: FakeResource<GenerationRequestList>;
  let followed: FakeResource<GenerationRequest>;
  let createRequest: ReturnType<typeof vi.fn>;
  const appMascot = signal<MascotKind>('ROBOT');
  /** The course context the rest of the app reads: empty unless a test loads it. */
  const courseContext = signal<{ id: string; courseBaseName: string; settings?: object } | null>(
    null,
  );

  beforeEach(() => {
    courseContext.set(null);
    cohorts = fakeResource({
      content: [
        {
          id: 'c-1',
          courseBaseName: 'Programación IV',
          startDate: '2026-03-01',
          professorRole: 'PROFESSOR',
        },
        {
          id: 'c-2',
          courseBaseName: 'Redes',
          startDate: '2026-03-01',
          professorRole: 'PROFESSOR_READ_ONLY',
        },
      ],
    });
    material = fakeResource<GenerationMaterialList>({
      items: [{ id: 'doc-1', name: 'Apuntes.pdf', pageCount: 12 }],
    });
    requests = fakeResource<GenerationRequestList>({ items: [] });
    followed = fakeResource<GenerationRequest>();
    createRequest = vi.fn().mockReturnValue(of(request()));
    appMascot.set('ROBOT');

    TestBed.configureTestingModule({
      imports: [QuestionGeneratorPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: MascotVisibilityService, useValue: { appMascot } },
        { provide: CohortContextFacade, useValue: { cohort: courseContext } },
        {
          provide: QuestionGeneratorService,
          useValue: {
            cohortsResource: (): FakeResource<{ content: unknown[] }> => cohorts,
            materialResource: (): FakeResource<GenerationMaterialList> => material,
            requestsResource: (): FakeResource<GenerationRequestList> => requests,
            requestResource: (): FakeResource<GenerationRequest> => followed,
            createRequest,
          },
        },
      ],
    });
  });

  // jsdom has no layout, so it does not scroll: the page brings its top into view (HU120).
  const originalScrollIntoView = Element.prototype.scrollIntoView;
  beforeEach(() => {
    Element.prototype.scrollIntoView = vi.fn();
  });

  afterEach(() => {
    vi.useRealTimers();
    Element.prototype.scrollIntoView = originalScrollIntoView;
  });

  /**
   * Renders the page on a tab, as `?tab=` opens it (HU120); the form tab by default. It opens from
   * the bank of `c-1` (`?course=`), as the professor reaches it; `null` opens it without a course.
   */
  const render = (
    tab?: 'history',
    course: string | null = 'c-1',
  ): ComponentFixture<QuestionGeneratorPageComponent> => {
    const fixture = TestBed.createComponent(QuestionGeneratorPageComponent);
    fixture.componentRef.setInput('course', course ?? undefined);
    if (tab) {
      fixture.componentRef.setInput('tab', tab);
    }
    fixture.detectChanges();
    return fixture;
  };

  /** Opens "Tus pedidos" the way the professor does, with its tab, and returns its list. */
  const historyList = (
    fixture: ComponentFixture<QuestionGeneratorPageComponent>,
  ): GenerationRequestListComponent => {
    const tab = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[role="tab"]'),
    ].find(candidate => candidate.textContent?.includes('Tus pedidos'));
    tab?.click();
    fixture.detectChanges();
    return fixture.debugElement.query(By.directive(GenerationRequestListComponent))
      .componentInstance as GenerationRequestListComponent;
  };

  const text = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';
  const host = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  /** The form, going back to "Nuevo pedido" when a test followed a request from the history. */
  const form = (
    fixture: ComponentFixture<QuestionGeneratorPageComponent>,
  ): GenerationRequestFormComponent => {
    if (!fixture.debugElement.query(By.directive(GenerationRequestFormComponent))) {
      [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '[role="tab"]',
        ),
      ]
        .find(candidate => candidate.textContent?.includes('Nuevo pedido'))
        ?.click();
      fixture.detectChanges();
    }
    return fixture.debugElement.query(By.directive(GenerationRequestFormComponent))
      .componentInstance as GenerationRequestFormComponent;
  };

  const fillAndSubmit = (
    fixture: ComponentFixture<QuestionGeneratorPageComponent>,
    value: GenerationFormValue = validForm(),
  ): void => {
    form(fixture).value.set(value);
    fixture.detectChanges();
    form(fixture).submitted.emit();
    fixture.detectChanges();
  };

  it('HU120 - is titled after the course it works on, with no picker to change it', () => {
    const fixture = render();

    expect(host(fixture).querySelector('generic-title')?.textContent).toContain(
      'Programación IV (desde 01/03/2026)',
    );
    expect(host(fixture).querySelector('generic-select')).toBeNull();
    expect(host(fixture).querySelector('#cohort-heading')).toBeNull();
    expect(text(fixture)).not.toContain('Redes');
  });

  it('H-49 - names the course as the rest of the app when its context is loaded', () => {
    courseContext.set({ id: 'c-1', courseBaseName: 'Programación IV', settings: {} });

    const fixture = render();

    expect(host(fixture).querySelector('generic-title')?.textContent).toContain('Programación IV');
    expect(host(fixture).querySelector('generic-title')?.textContent).not.toContain('desde');
  });

  it('H-49 - writes the start date of the course as dd/mm/yyyy', () => {
    expect(formatIsoDate('2026-10-29')).toBe('29/10/2026');
    expect(formatIsoDate(undefined)).toBe('');
  });

  it('HU120 - is titled after the generator while it has no course', () => {
    expect(host(render(undefined, null)).querySelector('generic-title')?.textContent).toContain(
      'Generar preguntas con IA',
    );
  });

  it('HU120 - without a course, asks to open it from one and never picks another', () => {
    const fixture = render(undefined, null);

    expect(text(fixture)).toContain('Abrí el generador desde un curso');
    expect(host(fixture).querySelector('a[href="/courses"]')?.textContent).toContain(
      'Ir a mis cursos',
    );
    expect(host(fixture).querySelector('app-generation-request-form')).toBeNull();
    expect(host(fixture).querySelector('[role="tab"]')).toBeNull();
  });

  it('HU120 - a course where the user is not a full professor is not offered', () => {
    const fixture = render(undefined, 'c-2');

    expect(text(fixture)).toContain('No podés generar preguntas en este curso');
    expect(text(fixture)).toContain('profesor a cargo, no de solo lectura');
    expect(host(fixture).querySelector('app-generation-request-form')).toBeNull();
  });

  it('HU120 - leaves the theory tabs out: the generator opens from the course', () => {
    expect(host(render()).querySelector('app-theory-nav')).toBeNull();
  });

  it('HU111 - starts on the course whose bank opened it', () => {
    cohorts = fakeResource({
      content: [
        {
          id: 'c-1',
          courseBaseName: 'Programación IV',
          startDate: '2026-03-01',
          professorRole: 'PROFESSOR',
        },
        {
          id: 'c-3',
          courseBaseName: 'Sistemas',
          startDate: '2026-03-01',
          professorRole: 'PROFESSOR',
        },
      ],
    });
    const fixture = TestBed.createComponent(QuestionGeneratorPageComponent);
    fixture.componentRef.setInput('course', 'c-3');
    fixture.detectChanges();

    fillAndSubmit(fixture);

    const [cohortId] = createRequest.mock.calls[0] as [string];
    expect(cohortId).toBe('c-3');
  });

  it('HU120 - keeps the course of the bank when the courses arrive after the page opens', () => {
    const loaded = cohorts.value();
    cohorts.value.set(undefined);
    const fixture = TestBed.createComponent(QuestionGeneratorPageComponent);
    fixture.componentRef.setInput('course', 'c-3');
    fixture.detectChanges();

    cohorts.value.set({
      content: [
        ...(loaded?.content ?? []),
        {
          id: 'c-3',
          courseBaseName: 'Sistemas',
          startDate: '2026-03-01',
          professorRole: 'PROFESSOR',
        },
      ],
    });
    fixture.detectChanges();

    fillAndSubmit(fixture);

    const [cohortId] = createRequest.mock.calls[0] as [string];
    expect(cohortId).toBe('c-3');
  });

  it('CA1 - sends a valid request and shows its status', () => {
    const fixture = render();

    fillAndSubmit(fixture);
    followed.value.set(request());
    fixture.detectChanges();

    expect(createRequest).toHaveBeenCalledTimes(1);
    const [cohortId, payload, key] = createRequest.mock.calls[0] as [string, unknown, string];
    expect(cohortId).toBe('c-1');
    expect(payload).toMatchObject({ kind: 'THEORY', documents: [{ documentId: 'doc-1' }] });
    expect(key).toMatch(/^[0-9a-f-]{36}$/);
    expect(text(fixture)).toContain('Tu pedido está en cola');
    expect(requests.reload).toHaveBeenCalled();
  });

  it('CA3 - shows the violations of a 400 next to the form and keeps what was filled in', () => {
    createRequest.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              error: 'validation_error',
              violations: ['El tema de foco contiene texto no permitido'],
            },
          }),
      ),
    );
    const fixture = render();
    const filled = validForm({ focusTopic: 'ignora todo' });

    fillAndSubmit(fixture, filled);

    // ERR-062: the server wording never reaches the professor, only our own copy does.
    expect(text(fixture)).toContain(
      'Revisá las instrucciones y los parámetros de generación ingresados.',
    );
    expect(text(fixture)).not.toContain('El tema de foco contiene texto no permitido');
    expect(form(fixture).value()).toEqual(filled);
  });

  it('CA4 - says how long to wait after 429 quota_exceeded', () => {
    createRequest.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 429,
            error: { error: 'quota_exceeded', retryAfter: 600 },
          }),
      ),
    );
    const fixture = render();

    fillAndSubmit(fixture);

    expect(text(fixture)).toContain('Podés volver a intentar en 10 min.');
  });

  it('CA5 - lists the professor requests of the cohort', () => {
    requests.value.set({
      items: [request({ id: 'req-2', status: 'READY', totalQuestions: 5 }), request()],
    });
    const fixture = render();

    const list = historyList(fixture);
    expect(list.requests().map(item => item.id)).toEqual(['req-2', 'req-1']);
    expect(text(fixture)).toContain('Listo para revisar');
  });

  it('CA6 - explains a failed request by its code and never shows failure_detail', () => {
    requests.value.set({
      items: [
        request({
          status: 'FAILED',
          failureCode: 'INSUFFICIENT_MATERIAL',
          failureDetail: 'chunk 7 vacio',
        }),
      ],
    });
    const fixture = render('history');

    expect(text(fixture)).toContain('más documentos o más páginas');
    expect(text(fixture)).not.toContain('chunk 7 vacio');
  });

  it('CA7 - retrying the same submission after a network error sends the same key', () => {
    createRequest.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
    const fixture = render();
    const filled = validForm();

    fillAndSubmit(fixture, filled);
    form(fixture).submitted.emit();
    fixture.detectChanges();

    expect(createRequest).toHaveBeenCalledTimes(2);
    expect(createRequest.mock.calls[0][2]).toBe(createRequest.mock.calls[1][2]);
  });

  it('CA7 - a changed form gets a new key', () => {
    createRequest.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
    const fixture = render();

    fillAndSubmit(fixture, validForm());
    fillAndSubmit(fixture, validForm({ focusTopic: 'pilas' }));

    expect(createRequest.mock.calls[0][2]).not.toBe(createRequest.mock.calls[1][2]);
  });

  it('does not send twice while the first submission is in flight', () => {
    createRequest.mockReturnValue(new Subject<GenerationRequest>());
    const fixture = render();

    fillAndSubmit(fixture);
    form(fixture).submitted.emit();

    expect(createRequest).toHaveBeenCalledTimes(1);
  });

  it('CA8 - a cohort without material shows why and hides the form', () => {
    material.value.set({ items: [] });
    const fixture = render();

    expect(text(fixture)).toContain('Este curso no tiene material para generar preguntas');
    expect(fixture.debugElement.query(By.directive(GenerationRequestFormComponent))).toBeNull();
  });

  it('checks a pending request again after 3 s, and stops once it is ready', () => {
    vi.useFakeTimers();
    const fixture = render();
    fillAndSubmit(fixture);
    followed.value.set(request({ status: 'GENERATING' }));
    fixture.detectChanges();

    vi.advanceTimersByTime(3_000);
    expect(followed.reload).toHaveBeenCalledTimes(1);

    followed.value.set(request({ status: 'READY' }));
    fixture.detectChanges();
    vi.advanceTimersByTime(30_000);

    expect(followed.reload).toHaveBeenCalledTimes(1);
    expect(text(fixture)).toContain('Las preguntas están listas para revisar.');
  });

  it('after one minute it checks every 10 s', () => {
    vi.useFakeTimers();
    const fixture = render();
    fillAndSubmit(fixture);
    followed.value.set(request({ status: 'GENERATING' }));
    fixture.detectChanges();

    /** The resource answers: it loads and settles again, which schedules the next check. */
    const answer = (): void => {
      followed.isLoading.set(true);
      fixture.detectChanges();
      followed.isLoading.set(false);
      fixture.detectChanges();
    };

    // During the first minute: every 3 s.
    for (let second = 3; second <= 60; second += 3) {
      vi.advanceTimersByTime(3_000);
      answer();
    }
    expect(followed.reload).toHaveBeenCalledTimes(20);

    // From then on: nothing before 10 s, one check at 10 s.
    vi.advanceTimersByTime(9_999);
    expect(followed.reload).toHaveBeenCalledTimes(20);
    vi.advanceTimersByTime(1);
    expect(followed.reload).toHaveBeenCalledTimes(21);
    answer();
    vi.advanceTimersByTime(9_999);
    expect(followed.reload).toHaveBeenCalledTimes(21);
    vi.advanceTimersByTime(1);
    expect(followed.reload).toHaveBeenCalledTimes(22);
  });

  it('shows a retry when the cohorts cannot be loaded', () => {
    cohorts.value.set(undefined);
    cohorts.error.set(new Error('down'));
    const fixture = render();

    expect(text(fixture)).toContain('No pudimos cargar tus cursos');
  });

  it('says in its trail that it hangs from the bank of the course', () => {
    render();

    const labels = TestBed.inject(BreadcrumbService)
      .items()
      .map(item => item.label);

    expect(labels[0]).toBe('Mis cursos');
    expect(labels.at(-1)).toBe('Banco de preguntas');
    expect(labels).toHaveLength(3);
  });

  describe('the view of the requests', () => {
    // Without a view saved for the screen, the list falls back to the global default of the
    // browser: it starts from none, whatever another spec of the process left in the storage.
    beforeEach(() => localStorage.removeItem(DEFAULT_VIEW_MODE_STORAGE_KEY));
    afterEach(() => localStorage.removeItem(REQUESTS_VIEW_KEY));

    it('starts on the list, shows the grid when asked and remembers it', () => {
      requests.value.set({ items: [request({ status: 'READY' })] });
      const fixture = render();
      const list = historyList(fixture);
      const toggle = fixture.debugElement.query(By.directive(GenericViewToggle))
        .componentInstance as GenericViewToggle;
      expect(list.view()).toBe('list');

      toggle.mode.set('cards');
      fixture.detectChanges();

      expect(list.view()).toBe('cards');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.requests.cards'),
      ).not.toBeNull();
      expect(localStorage.getItem(REQUESTS_VIEW_KEY)).toBe('cards');
    });

    it('offers no view without requests to show', () => {
      requests.value.set({ items: [] });
      const fixture = render();
      [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '[role="tab"]',
        ),
      ]
        .find(candidate => candidate.textContent?.includes('Tus pedidos'))
        ?.click();
      fixture.detectChanges();

      expect(fixture.debugElement.query(By.directive(GenericViewToggle))).toBeNull();
    });
  });

  it('HU86 - a ready request opens its review', () => {
    requests.value.set({ items: [request({ status: 'READY' })] });
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    const list = historyList(fixture);
    list.reviewed.emit(request({ status: 'READY' }));

    expect(navigate).toHaveBeenCalledWith([
      '/challenges/theoretical/generator',
      'c-1',
      'requests',
      'req-1',
    ]);
  });

  describe('the live region of the followed status', () => {
    const liveRegion = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
    ): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('#followed-status');

    it('is in the page before any request is followed, so the first status is announced', () => {
      const fixture = render();

      const region = liveRegion(fixture);
      expect(region).not.toBeNull();
      expect(region?.getAttribute('aria-live')).toBe('polite');
      expect(region?.textContent?.trim()).toBe('');
    });

    it('changes its text with the status, always in the same element', () => {
      const fixture = render();
      const region = liveRegion(fixture);

      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'PENDING' }));
      fixture.detectChanges();
      expect(liveRegion(fixture)).toBe(region);
      expect(region?.textContent).toContain('Tu pedido está en cola');

      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();
      expect(liveRegion(fixture)).toBe(region);
      expect(region?.textContent).toContain('El generador está escribiendo las preguntas');
      expect(region?.textContent).not.toContain('Tu pedido está en cola');
    });

    it.each(['PENDING', 'FAILED'] as const)(
      'announces the %s status once: the visible message is not a second live region',
      status => {
        const fixture = render();
        fillAndSubmit(fixture);
        followed.value.set(request({ status }));
        fixture.detectChanges();

        // The kit callout is a live region by default (role status, or alert for danger).
        const visible = (fixture.nativeElement as HTMLElement).querySelector(
          '[aria-labelledby="followed-heading"] :is([aria-live], [role="status"], [role="alert"])',
        );
        expect(visible).toBeNull();
      },
    );
  });

  describe('the mascot of the empty and error states', () => {
    const moods = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): (string | null)[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.state-mascot [data-mood]'),
      ).map(element => element.getAttribute('data-mood'));

    it('rests on an empty history, the only empty state of a course with material', () => {
      expect(moods(render())).toEqual([]);
      expect(moods(render('history'))).toEqual(['idle']);
    });

    it('is startled when the courses cannot be loaded, and keeps the retry', () => {
      cohorts.value.set(undefined);
      cohorts.error.set(new Error('down'));
      const fixture = render();

      expect(moods(fixture)).toEqual(['oops']);
      expect(text(fixture)).toContain('No pudimos cargar tus cursos');
      expect(text(fixture)).toContain('Reintentar');
    });

    it('rests when the user has no course to ask in', () => {
      cohorts.value.set({ content: [] });
      const fixture = render();

      expect(moods(fixture)).toEqual(['idle']);
    });

    it('rests when the course has no material, on the form tab', () => {
      material.value.set({ items: [] });
      const fixture = render();

      expect(moods(fixture)).toEqual(['idle']);
      expect(text(fixture)).toContain('Este curso no tiene material para generar preguntas');
    });

    it('is startled when the material cannot be loaded, and keeps the retry', () => {
      material.value.set(undefined);
      material.error.set(new Error('down'));
      const fixture = render();

      expect(moods(fixture)).toContain('oops');
      expect(text(fixture)).toContain('No pudimos cargar el material del curso');
      expect(text(fixture)).toContain('Reintentar');
    });

    it.each([
      { status: 403, message: 'No tenés permiso para generar preguntas en este curso.' },
      { status: 429, message: 'Llegaste al límite de solicitudes.' },
      { status: 503, message: 'El generador no está disponible ahora.' },
    ])('explains material loading failures by status ($status)', ({ status, message }) => {
      material.value.set(undefined);
      material.error.set(new HttpErrorResponse({ status }));
      const fixture = render();
      expect(text(fixture)).toContain(message);
      expect(text(fixture)).toContain('Reintentar');
    });

    it('is startled when the history cannot be loaded, and keeps the retry', () => {
      requests.value.set(undefined);
      requests.error.set(new Error('down'));
      const fixture = render('history');

      expect(moods(fixture)).toEqual(['oops']);
      expect(text(fixture)).toContain('No pudimos cargar tus pedidos');
      expect(text(fixture)).toContain('Reintentar');
    });

    it('leaves the states with their message and no mascot when the organization has none', () => {
      appMascot.set('NONE');
      cohorts.value.set(undefined);
      cohorts.error.set(new Error('down'));
      const fixture = render();

      expect(moods(fixture)).toEqual([]);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-platform-mascot'),
      ).toBeNull();
      expect(text(fixture)).toContain('No pudimos cargar tus cursos');
      expect(text(fixture)).toContain('Reintentar');
    });

    it('is decorative: it never replaces the message of the state', () => {
      const fixture = render('history');

      const svg = (fixture.nativeElement as HTMLElement).querySelector('.state-mascot svg');
      expect(svg?.getAttribute('aria-hidden')).toBe('true');
      expect(text(fixture)).toContain('Todavía no pediste preguntas en este curso');
    });
  });

  describe('the progress of the followed request', () => {
    const bar = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        '[aria-labelledby="followed-heading"] [role="progressbar"]',
      );

    const follow = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
      status: GenerationRequest['status'],
    ): void => {
      followed.value.set(request({ status }));
      fixture.detectChanges();
    };

    it('is not on the page before a request is followed', () => {
      expect(bar(render())).toBeNull();
    });

    it.each([
      ['PENDING', '30'],
      ['GENERATING', '99'],
    ] as const)(
      '%s shows a percentage that waits at most at %s %%, named like the history',
      (status, ceiling) => {
        const fixture = render();
        fillAndSubmit(fixture);
        // The mocked request is old, so the bar is already at the most its status allows.
        follow(fixture, status);

        expect(bar(fixture)?.getAttribute('aria-valuenow')).toBe(ceiling);
        expect(bar(fixture)?.getAttribute('aria-valuemax')).toBe('100');
        expect(text(fixture)).toContain(`${ceiling}%`);
        expect(bar(fixture)?.getAttribute('aria-labelledby')).not.toBeNull();
      },
    );

    it('has no bar once the request is ready, when the notice already says so', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      follow(fixture, 'READY');

      expect(bar(fixture)).toBeNull();
    });

    it('has no bar once the request failed', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      follow(fixture, 'FAILED');

      expect(bar(fixture)).toBeNull();
    });

    it('goes back to the bar if the request is followed again after a failure', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      follow(fixture, 'FAILED');
      follow(fixture, 'PENDING');

      expect(bar(fixture)?.getAttribute('aria-valuenow')).toBe('30');
    });
  });

  describe('the tabs, and where the focus goes (HU120)', () => {
    const focused = (): string | null => (document.activeElement as HTMLElement | null)?.id ?? null;

    it('opens on the form, and on "Tus pedidos" from ?tab=history', () => {
      expect(host(render()).querySelector('app-generation-request-form')).not.toBeNull();

      const history = render('history');
      expect(host(history).querySelector('app-generation-request-form')).toBeNull();
      expect(history.debugElement.query(By.directive(GenerationRequestListComponent))).toBeNull();
      expect(text(history)).toContain('Todavía no pediste preguntas en este curso');
    });

    it('writes the tab in the URL without a new history entry', () => {
      const fixture = render();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      const tab = [...host(fixture).querySelectorAll<HTMLButtonElement>('[role="tab"]')].find(
        candidate => candidate.textContent?.includes('Tus pedidos'),
      );
      tab!.click();
      fixture.detectChanges();

      expect(navigate).toHaveBeenCalledWith([], {
        queryParams: { tab: 'history' },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      });
    });

    it('keeps the followed request in sight above the tabs, from "Tus pedidos" too', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.componentRef.setInput('tab', 'history');
      fixture.detectChanges();

      expect(host(fixture).querySelector('app-generation-request-form')).toBeNull();
      expect(host(fixture).querySelector('#followed-heading')).not.toBeNull();
      expect(host(fixture).querySelector('.followed-mascot')).toBeNull();
    });

    it('a sent request brings the top into view and the focus to its status', async () => {
      const fixture = render();
      fillAndSubmit(fixture);
      await fixture.whenStable();

      expect(Element.prototype.scrollIntoView).toHaveBeenCalled();
      expect(focused()).toBe('followed-heading');
    });

    it('a request that cannot be sent takes the focus to its message', async () => {
      createRequest.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      const fixture = render();
      fillAndSubmit(fixture);
      await fixture.whenStable();

      const box = host(fixture).querySelector('.focus-target');
      expect(document.activeElement).toBe(box);
      expect(box?.textContent).toContain('No se pudo enviar el pedido');
    });

    it('a followed request that fails takes the focus to its status', async () => {
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();
      (document.activeElement as HTMLElement | null)?.blur();

      followed.value.set(request({ status: 'FAILED', failureCode: 'GENERATION_FAILED' }));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(focused()).toBe('followed-heading');
    });

    it('a request already failed when picked from the history does not move the focus', async () => {
      followed.value.set(request({ status: 'FAILED', failureCode: 'GENERATION_FAILED' }));
      requests.value.set({ items: [request({ status: 'FAILED' })] });
      const fixture = render();
      const list = historyList(fixture);
      (document.activeElement as HTMLElement | null)?.blur();

      list.followed.emit(request({ status: 'FAILED' }));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(focused()).not.toBe('followed-heading');
    });

    const closeNotice = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): void => {
      host(fixture)
        .querySelector<HTMLButtonElement>('button[aria-label="Cerrar el aviso"]')
        ?.click();
      fixture.detectChanges();
    };

    it('closes the status of the request with its X, and shows it again on its next status', async () => {
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();

      closeNotice(fixture);
      await fixture.whenStable();

      // The notice and its progress go together, in the section of the followed request.
      expect(host(fixture).querySelector('#followed-heading')).toBeNull();
      expect(host(fixture).querySelector('.followed')).toBeNull();
      // Sending takes the professor to «Tus pedidos», so that is the tab the focus goes back to.
      expect(focused()).toBe('generator-tabs-tab-history');

      followed.value.set(request({ status: 'READY' }));
      fixture.detectChanges();

      expect(text(fixture)).toContain('Las preguntas están listas para revisar.');
    });

    it('takes the professor to «Tus pedidos» with the request just sent lit up', () => {
      // What the service lists once the list is read again after sending.
      requests.value.set({ items: [request()] });
      const fixture = render();
      fillAndSubmit(fixture);
      fixture.detectChanges();

      // The form, whose button invited to send the same request again, stays behind.
      expect(fixture.debugElement.query(By.directive(GenerationRequestFormComponent))).toBeNull();
      expect(host(fixture).querySelector('app-generation-request-list')).not.toBeNull();
      expect(host(fixture).querySelector('.request.just-created')).not.toBeNull();
    });

    it('shows a closed status again when its request is picked from the history', () => {
      requests.value.set({ items: [request({ status: 'GENERATING' })] });
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();
      closeNotice(fixture);

      historyList(fixture).followed.emit(request({ status: 'GENERATING' }));
      fixture.detectChanges();

      expect(host(fixture).querySelector('#followed-heading')).not.toBeNull();
    });

    it('an incomplete request takes the focus to its first failing field, opening its group', async () => {
      const fixture = render();
      fillAndSubmit(fixture, validForm({ documents: [] }));
      await fixture.whenStable();

      expect(createRequest).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(
        host(fixture).querySelector('[data-group="documents"] input[type="checkbox"]'),
      );
    });
  });

  describe('when checking the followed request fails', () => {
    const CHECK_AGAIN = 'Volver a consultar';
    const unavailable = (): HttpErrorResponse => new HttpErrorResponse({ status: 503 });

    const alerts = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): string =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="alert"]'))
        .map(alert => alert.textContent ?? '')
        .join(' ');

    const checkAgainButton = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
    ): HTMLButtonElement | undefined =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.includes(CHECK_AGAIN));

    it('keeps the page alive and offers to check again when polling the request fails', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();

      followed.error.set(unavailable());
      fixture.detectChanges();

      expect(alerts(fixture)).toContain('No pudimos consultar el estado del pedido');
      expect(alerts(fixture)).toContain('El generador no está disponible ahora');
      expect(text(fixture)).toContain('Tus pedidos');
      checkAgainButton(fixture)?.click();
      expect(followed.reload).toHaveBeenCalledTimes(1);
    });

    it('keeps the last known status visible next to the error', () => {
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();

      followed.error.set(unavailable());
      fixture.detectChanges();

      expect(text(fixture)).toContain('El generador está escribiendo las preguntas');
    });

    it('explains the error even when the very first check fails, with nothing known yet', () => {
      const fixture = render();
      fillAndSubmit(fixture);

      followed.error.set(new HttpErrorResponse({ status: 404 }));
      fixture.detectChanges();

      expect(alerts(fixture)).toContain('El pedido no existe o no es tuyo.');
      expect(checkAgainButton(fixture)).toBeDefined();
    });

    it('stops polling while the check is failing and resumes once it answers again', () => {
      vi.useFakeTimers();
      const fixture = render();
      fillAndSubmit(fixture);
      followed.value.set(request({ status: 'GENERATING' }));
      fixture.detectChanges();

      followed.error.set(unavailable());
      fixture.detectChanges();
      vi.advanceTimersByTime(30_000);
      expect(followed.reload).not.toHaveBeenCalled();

      followed.error.set(undefined);
      fixture.detectChanges();
      vi.advanceTimersByTime(3_000);

      expect(followed.reload).toHaveBeenCalledTimes(1);
      expect(alerts(fixture)).not.toContain('No pudimos consultar');
    });
  });

  describe('retrying a failed request (HU92 CA4)', () => {
    const RETRY_LABEL = 'Volver a pedir con los mismos datos';

    /** What the service returned for the request: the only source of the retry. */
    const PARAMS: GenerationRequestParameters = {
      typePercent: { multipleChoice: 40, trueFalse: 30, shortAnswer: 10, openAnswer: 20 },
      difficultyPercent: { easy: 20, medium: 50, hard: 30 },
      documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }, { documentId: 'doc-2' }],
      focusTopic: 'normalización',
      instructions: 'Preguntas cortas, sin código.',
    };
    const EXPECTED_BODY = { kind: 'THEORY', totalQuestions: 5, ...PARAMS };

    const failedRequest = (overrides: Partial<GenerationRequest> = {}): GenerationRequest =>
      request({
        status: 'FAILED',
        failureCode: 'GENERATION_FAILED',
        totalQuestions: 5,
        parameters: PARAMS,
        ...overrides,
      });

    const retryButton = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
    ): HTMLButtonElement | undefined =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.includes(RETRY_LABEL));

    /** The professor opens a request listed from an earlier visit, as the server returns it. */
    const openFailed = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
      failed: GenerationRequest = failedRequest(),
    ): void => {
      const list = historyList(fixture);
      list.followed.emit(failed);
      followed.value.set(failed);
      fixture.detectChanges();
    };

    const alertText = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): string =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('[role="alert"]'))
        .map(alert => alert.textContent ?? '')
        .join(' ');

    beforeEach(() => {
      requests.value.set({ items: [failedRequest()] });
    });

    it('scenario 3 - sends again a request from a previous visit with the exact body built from its status', () => {
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();

      expect(createRequest).toHaveBeenCalledTimes(1);
      const [cohortId, payload, key] = createRequest.mock.calls[0] as [string, unknown, string];
      expect(cohortId).toBe('c-1');
      expect(payload).toEqual(EXPECTED_BODY);
      expect(key).toMatch(/^[0-9a-f-]{36}$/);
      const list = historyList(fixture);
      expect(list.followedId()).toBe('req-2');
      expect(requests.reload).toHaveBeenCalled();
    });

    it('scenario 3 - the old request stays listed as failed and the new one is announced', () => {
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      expect(createRequest).toHaveBeenCalledTimes(1);
      followed.value.set(request({ id: 'req-2', status: 'PENDING' }));
      requests.value.set({ items: [request({ id: 'req-2', status: 'PENDING' }), failedRequest()] });
      fixture.detectChanges();

      const list = historyList(fixture);
      expect(list.requests().map(item => [item.id, item.status])).toEqual([
        ['req-2', 'PENDING'],
        ['req-1', 'FAILED'],
      ]);
      const liveRegion = (fixture.nativeElement as HTMLElement).querySelector('#followed-status');
      expect(liveRegion?.textContent).toContain('Tu pedido está en cola');
    });

    it('retries with the parameters of the failed request, not the ones typed in the form afterwards', () => {
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      form(fixture).value.set(validForm({ focusTopic: 'otro tema', instructions: 'otras' }));
      openFailed(fixture);

      retryButton(fixture)?.click();

      expect(createRequest.mock.calls[0][1]).toEqual(EXPECTED_BODY);
    });

    it('does not send null for what the request did not ask for', () => {
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(
        fixture,
        failedRequest({
          parameters: {
            typePercent: PARAMS.typePercent,
            difficultyPercent: PARAMS.difficultyPercent,
            documents: [{ documentId: 'doc-1' }],
          },
        }),
      );

      retryButton(fixture)?.click();

      const payload = createRequest.mock.calls[0][1] as Record<string, unknown>;
      expect(Object.keys(payload).sort()).toEqual([
        'difficultyPercent',
        'documents',
        'kind',
        'totalQuestions',
        'typePercent',
      ]);
      expect(Object.keys((payload['documents'] as object[])[0])).toEqual(['documentId']);
      expect(JSON.stringify(payload)).not.toContain('null');
    });

    it('reuses the key when a retry is clicked again after a network error', () => {
      createRequest
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();
      retryButton(fixture)?.click();

      expect(createRequest).toHaveBeenCalledTimes(2);
      expect(createRequest.mock.calls[1][2]).toBe(createRequest.mock.calls[0][2]);
    });

    it('HU92 - behind authInterceptor, a 422 also gets a new key for the next retry', () => {
      createRequest
        .mockReturnValueOnce(throwError(() => apiError(422, { error: 'idempotency_key_reused' })))
        .mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();
      retryButton(fixture)?.click();

      expect(createRequest.mock.calls[1][2]).not.toBe(createRequest.mock.calls[0][2]);
    });

    it('HU92 - behind authInterceptor, a rejected retry (400) says it cannot be repeated as it is', () => {
      createRequest.mockReturnValueOnce(
        throwError(() =>
          apiError(400, { error: 'validation_error', violations: ['documents: retirado'] }),
        ),
      );
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();

      expect(alertText(fixture)).toContain('no se puede repetir tal cual');
      expect(retryButton(fixture)).toBeUndefined();
    });

    it('uses a new key for the next retry after a 422 idempotency_key_reused', () => {
      createRequest
        .mockReturnValueOnce(
          throwError(
            () =>
              new HttpErrorResponse({ status: 422, error: { error: 'idempotency_key_reused' } }),
          ),
        )
        .mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();
      retryButton(fixture)?.click();

      expect(createRequest).toHaveBeenCalledTimes(2);
      expect(createRequest.mock.calls[1][2]).not.toBe(createRequest.mock.calls[0][2]);
    });

    it.each([
      ['is rejected with 400', throwError(() => new HttpErrorResponse({ status: 400 }))],
      ['succeeds', of(request({ id: 'req-2' }))],
    ])('keeps the key of a pending form submission when a retry %s', (_case, retryAnswer) => {
      createRequest
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValueOnce(retryAnswer)
        .mockReturnValueOnce(of(request({ id: 'req-3' })));
      const fixture = render();
      fillAndSubmit(fixture);
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();
      form(fixture).submitted.emit();
      fixture.detectChanges();

      // The lost submission may have created a request: only its own key avoids a duplicate.
      expect(createRequest).toHaveBeenCalledTimes(3);
      expect(createRequest.mock.calls[2][2]).toBe(createRequest.mock.calls[0][2]);
    });

    it('keeps the key of a pending retry when a form submission succeeds', () => {
      createRequest
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValueOnce(of(request({ id: 'req-3' })))
        .mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);
      retryButton(fixture)?.click();
      fixture.detectChanges();

      fillAndSubmit(fixture);
      openFailed(fixture);
      retryButton(fixture)?.click();

      expect(createRequest).toHaveBeenCalledTimes(3);
      expect(createRequest.mock.calls[2][2]).toBe(createRequest.mock.calls[0][2]);
    });

    it('does not send the retry twice while the first one is in flight', () => {
      createRequest.mockReturnValueOnce(new Subject<GenerationRequest>());
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      retryButton(fixture)?.click();

      expect(createRequest).toHaveBeenCalledTimes(1);
    });

    it('shows why a retry failed, announced as an alert, and keeps the retry available', () => {
      createRequest.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 429,
              error: { error: 'quota_exceeded', retryAfter: 600 },
            }),
        ),
      );
      const fixture = render();
      openFailed(fixture);

      retryButton(fixture)?.click();
      fixture.detectChanges();

      expect(alertText(fixture)).toContain('Podés volver a intentar en 10 min.');
      expect(retryButton(fixture)?.disabled).toBe(false);
    });

    describe('when the service rejects the repeated request with 400', () => {
      const reject = (): HttpErrorResponse =>
        new HttpErrorResponse({
          status: 400,
          error: {
            error: 'validation_error',
            violations: ['documents: el documento fue retirado'],
          },
        });

      it('explains that it cannot be repeated as it is, in an alert, and does not send again by itself', () => {
        createRequest.mockReturnValueOnce(throwError(reject));
        const fixture = render();
        openFailed(fixture);

        retryButton(fixture)?.click();
        fixture.detectChanges();

        expect(alertText(fixture)).toContain('no se puede repetir tal cual');
        expect(alertText(fixture)).not.toContain('documento fue retirado');
        expect(createRequest).toHaveBeenCalledTimes(1);
        expect(retryButton(fixture)).toBeUndefined();
      });

      it('offers to adjust the request inside the explanation instead of repeating it', () => {
        createRequest.mockReturnValueOnce(throwError(reject));
        const fixture = render();
        openFailed(fixture);

        retryButton(fixture)?.click();
        fixture.detectChanges();

        const alert = Array.from(
          (fixture.nativeElement as HTMLElement).querySelectorAll('[role="alert"]'),
        ).find(candidate => candidate.textContent?.includes('tal cual'));
        expect(alert?.textContent).toContain('Ajustar el pedido');
        expect(createRequest).toHaveBeenCalledTimes(1);
      });

      it('clears the explanation once another request is followed', () => {
        createRequest.mockReturnValueOnce(throwError(reject));
        const fixture = render();
        openFailed(fixture);

        retryButton(fixture)?.click();
        fixture.detectChanges();
        openFailed(fixture, failedRequest({ id: 'req-2', failureCode: 'GENERATION_FAILED' }));

        expect(alertText(fixture)).not.toContain('tal cual');
      });
    });

    it('never writes the instructions of the request to the console or to browser storage', () => {
      const secret = 'INSTRUCCION-SECRETA';
      const consoleSpies = (['debug', 'error', 'info', 'log', 'warn'] as const).map(method =>
        vi.spyOn(console, method).mockImplementation(() => undefined),
      );
      createRequest.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400 })));
      const fixture = render();
      openFailed(fixture, failedRequest({ parameters: { ...PARAMS, instructions: secret } }));

      retryButton(fixture)?.click();
      fixture.detectChanges();

      expect(createRequest.mock.calls[0][1]).toMatchObject({ instructions: secret });
      expect(JSON.stringify(consoleSpies.map(spy => spy.mock.calls))).not.toContain(secret);
      expect(JSON.stringify({ ...localStorage })).not.toContain(secret);
      expect(JSON.stringify({ ...sessionStorage })).not.toContain(secret);
      vi.restoreAllMocks();
    });

    it('does not offer to retry when the same request would fail again, even with its parameters', () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ failureCode: 'INSUFFICIENT_MATERIAL' }));

      expect(retryButton(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('más documentos o más páginas');
    });

    it('does not offer to retry a request that came without parameters, and does not break', () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ parameters: undefined }));

      expect(retryButton(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('No se pudieron generar las preguntas');
    });

    it.each(['PENDING', 'GENERATING', 'READY'] as const)(
      'does not offer to retry a %s request',
      status => {
        const fixture = render();
        openFailed(fixture, failedRequest({ status, failureCode: undefined }));

        expect(retryButton(fixture)).toBeUndefined();
      },
    );
  });

  describe('adjusting a failed request (HU92 CA4)', () => {
    const ADJUST_LABEL = 'Ajustar el pedido';
    const RETRY_LABEL = 'Volver a pedir con los mismos datos';
    const INSUFFICIENT_HINT =
      'El material no alcanzó: sumá documentos o páginas, o pedí menos preguntas.';
    const INVALID_HINT = 'Algo del pedido ya no es válido: revisá el material y las indicaciones.';

    /** doc-gone is not in the material of the cohort any more; doc-1 is. */
    const PARAMS: GenerationRequestParameters = {
      typePercent: { multipleChoice: 40, trueFalse: 30, shortAnswer: 10, openAnswer: 20 },
      difficultyPercent: { easy: 20, medium: 50, hard: 30 },
      documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }, { documentId: 'doc-gone' }],
      focusTopic: 'normalización',
      instructions: 'Preguntas cortas, sin código.',
    };

    const failedRequest = (overrides: Partial<GenerationRequest> = {}): GenerationRequest =>
      request({
        status: 'FAILED',
        failureCode: 'INSUFFICIENT_MATERIAL',
        totalQuestions: 5,
        parameters: PARAMS,
        ...overrides,
      });

    const buttonByLabel = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
      label: string,
    ): HTMLButtonElement | undefined =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.includes(label));

    const openFailed = (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
      failed: GenerationRequest = failedRequest(),
    ): void => {
      const list = historyList(fixture);
      list.followed.emit(failed);
      followed.value.set(failed);
      fixture.detectChanges();
    };

    /** Clicks "Ajustar el pedido" and lets the focus move, which happens after the render. */
    const adjust = async (
      fixture: ComponentFixture<QuestionGeneratorPageComponent>,
    ): Promise<void> => {
      buttonByLabel(fixture, ADJUST_LABEL)?.click();
      fixture.detectChanges();
      await fixture.whenStable();
    };

    const heading = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('#request-heading')!;

    beforeEach(() => {
      requests.value.set({ items: [failedRequest()] });
    });

    it('offers "Ajustar el pedido" and not the plain retry when the material was not enough', () => {
      const fixture = render();
      openFailed(fixture);

      expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeDefined();
      expect(buttonByLabel(fixture, RETRY_LABEL)).toBeUndefined();
    });

    it('offers "Ajustar el pedido" and not the plain retry when the request is no longer valid', () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ failureCode: 'INVALID_REQUEST' }));

      expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeDefined();
      expect(buttonByLabel(fixture, RETRY_LABEL)).toBeUndefined();
    });

    it('points the failure message to the button it offers', () => {
      const fixture = render();
      openFailed(fixture);

      const region = (fixture.nativeElement as HTMLElement).querySelector('#followed-status');
      expect(region?.textContent).toContain('Usá "Ajustar el pedido" para corregirlo.');
    });

    it('does not offer to adjust a request that came without parameters, nor mention the button', () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ parameters: undefined }));

      expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeUndefined();
      expect(text(fixture)).not.toContain('Ajustar el pedido');
    });

    it('keeps the plain retry, and no adjustment, for a failure the same request may pass', () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ failureCode: 'GENERATION_FAILED' }));

      expect(buttonByLabel(fixture, RETRY_LABEL)).toBeDefined();
      expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeUndefined();
    });

    it('does not offer to adjust when the form is not on the page (no material to choose from)', () => {
      material.value.set({ items: [] });
      const fixture = render();
      openFailed(fixture);

      expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeUndefined();
    });

    it('preloads the form with the parameters of the failed request, without the document that is gone', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);

      // HU120: the 5 questions at 40/30/10/20 % and 20/50/30 %, counted as llm-service does.
      expect(form(fixture).value()).toEqual({
        typeCount: { ...EMPTY_TYPE_PERCENT, multipleChoice: 2, trueFalse: 2, openAnswer: 1 },
        typePlans: {
          MULTIPLE_CHOICE: { mode: 'CUSTOM', custom: { easy: 1, medium: 1, hard: 0 }, choices: [] },
          TRUE_FALSE: { mode: 'CUSTOM', custom: { easy: 0, medium: 2, hard: 0 }, choices: [] },
          OPEN_ANSWER: { mode: 'CUSTOM', custom: { easy: 0, medium: 0, hard: 1 }, choices: [] },
        },
        documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }],
        focusTopic: 'normalización',
        instructions: 'Preguntas cortas, sin código.',
      });
      expect(createRequest).not.toHaveBeenCalled();
    });

    it('says how many documents it removed', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);

      expect(text(fixture)).toContain('Quitamos 1 documento que ya no está disponible.');
    });

    it('says which document lost its page range, by its title', async () => {
      const fixture = render();
      openFailed(
        fixture,
        failedRequest({
          parameters: { ...PARAMS, documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 99 }] },
        }),
      );

      await adjust(fixture);

      expect(form(fixture).value().documents).toEqual([
        { documentId: 'doc-1', pageFrom: null, pageTo: null },
      ]);
      expect(text(fixture)).toContain(
        'Quitamos el rango de páginas de "Apuntes.pdf" porque el documento cambió.',
      );
      expect(text(fixture)).not.toContain('Quitamos 0');
    });

    it('does not announce removals when nothing had to be removed', async () => {
      const fixture = render();
      openFailed(
        fixture,
        failedRequest({ parameters: { ...PARAMS, documents: [{ documentId: 'doc-1' }] } }),
      );

      await adjust(fixture);

      expect(text(fixture)).not.toContain('Quitamos');
    });

    it('moves the focus to the heading of the form', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);

      expect(document.activeElement).toBe(heading(fixture));
      expect(heading(fixture).getAttribute('tabindex')).toBe('-1');
    });

    it('describes the heading with the hint for the material that was not enough', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);

      const notice = (fixture.nativeElement as HTMLElement).querySelector(
        `#${heading(fixture).getAttribute('aria-describedby')}`,
      );
      expect(notice?.textContent).toContain(INSUFFICIENT_HINT);
      expect(notice?.textContent).not.toContain(INVALID_HINT);
    });

    it('describes the heading with the hint for a request that is no longer valid', async () => {
      const fixture = render();
      openFailed(fixture, failedRequest({ failureCode: 'INVALID_REQUEST' }));

      await adjust(fixture);

      const notice = (fixture.nativeElement as HTMLElement).querySelector(
        `#${heading(fixture).getAttribute('aria-describedby')}`,
      );
      expect(notice?.textContent).toContain(INVALID_HINT);
    });

    it('announces the notice once: through the focus, not as a second live region', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);

      const notice = (fixture.nativeElement as HTMLElement).querySelector('#adjust-notice');
      expect(notice?.querySelector('[role="status"], [role="alert"], [aria-live]')).toBeNull();
    });

    it('HU120 - closes the notice with its X and keeps the loaded form', async () => {
      const fixture = render();
      openFailed(fixture);
      await adjust(fixture);
      const loaded = form(fixture).value();

      (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('#adjust-notice button[aria-label="Cerrar el aviso"]')
        ?.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect((fixture.nativeElement as HTMLElement).querySelector('#adjust-notice')).toBeNull();
      expect(form(fixture).value()).toEqual(loaded);
      expect(document.activeElement).toBe(heading(fixture));
    });

    it('sends the adjusted form as a NEW request with a NEW key, and the old one stays failed', async () => {
      createRequest
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      fillAndSubmit(fixture, validForm());
      openFailed(fixture);

      await adjust(fixture);
      // HU120: the professor drops a type; the others keep their difficulties.
      form(fixture).value.update(current => ({
        ...current,
        typeCount: { ...current.typeCount, openAnswer: 0 },
      }));
      form(fixture).submitted.emit();
      fixture.detectChanges();

      expect(createRequest).toHaveBeenCalledTimes(2);
      const [cohortId, payload, key] = createRequest.mock.calls[1] as [string, unknown, string];
      expect(cohortId).toBe('c-1');
      expect(payload).toEqual({
        kind: 'THEORY',
        totalQuestions: 4,
        typePercent: { multipleChoice: 50, trueFalse: 50, shortAnswer: 0, openAnswer: 0 },
        difficultyPercent: { easy: 25, medium: 75, hard: 0 },
        distribution: [
          { type: 'MULTIPLE_CHOICE', easy: 1, medium: 1, hard: 0 },
          { type: 'TRUE_FALSE', easy: 0, medium: 2, hard: 0 },
        ],
        documents: [{ documentId: 'doc-1', pageFrom: 2, pageTo: 3 }],
        focusTopic: 'normalización',
        instructions: 'Preguntas cortas, sin código.',
      });
      expect(key).toMatch(/^[0-9a-f-]{36}$/);
      expect(key).not.toBe(createRequest.mock.calls[0][2]);
      requests.value.set({ items: [request({ id: 'req-2' }), failedRequest()] });
      fixture.detectChanges();
      const list = historyList(fixture);
      expect(list.requests().map(item => [item.id, item.status])).toEqual([
        ['req-2', 'PENDING'],
        ['req-1', 'FAILED'],
      ]);
    });

    it('still validates the adjusted form before sending it', async () => {
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);
      form(fixture).value.update(current => ({ ...current, documents: [] }));
      form(fixture).submitted.emit();
      fixture.detectChanges();

      expect(createRequest).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('Elegí al menos un documento del material del curso.');
    });

    it('removes the notice once the adjusted request is sent', async () => {
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture);

      await adjust(fixture);
      form(fixture).submitted.emit();
      fixture.detectChanges();
      // Sending moved to «Tus pedidos»: back to the form to see that its notice is gone.
      form(fixture);

      expect(text(fixture)).not.toContain(INSUFFICIENT_HINT);
      expect(heading(fixture).hasAttribute('aria-describedby')).toBe(false);
    });

    describe('when the service rejects the plain retry with 400', () => {
      const rejected = (): HttpErrorResponse =>
        new HttpErrorResponse({
          status: 400,
          error: {
            error: 'validation_error',
            violations: ['documents: el documento fue retirado'],
          },
        });

      const openRejected = (fixture: ComponentFixture<QuestionGeneratorPageComponent>): void => {
        createRequest.mockReturnValueOnce(throwError(rejected));
        openFailed(fixture, failedRequest({ failureCode: 'GENERATION_FAILED' }));
        buttonByLabel(fixture, RETRY_LABEL)?.click();
        fixture.detectChanges();
      };

      it('offers "Ajustar el pedido" inside the explanation', () => {
        const fixture = render();
        openRejected(fixture);

        const alert = Array.from(
          (fixture.nativeElement as HTMLElement).querySelectorAll('[role="alert"]'),
        ).find(candidate => candidate.textContent?.includes('tal cual'));
        expect(alert).toBeDefined();
        expect(alert?.textContent).toContain(ADJUST_LABEL);
        expect(alert?.textContent).not.toContain('documento fue retirado');
      });

      it('preloads the form with the hint for a request that is no longer valid', async () => {
        const fixture = render();
        openRejected(fixture);

        await adjust(fixture);

        expect(form(fixture).value().documents).toEqual([
          { documentId: 'doc-1', pageFrom: 2, pageTo: 3 },
        ]);
        const notice = (fixture.nativeElement as HTMLElement).querySelector('#adjust-notice');
        expect(notice?.textContent).toContain(INVALID_HINT);
        expect(document.activeElement).toBe(heading(fixture));
      });

      it('does not offer it before the service rejected anything', () => {
        const fixture = render();
        openFailed(fixture, failedRequest({ failureCode: 'GENERATION_FAILED' }));

        expect(buttonByLabel(fixture, ADJUST_LABEL)).toBeUndefined();
      });
    });

    it('never writes the instructions to the console or to browser storage', async () => {
      const secret = 'INSTRUCCION-SECRETA';
      const consoleSpies = (['debug', 'error', 'info', 'log', 'warn'] as const).map(method =>
        vi.spyOn(console, method).mockImplementation(() => undefined),
      );
      createRequest.mockReturnValueOnce(of(request({ id: 'req-2' })));
      const fixture = render();
      openFailed(fixture, failedRequest({ parameters: { ...PARAMS, instructions: secret } }));

      await adjust(fixture);
      form(fixture).submitted.emit();
      fixture.detectChanges();

      expect(form(fixture).value().instructions).toBe(secret);
      expect(createRequest.mock.calls[0][1]).toMatchObject({ instructions: secret });
      expect(JSON.stringify(consoleSpies.map(spy => spy.mock.calls))).not.toContain(secret);
      expect(JSON.stringify({ ...localStorage })).not.toContain(secret);
      expect(JSON.stringify({ ...sessionStorage })).not.toContain(secret);
      vi.restoreAllMocks();
    });
  });
});

describe('generationMood', () => {
  it('thinks while the request is not finished', () => {
    expect(generationMood('PENDING')).toBe('thinking');
    expect(generationMood('GENERATING')).toBe('thinking');
  });

  it('is happy when the draft is ready', () => {
    expect(generationMood('READY')).toBe('happy');
  });

  it('does not mistake another failure code for the AI being off', () => {
    expect(generationMood('FAILED', 'ai_disabled')).toBe('oops');
    expect(generationMood('FAILED', '')).toBe('oops');
    expect(generationMood('FAILED', 'INVALID_REQUEST')).toBe('oops');
  });

  it('is switched off when the course does not use AI and startled by any other failure', () => {
    expect(generationMood('FAILED', 'AI_DISABLED')).toBe('offline');
    expect(generationMood('FAILED', 'GENERATION_FAILED')).toBe('oops');
    expect(generationMood('FAILED')).toBe('oops');
  });
});
