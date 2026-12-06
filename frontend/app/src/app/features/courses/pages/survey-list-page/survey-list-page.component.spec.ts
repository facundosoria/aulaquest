import { HttpResourceRef, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import { PendingSurvey } from '../../data-access/survey.models';
import { SurveysService } from '../../data-access/surveys.service';
import { SurveyListPageComponent } from './survey-list-page.component';

const PENDING_URL = '/api/course/students/me/pending-surveys';
const LOAD_ERROR =
  'No pudimos cargar las encuestas pendientes. Tocá Reintentar; si sigue pasando, probá de nuevo en unos minutos.';

/** A pending survey as the backend sends it. */
function pendingSurvey(cohortId: string): Record<string, string> {
  return {
    survey_id: `s-${cohortId}`,
    cohort_id: cohortId,
    subject_name: 'PROGRAMACIÓN III',
    title: 'Evaluación Docente',
    description: 'Obligatoria',
  };
}

describe('SurveyListPageComponent', () => {
  let fixture: ComponentFixture<SurveyListPageComponent>;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.spyOn>;

  /**
   * @param failure when given, the read answers with this error, as the auth interceptor leaves it
   */
  async function render(failure?: unknown): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [SurveyListPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    if (failure !== undefined) {
      vi.spyOn(TestBed.inject(SurveysService), 'pendingSurveysResource').mockReturnValue({
        value: signal(undefined),
        error: signal(failure),
        isLoading: signal(false),
        hasValue: () => false,
        reload: () => true,
      } as unknown as HttpResourceRef<PendingSurvey[] | undefined>);
    }
    fixture = TestBed.createComponent(SurveyListPageComponent);
    fixture.detectChanges();
  }

  /** Answers the pending surveys read and lets the page draw the answer. */
  async function answer(
    body: Record<string, string>[] | null,
    init?: { status: number; statusText: string },
  ): Promise<void> {
    http.expectOne(PENDING_URL).flush(body, init);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  afterEach(() => {
    http?.verify();
    TestBed.resetTestingModule();
  });

  it('reads the pending surveys without the global error toast, since the page shows its own', async () => {
    await render();

    const read = http.expectOne(PENDING_URL);
    expect(read.request.method).toBe('GET');
    expect(read.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    read.flush([]);
  });

  it('lists the pending surveys and keeps them for the guard', async () => {
    await render();
    await answer([pendingSurvey('c-1'), pendingSurvey('c-2')]);

    expect(text()).toContain('Evaluación Docente');
    expect(
      TestBed.inject(SurveysService)
        .pendingSurveys()
        .map(survey => survey.cohortId),
    ).toEqual(['c-1', 'c-2']);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('opens the survey at once, replacing the list in the history, when it is the only one pending', async () => {
    await render();
    await answer([pendingSurvey('c-1')]);

    expect(navigate).toHaveBeenCalledWith(['/courses', 'c-1', 'survey'], { replaceUrl: true });
  });

  it('shows a translated text with the next step when the surveys fail to load', async () => {
    await render();
    await answer(null, { status: 503, statusText: 'Service Unavailable' });

    expect(text()).toContain(LOAD_ERROR);
  });

  it('shows the failure as an error state that is announced, with the retry inside it', async () => {
    await render();
    await answer(null, { status: 0, statusText: 'Unknown Error' });
    const state = (fixture.nativeElement as HTMLElement).querySelector('app-error-state');

    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    expect(state?.textContent).toContain(LOAD_ERROR);
    expect(state?.textContent).toContain('Reintentar');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).toBeNull();
  });

  it('shows the text of the backend code instead of its detail', async () => {
    // The auth interceptor hands a typed failure over; the resource keeps it as its error.
    const failure = new ApiError(
      {
        type: 'about:blank',
        title: 'Conflict',
        status: 409,
        detail: 'Enrollment of student s-1 is not active',
        instance: '/course/students/me/pending-surveys',
        requestId: 'req-1',
        code: 'COURSE_ENROLLMENT_INVALID_STATE',
      },
      null,
    );
    await render(failure);

    expect(text()).toContain(
      'La inscripción ya está en ese estado o no admite este cambio. Recargá la lista.',
    );
    expect(text()).not.toContain('is not active');
  });

  it('loads the surveys again from the retry button', async () => {
    await render();
    await answer(null, { status: 0, statusText: 'Unknown Error' });

    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();
    fixture.detectChanges();
    await answer([]);

    expect(text()).not.toContain(LOAD_ERROR);
    expect(text()).not.toContain('Reintentar');
  });
});
