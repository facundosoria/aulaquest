import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import {
  OPEN_ANSWER_RUBRICS_PATH,
  OpenAnswerRubricService,
  rubricSuggestionsEndpoint,
} from './open-answer-rubric.service';
import { describeGeneratorError } from './question-generator.rules';

describe('OpenAnswerRubricService (D19, L5)', () => {
  const setup = (): {
    service: OpenAnswerRubricService;
    get: ReturnType<typeof vi.fn>;
    post: ReturnType<typeof vi.fn>;
  } => {
    const get = vi.fn().mockReturnValue(of({ rubrics: [] }));
    const post = vi.fn().mockReturnValue(of({}));
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: HttpGenericService, useValue: { get, post, resource: vi.fn() } },
      ],
    });
    return { service: TestBed.inject(OpenAnswerRubricService), get, post };
  };

  it('builds the paths of llm-service', () => {
    expect(OPEN_ANSWER_RUBRICS_PATH).toBe('/llm/v1/open-answer-rubrics');
    expect(rubricSuggestionsEndpoint('course-1')).toBe(
      '/llm/v1/courses/course-1/open-answer-rubric-suggestions',
    );
  });

  it('encodes the course in the path of the assistant', () => {
    expect(rubricSuggestionsEndpoint('a/b?c')).toBe(
      '/llm/v1/courses/a%2Fb%3Fc/open-answer-rubric-suggestions',
    );
  });

  it('encodes the course in the path of the assistant', () => {
    expect(rubricSuggestionsEndpoint('a/b?c')).toBe(
      '/llm/v1/courses/a%2Fb%3Fc/open-answer-rubric-suggestions',
    );
  });

  it('reads the catalog without raising the global toast', () => {
    const { service, get } = setup();

    service.list().subscribe();

    expect(get).toHaveBeenCalledWith('/llm/v1/open-answer-rubrics', expect.anything());
  });

  it('asks the assistant for the course of the question', () => {
    const { service, post } = setup();

    service.suggest('course-1', { questionStatement: 'Explique la herencia' }).subscribe();

    expect(post).toHaveBeenCalledWith(
      '/llm/v1/courses/course-1/open-answer-rubric-suggestions',
      { questionStatement: 'Explique la herencia' },
      expect.anything(),
    );
  });

  it('words the failures of the assistant with its own texts, by the same contract', () => {
    setup();
    const i18n = TestBed.inject(I18nPort);
    const t = (key: string, params?: Record<string, string | number>): string =>
      i18n.t(key, params);
    const failure = (status: number, error?: string): HttpErrorResponse =>
      new HttpErrorResponse({ status, error: { status, error } });
    const rubric = (error: unknown): string =>
      describeGeneratorError(error, t, 'theoretical.rubric.errors').message;

    expect(rubric(failure(409, 'ai_disabled'))).toContain('El asistente no está disponible');
    expect(rubric(failure(429, 'budget_exceeded'))).toContain('El asistente no tiene presupuesto');
    expect(rubric(failure(503))).toContain('El asistente no está disponible ahora');
    expect(rubric(failure(400))).toContain('El asistente rechazó el pedido');
    // The generator keeps its own words.
    expect(describeGeneratorError(failure(503), t).message).toContain('El generador');
  });
});
