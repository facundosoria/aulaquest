import { ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import { describe, expect, it, vi } from 'vitest';

import { ReviewAuthoringError, createHttpReviewAuthoring } from './review-authoring-http';

const baseUrl = 'https://gateway.example';
const attemptId = 'a-1001';
const token = 'review-token-secret';
const endpoint = `${baseUrl}/api/practical-challenge/public/review/attempts/${attemptId}/review`;

const stateBody = {
  comments: [
    {
      comment_id: 'c-1',
      path: 'src/Main.java',
      start_line: 10,
      end_line: 12,
      body: 'This branch is unreachable',
      suggestion: 'return null;',
    },
  ],
  summary: 'Check the branch in Main',
  published: false,
  published_at: null,
  tests: [
    { name: 'MainTest.computes', status: 'PASSED', duration_ms: 12, message: null },
    { name: 'MainTest.ignores', status: 'SKIPPED', duration_ms: null, message: 'not available' },
  ],
  template_diff: '--- a/src/Main.java\n+++ b/src/Main.java\n',
  template_diff_truncated: true,
};

function jsonResponse(body: unknown, init: ResponseInit = {}): Response {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
    ...init,
  });
}

describe('http review authoring', () => {
  it('reads the review with the bearer and the contract header', async () => {
    const fetchMock = vi.fn<typeof fetch>(() => Promise.resolve(jsonResponse(stateBody)));
    const authoring = createHttpReviewAuthoring({ baseUrl, attemptId, token, fetch: fetchMock });

    const state = await authoring.state();

    expect(fetchMock).toHaveBeenCalledWith(
      endpoint,
      expect.objectContaining({ method: 'GET', redirect: 'error' }),
    );
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit;
    const headers = new Headers(init.headers);
    expect(headers.get('Authorization')).toBe(`Bearer ${token}`);
    expect(headers.get(ASSESSMENT_CONTRACT_HEADER)).toBe(ASSESSMENT_CONTRACT_VERSION);
    expect(state.comments).toEqual([
      {
        commentId: 'c-1',
        path: 'src/Main.java',
        startLine: 10,
        endLine: 12,
        body: 'This branch is unreachable',
        suggestion: 'return null;',
      },
    ]);
    expect(state.summary).toBe('Check the branch in Main');
    expect(state.published).toBe(false);
    expect(state.tests[0]?.status).toBe('PASSED');
    expect(state.templateDiff).toContain('+++ b/src/Main.java');
    expect(state.templateDiffTruncated).toBe(true);
  });

  it('adds a comment with snake_case fields and keeps its suggestion', async () => {
    const fetchMock = vi.fn<typeof fetch>(() =>
      Promise.resolve(
        jsonResponse({
          comment_id: 'c-2',
          path: 'src/App.java',
          start_line: 4,
          end_line: 4,
          body: 'Use a constant',
          suggestion: 'private static final int MAX = 10;',
        }),
      ),
    );
    const authoring = createHttpReviewAuthoring({ baseUrl, attemptId, token, fetch: fetchMock });

    const comment = await authoring.addComment({
      path: 'src/App.java',
      startLine: 4,
      endLine: 4,
      body: 'Use a constant',
      suggestion: 'private static final int MAX = 10;',
    });

    expect(fetchMock).toHaveBeenCalledWith(
      `${endpoint}/comments`,
      expect.objectContaining({ method: 'POST' }),
    );
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit;
    expect(new Headers(init.headers).get('Content-Type')).toBe('application/json');
    expect(typeof init.body).toBe('string');
    expect(JSON.parse(init.body as string)).toEqual({
      path: 'src/App.java',
      start_line: 4,
      end_line: 4,
      body: 'Use a constant',
      suggestion: 'private static final int MAX = 10;',
    });
    expect(comment.commentId).toBe('c-2');
    expect(comment.suggestion).toBe('private static final int MAX = 10;');
  });

  it('edits and deletes a draft comment', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        jsonResponse({
          comment_id: 'c-2',
          path: 'src/App.java',
          start_line: 5,
          end_line: 5,
          body: 'Edited',
          suggestion: null,
        }),
      )
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    const authoring = createHttpReviewAuthoring({ baseUrl, attemptId, token, fetch: fetchMock });

    const edited = await authoring.editComment('c-2', {
      path: 'src/App.java',
      startLine: 5,
      endLine: 5,
      body: 'Edited',
      suggestion: null,
    });
    await authoring.deleteComment('c-2');

    expect(edited.body).toBe('Edited');
    expect(fetchMock.mock.calls[0]?.[0]).toBe(`${endpoint}/comments/c-2`);
    expect(fetchMock.mock.calls[0]?.[1]).toEqual(expect.objectContaining({ method: 'PATCH' }));
    expect(fetchMock.mock.calls[1]?.[1]).toEqual(expect.objectContaining({ method: 'DELETE' }));
  });

  it('saves the draft summary without publishing it', async () => {
    const fetchMock = vi.fn<typeof fetch>(() => Promise.resolve(jsonResponse(stateBody)));
    const authoring = createHttpReviewAuthoring({ baseUrl, attemptId, token, fetch: fetchMock });

    const state = await authoring.saveDraft('Looks good');

    expect(fetchMock).toHaveBeenCalledWith(
      `${endpoint}/draft`,
      expect.objectContaining({ method: 'POST' }),
    );
    const init = fetchMock.mock.calls[0]?.[1] as RequestInit;
    expect(typeof init.body).toBe('string');
    expect(JSON.parse(init.body as string)).toEqual({ summary: 'Looks good' });
    expect(state.published).toBe(false);
    expect(state.publishedAt).toBeNull();
  });

  it.each([
    [401, 'unauthorized'],
    [403, 'unauthorized'],
    [404, 'unavailable'],
    [409, 'conflict'],
    [500, 'unavailable'],
    [400, 'invalid'],
  ] as const)('maps HTTP %s to %s', async (status, kind) => {
    const authoring = createHttpReviewAuthoring({
      baseUrl,
      attemptId,
      token,
      fetch: () => Promise.resolve(new Response(null, { status })),
    });

    await expect(authoring.state()).rejects.toEqual(new ReviewAuthoringError(kind));
  });

  it('maps a network failure without echoing anything', async () => {
    const authoring = createHttpReviewAuthoring({
      baseUrl,
      attemptId,
      token,
      fetch: () => Promise.reject(new Error('socket closed')),
    });

    await expect(authoring.state()).rejects.toEqual(new ReviewAuthoringError('network'));
  });
});
