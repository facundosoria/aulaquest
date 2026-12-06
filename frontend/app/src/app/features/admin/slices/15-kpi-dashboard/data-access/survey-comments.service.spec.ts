import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';

import {
  COMMENTS_PAGE_SIZE,
  MAX_COMMENT_PAGES,
  SurveyCommentsService,
  surveyCommentsEndpoint,
} from './survey-comments.service';

const COHORT = '3f2b8c1e-5a4d-4e6f-9a7b-1c2d3e4f5a6b';

/** A page of the T02 answer: `count` comments, each with the id of its answer, which must not travel on. */
const page = (count: number, from = 0): unknown[] =>
  Array.from({ length: count }, (_, index) => ({
    answerId: `answer-${from + index}`,
    questionText: '¿Qué mejorarías?',
    textValue: `Comentario ${from + index}`,
  }));

/** Number inside the text of a comment: the place it had in the T02 answer, newest first. */
const arrivalOf = (text: string): number => Number(text.replace('Comentario ', ''));

describe('SurveyCommentsService', () => {
  let get: ReturnType<typeof vi.fn>;
  let service: SurveyCommentsService;

  beforeEach(() => {
    get = vi.fn();
    TestBed.configureTestingModule({
      providers: [SurveyCommentsService, { provide: HttpGenericService, useValue: { get } }],
    });
    service = TestBed.inject(SurveyCommentsService);
  });

  afterEach(() => vi.restoreAllMocks());

  const answer = (...pages: unknown[][]): void => {
    for (const items of pages) get.mockReturnValueOnce(of(items));
  };

  /** Query params of the n-th request made to T02. */
  const paramsOf = (call: number): unknown =>
    (get.mock.calls[call] as [string, { params: unknown }])[1].params;

  /** Texts shown so far, in the order they are shown. */
  const shown = (): string[] => service.comments().map(comment => comment.text);

  it('asks for the first page of the cohort comments without raising a global error toast', () => {
    answer(page(2));

    service.load(COHORT);

    const [endpoint, options] = get.mock.calls[0] as [
      string,
      { params: Record<string, number>; context: HttpContext },
    ];
    expect(endpoint).toBe(surveyCommentsEndpoint(COHORT));
    expect(endpoint).toBe(`/course/course-cohorts/${COHORT}/survey/analytics/comments`);
    expect(options.params).toEqual({ page: 0, size: COMMENTS_PAGE_SIZE });
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('keeps only the question and the text of each comment, never the id of the answer', () => {
    answer(page(2));

    service.load(COHORT);

    const comments = service.comments();
    expect(comments).toHaveLength(2);
    for (const comment of comments) {
      expect(Object.keys(comment).sort()).toEqual(['questionText', 'text']);
    }
    expect(JSON.stringify(comments)).not.toContain('answer-');
  });

  it('reads every page before showing anything, and exposes the whole list at once', () => {
    answer(page(COMMENTS_PAGE_SIZE), page(COMMENTS_PAGE_SIZE, 20), page(5, 40));

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(3);
    expect([0, 1, 2].map(paramsOf)).toEqual([
      { page: 0, size: COMMENTS_PAGE_SIZE },
      { page: 1, size: COMMENTS_PAGE_SIZE },
      { page: 2, size: COMMENTS_PAGE_SIZE },
    ]);
    expect(service.comments()).toHaveLength(45);
    expect(service.hasLoaded()).toBe(true);
  });

  it('mixes the whole list across page borders before exposing it', () => {
    // With 0 every step swaps with the first place: a mix that moves items across page borders.
    vi.spyOn(Math, 'random').mockReturnValue(0);
    answer(page(COMMENTS_PAGE_SIZE), page(COMMENTS_PAGE_SIZE, 20), page(5, 40));

    service.load(COHORT);

    expect(
      shown()
        .slice(0, COMMENTS_PAGE_SIZE)
        .some(text => arrivalOf(text) >= COMMENTS_PAGE_SIZE),
    ).toBe(true);
    expect(shown().sort()).toEqual(
      Array.from({ length: 45 }, (_, index) => `Comentario ${index}`).sort(),
    );
  });

  it('supports paged envelope responses from T02 without requesting extra pages', () => {
    get.mockReturnValueOnce(
      of({
        content: page(COMMENTS_PAGE_SIZE),
        page: 0,
        size: COMMENTS_PAGE_SIZE,
        totalElements: 20,
        totalPages: 1,
      }),
    );

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(1);
    expect(service.comments()).toHaveLength(20);
    expect(service.hasLoaded()).toBe(true);
    expect(service.isTruncated()).toBe(false);
  });

  it('reads all pages when T02 returns a multi-page envelope response', () => {
    get.mockReturnValueOnce(of({ content: page(2, 0), page: 0, totalPages: 2 }));
    get.mockReturnValueOnce(of({ content: page(2, 2), page: 1, totalPages: 2 }));

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(2);
    expect(service.comments()).toHaveLength(4);
  });

  it('reads nested Spring PagedModel pages even when the server caps the requested size', () => {
    get.mockReturnValueOnce(
      of({ content: page(2), page: { number: 0, size: 2, totalElements: 3, totalPages: 2 } }),
    );
    get.mockReturnValueOnce(
      of({ content: page(1, 2), page: { number: 1, size: 2, totalElements: 3, totalPages: 2 } }),
    );

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(2);
    expect(service.comments()).toHaveLength(3);
    expect(service.isTruncated()).toBe(false);
  });

  it('deduplicates overlapping answers without exposing their identifiers', () => {
    get.mockReturnValueOnce(of({ content: page(2), page: 0, totalPages: 2 }));
    get.mockReturnValueOnce(of({ content: page(2, 1), page: 1, totalPages: 2 }));

    service.load(COHORT);

    expect(service.comments()).toHaveLength(3);
    expect(new Set(shown()).size).toBe(3);
    expect(JSON.stringify(service.comments())).not.toContain('answer-');
  });

  it('stops a repeated legacy page rather than duplicating the complete collection', () => {
    get.mockReturnValue(of(page(COMMENTS_PAGE_SIZE)));

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(2);
    expect(service.comments()).toHaveLength(COMMENTS_PAGE_SIZE);
    expect(service.isTruncated()).toBe(true);
  });

  it('uses a server-reported page size when counters are omitted', () => {
    get.mockReturnValueOnce(of({ content: page(2), size: 2 }));
    get.mockReturnValueOnce(of({ content: page(1, 2), size: 2 }));
    service.load(COHORT);
    expect(get).toHaveBeenCalledTimes(2);
    expect(service.comments()).toHaveLength(3);
  });

  it('exposes the upstream total and resets it when another load begins', () => {
    get.mockReturnValueOnce(of({ content: page(2), page: 0, totalPages: 1, totalElements: 2 }));
    service.load(COHORT);
    expect(service.reportedTotal()).toBe(2);
    get.mockReturnValueOnce(of([]));
    service.load(COHORT);
    expect(service.reportedTotal()).toBeNull();
  });

  it('bounds loaded texts when a server ignores the requested page size', () => {
    get.mockReturnValueOnce(
      of({ content: page(COMMENTS_PAGE_SIZE * MAX_COMMENT_PAGES + 1), page: 0, totalPages: 1 }),
    );
    service.load(COHORT);
    expect(service.comments()).toHaveLength(COMMENTS_PAGE_SIZE * MAX_COMMENT_PAGES);
    expect(service.isTruncated()).toBe(true);
  });

  it('retains distinct answers with identical texts rather than deduplicating their content', () => {
    get.mockReturnValueOnce(
      of([
        { answerId: 'one', questionText: 'Question', textValue: 'Same answer' },
        { answerId: 'two', questionText: 'Question', textValue: 'Same answer' },
      ]),
    );
    service.load(COHORT);
    expect(service.comments()).toHaveLength(2);
  });

  it('stops reading at the page limit, so a cohort cannot ask for pages without end', () => {
    let nextAnswer = 0;
    get.mockImplementation(() => {
      const items = page(COMMENTS_PAGE_SIZE, nextAnswer);
      nextAnswer += COMMENTS_PAGE_SIZE;
      return of(items);
    });

    service.load(COHORT);

    expect(get).toHaveBeenCalledTimes(MAX_COMMENT_PAGES);
    expect(service.hasLoaded()).toBe(true);
    expect(service.isTruncated()).toBe(true);
  });

  it('says it was cut only when the limit left comments out, and forgets it with another cohort', () => {
    get.mockReturnValueOnce(of(page(3)));
    service.load(COHORT);
    expect(service.isTruncated()).toBe(false);

    get.mockReturnValue(of(page(COMMENTS_PAGE_SIZE)));
    service.load(COHORT);
    expect(service.isTruncated()).toBe(true);

    get.mockReset();
    get.mockReturnValueOnce(of(page(3)));
    service.load('9a1d4e2f-7b6c-4a8d-8e5f-2b3c4d5e6f7a');
    expect(service.isTruncated()).toBe(false);
  });

  it('starts over when another cohort is loaded', () => {
    answer(page(COMMENTS_PAGE_SIZE), page(1), page(1));

    service.load(COHORT);
    service.load('9a1d4e2f-7b6c-4a8d-8e5f-2b3c4d5e6f7a');

    expect(service.comments()).toHaveLength(1);
    expect(paramsOf(2)).toEqual({ page: 0, size: COMMENTS_PAGE_SIZE });
  });

  it('asks for nothing when the id cannot be a cohort id, and shows no comments', () => {
    service.load('c-101');

    expect(get).not.toHaveBeenCalled();
    expect(service.comments()).toEqual([]);
  });

  it('shows nothing while a page failed, and a retry asks for the same page and goes on', () => {
    answer(page(COMMENTS_PAGE_SIZE));
    get.mockReturnValueOnce(throwError(() => new Error('boom')));

    service.load(COHORT);

    expect(service.hasError()).toBe(true);
    expect(service.hasLoaded()).toBe(false);
    expect(service.comments()).toEqual([]);

    answer(page(2, COMMENTS_PAGE_SIZE));
    service.retry();

    expect(paramsOf(2)).toEqual({ page: 1, size: COMMENTS_PAGE_SIZE });
    expect(service.hasError()).toBe(false);
    expect(service.hasLoaded()).toBe(true);
    expect(service.comments()).toHaveLength(COMMENTS_PAGE_SIZE + 2);
  });

  it('is loading while the answer is on its way, and has loaded once it came', () => {
    const pending = new Observable<unknown[]>(() => undefined);
    get.mockReturnValueOnce(pending);

    service.load(COHORT);

    expect(service.isLoading()).toBe(true);
    expect(service.hasLoaded()).toBe(false);

    answer(page(1));
    service.load(COHORT);

    expect(service.isLoading()).toBe(false);
    expect(service.hasLoaded()).toBe(true);
  });
});
