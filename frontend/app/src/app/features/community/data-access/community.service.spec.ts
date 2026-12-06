// @vitest-environment jsdom
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { HttpContext, HttpParams } from '@angular/common/http';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import { CommunityService } from './community.service';
import {
  AttachmentDownloadUrl,
  AttachmentUploadUrl,
  AttachmentUploadUrlRequest,
  ConfirmAttachmentUploadRequest,
  PostAttachment,
  CohortCommunity,
  CohortMe,
  FeedPage,
  Forum,
  ModerationAuditPage,
  ModerationAuditQuery,
  PostComment,
  PostDetail,
  ThreadAnswer,
  VoteResponse,
} from './community.models';
import { FeedAuthorScope } from './feed.models';
import { MODERATION_AUDIT_BACKEND_PAGE } from './moderation-audit.fixtures';

/** Arguments HttpGenericService.post / patch receive. */
type MutationCall = [string, unknown, { context: HttpContext }];

/** Any context; the `error ownership` tests check what each request gets. */
const ANY_CONTEXT = expect.any(HttpContext) as HttpContext;

describe('CommunityService', () => {
  let service: CommunityService;
  let httpMock: {
    get: ReturnType<typeof vi.fn>;
    put: ReturnType<typeof vi.fn>;
    post: ReturnType<typeof vi.fn>;
    patch: ReturnType<typeof vi.fn>;
    delete: ReturnType<typeof vi.fn>;
    resource: ReturnType<typeof vi.fn>;
  };

  const mockCohortId = 'c1234567-89ab-cdef-0123-456789abcdef';

  const mockCommunity: CohortCommunity = {
    id: 'comm-1',
    cohortId: mockCohortId,
    courseBaseId: 'base-1',
    name: 'Comunidad Programación IV',
    status: 'ACTIVE',
    createdAt: '2026-10-19T00:00:00Z',
    archivedAt: null,
  };

  const mockMe: CohortMe = {
    userId: 'u-1',
    cohortId: mockCohortId,
    cohortRole: 'STUDENT',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: {
      canCreatePosts: true,
      canReply: true,
      canVote: true,
      canEditTagsAndTitles: false,
      canCloseQuestions: false,
      canMarkDuplicates: false,
      canHideContent: false,
      canManageReports: false,
      canValidateOfficially: false,
      canLockPosts: false,
      canFeaturePosts: false,
      canAssignModerators: false,
      canViewAudit: false,
      canCreateForums: false,
    },
  };

  const mockForums: Forum[] = [
    {
      id: 'f-1',
      cohortId: mockCohortId,
      title: 'General',
      description: null,
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  beforeEach(() => {
    httpMock = {
      get: vi.fn(),
      put: vi.fn(),
      post: vi.fn(),
      patch: vi.fn(),
      delete: vi.fn(),
      resource: vi.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        CommunityService,
        {
          provide: HttpGenericService,
          useValue: httpMock,
        },
      ],
    });

    service = TestBed.inject(CommunityService);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    TestBed.resetTestingModule();
  });

  it('fetches community by cohortId', () => {
    httpMock.get.mockReturnValue(of(mockCommunity));

    service.getCommunity(mockCohortId).subscribe(data => {
      expect(data).toEqual(mockCommunity);
    });

    expect(httpMock.get).toHaveBeenCalledWith(`/community/cohorts/${mockCohortId}`, {
      context: ANY_CONTEXT,
    });
  });

  it('fetches me contextual permissions by cohortId', () => {
    httpMock.get.mockReturnValue(of(mockMe));

    service.getMe(mockCohortId).subscribe(data => {
      expect(data).toEqual(mockMe);
    });

    expect(httpMock.get).toHaveBeenCalledWith(`/community/cohorts/${mockCohortId}/me`, {
      context: ANY_CONTEXT,
    });
  });

  it('fetches forums list by cohortId', () => {
    httpMock.get.mockReturnValue(of(mockForums));

    service.getForums(mockCohortId).subscribe(data => {
      expect(data).toEqual(mockForums);
    });

    expect(httpMock.get).toHaveBeenCalledWith(`/community/cohorts/${mockCohortId}/forums`, {
      context: ANY_CONTEXT,
    });
  });

  it('loads entire cohort data via forkJoin', () => {
    httpMock.get.mockImplementation((url: string) => {
      if (url.endsWith('/me')) return of(mockMe);
      if (url.endsWith('/forums')) return of(mockForums);
      return of(mockCommunity);
    });

    service.loadCohortData(mockCohortId).subscribe(bundle => {
      expect(bundle).toEqual({
        community: mockCommunity,
        me: mockMe,
        forums: mockForums,
      });
    });

    expect(httpMock.get).toHaveBeenCalledTimes(3);
  });

  it('posts a new question or challenge resolution to the forum', () => {
    httpMock.post = vi.fn().mockReturnValue(
      of({
        id: 'post-1',
        forumId: 'f-1',
        cohortId: mockCohortId,
        authorUserId: 'u-1',
        postType: 'CHALLENGE_RESOLUTION',
        challengeId: 'ch-1',
        title: 'Resolución de desafío 1',
        contentMarkdown: '# Mi solución',
        status: 'OPEN',
        score: 0,
        answersCount: 0,
        createdAt: '2026-10-21T18:00:00Z',
        tags: [{ id: 1, name: 'java', slug: 'java' }],
      }),
    );

    service
      .createPost('f-1', {
        title: 'Resolución de desafío 1',
        contentMarkdown: '# Mi solución',
        tags: ['java'],
        postType: 'CHALLENGE_RESOLUTION',
        challengeId: 'ch-1',
      })
      .subscribe(res => {
        expect(res.id).toBe('post-1');
        expect(res.postType).toBe('CHALLENGE_RESOLUTION');
      });

    expect(httpMock.post).toHaveBeenCalledWith(
      '/community/forums/f-1/posts',
      {
        title: 'Resolución de desafío 1',
        contentMarkdown: '# Mi solución',
        tags: ['java'],
        postType: 'CHALLENGE_RESOLUTION',
        challengeId: 'ch-1',
      },
      expect.any(Object),
    );
  });

  it('creates a forum with POST on the cohort forums collection', () => {
    httpMock.post.mockReturnValue(of(mockForums[0]));
    const request = { title: 'General', description: 'Dudas' };
    let created: Forum | undefined;

    service.createForum(mockCohortId, request).subscribe(forum => (created = forum));

    expect(created).toEqual(mockForums[0]);
    expect(httpMock.post).toHaveBeenCalledTimes(1);
    const [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
    expect(url).toBe(`/community/cohorts/${mockCohortId}/forums`);
    expect(body).toEqual(request);
    // The form shows the error inline, so the global toast must not fire as well
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('saves the forum order with PUT on the order sub-resource and returns the new list', () => {
    const reordered: Forum[] = [{ ...mockForums[0], displayOrder: 0 }];
    httpMock.put.mockReturnValue(of(reordered));
    let result: Forum[] | undefined;

    service.reorderForums(mockCohortId, ['f-2', 'f-1']).subscribe(forums => (result = forums));

    expect(result).toEqual(reordered);
    expect(httpMock.put).toHaveBeenCalledTimes(1);
    const [url, body, options] = httpMock.put.mock.calls[0] as MutationCall;
    expect(url).toBe(`/community/cohorts/${mockCohortId}/forums/order`);
    expect(body).toEqual({ forumIds: ['f-2', 'f-1'] });
    // The page restores the order and tells the failure, so the global toast must not fire as well
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('updates a forum with PATCH on the forum resource', () => {
    httpMock.patch.mockReturnValue(of(mockForums[0]));
    const request = { title: 'Nuevo', isArchived: true };
    let updated: Forum | undefined;

    service.updateForum('f-1', request).subscribe(forum => (updated = forum));

    expect(updated).toEqual(mockForums[0]);
    expect(httpMock.patch).toHaveBeenCalledTimes(1);
    const [url, body, options] = httpMock.patch.mock.calls[0] as MutationCall;
    expect(url).toBe('/community/forums/f-1');
    expect(body).toEqual(request);
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('deletes a forum with DELETE on the forum resource and silences the global toast', () => {
    httpMock.delete.mockReturnValue(of(undefined));
    let completed = false;

    service.deleteForum('f-1').subscribe(() => (completed = true));

    expect(completed).toBe(true);
    expect(httpMock.delete).toHaveBeenCalledTimes(1);
    const [url, options] = httpMock.delete.mock.calls[0] as [string, { context: HttpContext }];
    expect(url).toBe('/community/forums/f-1');
    // The page explains the failure, so the global toast must not fire as well
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('calls PUT /community/posts/{postId}/vote with expected value', () => {
    const mockVoteResponse: VoteResponse = {
      score: 1,
      upvotesCount: 1,
      downvotesCount: 0,
      myVote: 1,
    };
    httpMock.put.mockReturnValue(of(mockVoteResponse));

    let response: VoteResponse | undefined;
    service.votePost('post-123', 1).subscribe(res => {
      response = res;
    });

    expect(httpMock.put).toHaveBeenCalledWith(
      '/community/posts/post-123/vote',
      { value: 1 },
      { context: ANY_CONTEXT },
    );
    expect(response).toEqual(mockVoteResponse);
  });

  it('calls PUT /community/answers/{answerId}/vote with expected value', () => {
    const mockVoteResponse: VoteResponse = {
      score: -1,
      upvotesCount: 0,
      downvotesCount: 1,
      myVote: -1,
    };
    httpMock.put.mockReturnValue(of(mockVoteResponse));

    let response: VoteResponse | undefined;
    service.voteAnswer('answer-456', -1).subscribe(res => {
      response = res;
    });

    expect(httpMock.put).toHaveBeenCalledWith(
      '/community/answers/answer-456/vote',
      { value: -1 },
      { context: ANY_CONTEXT },
    );
    expect(response?.myVote).toBe(-1);
  });

  it('fetches post thread with pagination parameters', () => {
    const mockPostDetail: PostDetail = {
      id: 'p-1',
      cohortId: mockCohortId,
      forumId: 'f-1',
      authorUserId: 'u-1',
      author: { userId: 'u-1', displayName: 'Ada Lovelace' },
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo funciona la recursión?',
      contentMarkdown: 'Tengo dudas con el caso base...',
      status: 'OPEN',
      canonicalPostId: null,
      score: 5,
      upvotesCount: 6,
      downvotesCount: 1,
      myVote: 1,
      answersCount: 1,
      viewsCount: 42,
      isFeatured: false,
      isTeacherValidated: false,
      isDeleted: false,
      createdAt: '2026-10-19T10:00:00Z',
      updatedAt: '2026-10-19T10:00:00Z',
      tags: [{ id: 1, name: 'Recursión', slug: 'recursion' }],
      attachments: [],
      comments: [],
      answers: [],
      page: 0,
      size: 50,
      totalAnswers: 0,
      totalPages: 0,
    };
    httpMock.get.mockReturnValue(of(mockPostDetail));

    let result: PostDetail | undefined;
    service.getPostThread('p-1', 1, 20).subscribe(res => {
      result = res;
    });

    expect(httpMock.get).toHaveBeenCalledWith('/community/posts/p-1', {
      params: { page: 1, size: 20 },
      context: ANY_CONTEXT,
    });
    expect(result).toEqual(mockPostDetail);
  });

  it('searches the cohort questions by text without the global error toast', () => {
    const page: FeedPage = { items: [], page: 0, size: 8, total: 0 };
    httpMock.get.mockReturnValue(of(page));

    let result: FeedPage | undefined;
    service.searchPosts(mockCohortId, 'recursión').subscribe(res => {
      result = res;
    });

    const [url, options] = httpMock.get.mock.calls[0] as [
      string,
      { params: Record<string, unknown>; context: HttpContext },
    ];
    expect(url).toBe(`/community/cohorts/${mockCohortId}/posts`);
    expect(options.params).toEqual({ q: 'recursión', size: 8 });
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toEqual(page);
  });

  it('submits a new answer to a post thread', () => {
    const mockAnswer: ThreadAnswer = {
      id: 'a-1',
      postId: 'p-1',
      authorUserId: 'u-2',
      author: { userId: 'u-2', displayName: 'Grace Hopper' },
      contentMarkdown: 'El caso base detiene las llamadas recursivas.',
      score: 0,
      upvotesCount: 0,
      downvotesCount: 0,
      myVote: 0,
      isAccepted: false,
      isTeacherValidated: false,
      isHidden: false,
      isDeleted: false,
      createdAt: '2026-10-19T11:00:00Z',
      updatedAt: '2026-10-19T11:00:00Z',
    };
    httpMock.post.mockReturnValue(of(mockAnswer));

    let result: ThreadAnswer | undefined;
    service.createAnswer('p-1', mockAnswer.contentMarkdown!).subscribe(res => {
      result = res;
    });

    expect(httpMock.post).toHaveBeenCalledWith(
      '/community/posts/p-1/answers',
      {
        contentMarkdown: mockAnswer.contentMarkdown,
        contentFormat: 'MARKDOWN',
      },
      { context: ANY_CONTEXT },
    );
    expect(result).toEqual(mockAnswer);
  });

  it('sends the format an answer is written in', () => {
    httpMock.post.mockReturnValue(of({ id: 'a-2' }));

    service.createAnswer('p-1', '<p>hola</p>', 'HTML').subscribe();

    expect(httpMock.post).toHaveBeenCalledWith(
      '/community/posts/p-1/answers',
      { contentMarkdown: '<p>hola</p>', contentFormat: 'HTML' },
      { context: ANY_CONTEXT },
    );
  });

  it('sends the format of a post on creation and on edit', () => {
    httpMock.post.mockReturnValue(of({ id: 'p-9' }));
    httpMock.patch.mockReturnValue(of({ id: 'p-9' }));
    const request = {
      title: 'Una tabla',
      contentMarkdown: '<table></table>',
      contentFormat: 'HTML' as const,
      tags: ['java'],
      postType: 'QUESTION' as const,
    };

    service.createPost('f-1', request).subscribe();
    service.updatePost('p-9', { contentMarkdown: '<p>x</p>', contentFormat: 'HTML' }).subscribe();

    expect(httpMock.post.mock.calls[0][1]).toEqual(request);
    expect(httpMock.patch.mock.calls[0][1]).toEqual({
      contentMarkdown: '<p>x</p>',
      contentFormat: 'HTML',
    });
  });

  it('keeps the format the backend sends on a thread, null when the body is masked', () => {
    const detail: Partial<PostDetail> = {
      id: 'p-1',
      contentMarkdown: null,
      contentFormat: null,
      answers: [{ id: 'a-1', contentMarkdown: '<p>x</p>', contentFormat: 'HTML' } as ThreadAnswer],
    };
    httpMock.get.mockReturnValue(of(detail));

    let result: PostDetail | undefined;
    service.getPostThread('p-1').subscribe(res => (result = res));

    expect(result?.contentFormat).toBeNull();
    expect(result?.answers[0].contentFormat).toBe('HTML');
  });

  it('accepts an answer and returns updated post detail', () => {
    const mockPostDetail: Partial<PostDetail> = {
      id: 'p-1',
      status: 'SOLVED',
    };
    httpMock.post.mockReturnValue(of(mockPostDetail));

    let result: PostDetail | undefined;
    service.acceptAnswer('a-1', 0, 50).subscribe(res => {
      result = res;
    });

    expect(httpMock.post).toHaveBeenCalledWith('/community/answers/a-1/accept', null, {
      params: { page: 0, size: 50 },
      context: ANY_CONTEXT,
    });
    expect(result?.status).toBe('SOLVED');
  });

  it('fetches pre-signed download URL for an attachment', () => {
    const mockDownloadUrl: AttachmentDownloadUrl = {
      url: 'https://garage.example.com/attachments/cohort-1/post-1/file.png?signed=true',
      expiresAt: '2026-10-21T18:00:00Z',
    };
    httpMock.get.mockReturnValue(of(mockDownloadUrl));

    let result: AttachmentDownloadUrl | undefined;
    service.getAttachmentDownloadUrl('att-1').subscribe(res => {
      result = res;
    });

    expect(httpMock.get).toHaveBeenCalledWith('/community/attachments/att-1/download-url', {
      context: ANY_CONTEXT,
    });
    expect(result).toEqual(mockDownloadUrl);
  });

  it('deletes an attachment by id', () => {
    httpMock.delete.mockReturnValue(of(undefined));

    let completed = false;
    service.deleteAttachment('att-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.delete).toHaveBeenCalledWith('/community/attachments/att-1', {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  it('requests a signed attachment upload URL through the authenticated feature API', () => {
    const request = { filename: 'Main.java', contentType: 'text/x-java', size: 4 };
    const response: AttachmentUploadUrl = {
      uploadId: 'upload-1',
      uploadUrl: 'https://garage.example.com/signed-put',
      contentType: 'text/x-java',
      expiresAt: '2026-10-22T13:00:00Z',
    };
    httpMock.post.mockReturnValue(of(response));

    service.requestAttachmentUploadUrl('post-1', request).subscribe(result => {
      expect(result).toEqual(response);
    });

    const [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
    expect(url).toBe('/community/posts/post-1/attachments/upload-url');
    expect(body).toEqual(request);
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  class MockUploadXhr {
    static last: MockUploadXhr;
    readonly upload: { onprogress: ((event: ProgressEvent) => void) | null } = {
      onprogress: null,
    };
    withCredentials = true;
    status = 204;
    onload: ((event: ProgressEvent) => void) | null = null;
    onerror: ((event: ProgressEvent) => void) | null = null;
    onabort: ((event: ProgressEvent) => void) | null = null;
    method = '';
    url = '';
    body: unknown = null;
    headers = new Map<string, string>();

    constructor() {
      MockUploadXhr.last = this;
    }

    open(method: string, url: string): void {
      this.method = method;
      this.url = url;
    }

    setRequestHeader(name: string, value: string): void {
      this.headers.set(name, value);
    }

    send(body?: unknown): void {
      this.body = body ?? null;
      this.upload.onprogress?.({ lengthComputable: true, loaded: 3, total: 6 } as ProgressEvent);
      this.onload?.(new ProgressEvent('load'));
    }

    wasAborted = false;

    abort(): void {
      this.wasAborted = true;
    }
  }

  it('uploads raw bytes through credential-free XHR and reports real byte progress', () => {
    const sentFile = new File(['source'], 'Main.java', { type: 'text/x-java' });
    const progress = vi.fn();
    vi.stubGlobal('XMLHttpRequest', MockUploadXhr);

    service
      .uploadAttachmentBytes(
        'https://garage.example.com/signed-put',
        sentFile,
        'text/x-java',
        progress,
      )
      .subscribe();
    const request = MockUploadXhr.last;

    expect(request.method).toBe('PUT');
    expect(request.url).toBe('https://garage.example.com/signed-put');
    expect(request.body).toBe(sentFile);
    expect(request.withCredentials).toBe(false);
    expect(request.headers).toEqual(new Map([['Content-Type', 'text/x-java']]));
    expect(progress).toHaveBeenNthCalledWith(1, 50);
    expect(progress).toHaveBeenNthCalledWith(2, 100);
  });

  it('applies multiple required headers when provided as a record', () => {
    vi.stubGlobal('XMLHttpRequest', MockUploadXhr);
    const file = new File(['code'], 'Main.java');
    service
      .uploadAttachmentBytes(
        'https://garage.example.com/signed-put',
        file,
        { 'Content-Type': 'text/x-java', 'x-amz-meta-foo': 'bar' },
        vi.fn(),
      )
      .subscribe();

    expect(MockUploadXhr.last.headers.get('x-amz-meta-foo')).toBe('bar');
  });

  it('combines signed content type and required headers during complete upload', () => {
    const file = new File(['code'], 'Main.java');
    const uploadUrlResponse: AttachmentUploadUrl = {
      uploadId: 'upload-99',
      uploadUrl: 'https://garage.example.com/signed-put-required',
      contentType: 'text/x-java',
      expiresAt: '2026-10-22T23:00:00Z',
      requiredHeaders: { 'x-amz-acl': 'bucket-owner-full-control' },
    };
    httpMock.post.mockImplementation((url: string) => {
      if (url.includes('/upload-url')) return of(uploadUrlResponse);
      return of({ id: 'att-1', filename: 'Main.java' });
    });
    const uploadBytesSpy = vi
      .spyOn(service, 'uploadAttachmentBytes')
      .mockReturnValue(of(undefined));

    service
      .uploadAttachment(
        'post-1',
        file,
        { filename: 'Main.java', contentType: 'text/x-java', size: 4 },
        vi.fn(),
      )
      .subscribe();

    expect(uploadBytesSpy).toHaveBeenCalledWith(
      'https://garage.example.com/signed-put-required',
      file,
      {
        'Content-Type': 'text/x-java',
        'x-amz-acl': 'bucket-owner-full-control',
      },
      expect.any(Function),
    );
  });

  it('rejects a same-origin signed URL so the browser cannot attach same-origin cookies', () => {
    const xhrConstructor = vi.fn();
    vi.stubGlobal('XMLHttpRequest', xhrConstructor);
    let error: unknown;

    service
      .uploadAttachmentBytes(
        `${globalThis.location.origin}/signed-upload`,
        new File(['code'], 'Main.java'),
        'text/x-java',
        vi.fn(),
      )
      .subscribe({ error: (caught: unknown) => (error = caught) });

    expect(error).toBeInstanceOf(Error);
    expect(xhrConstructor).not.toHaveBeenCalled();
  });

  it('uploads through the same-origin storage proxy, which strips cookies before storage', () => {
    vi.stubGlobal('XMLHttpRequest', MockUploadXhr);
    const proxiedUrl = `${globalThis.location.origin}/_s3/community-attachments/pending/a?X-Amz-Signature=x`;

    service
      .uploadAttachmentBytes(proxiedUrl, new File(['code'], 'Main.java'), 'text/x-java', vi.fn())
      .subscribe();

    expect(MockUploadXhr.last.method).toBe('PUT');
    expect(MockUploadXhr.last.url).toBe(proxiedUrl);
  });

  it('confirms an uploaded object against its post and upload id', () => {
    const attachment = {
      id: 'attachment-1',
      filename: 'Main.java',
      fileSize: 6,
      contentType: 'text/x-java',
      uploadedByUserId: 'u-1',
    };
    const request = { uploadId: 'upload-1', filename: 'Main.java' };
    httpMock.post.mockReturnValue(of(attachment));

    service.confirmAttachmentUpload('post-1', request).subscribe(result => {
      expect(result).toEqual(attachment);
    });

    const [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
    expect(url).toBe('/community/posts/post-1/attachments');
    expect(body).toEqual(request);
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('requests and confirms answer attachments on /community/answers/:id/attachments', () => {
    const uploadRequest: AttachmentUploadUrlRequest = {
      filename: 'solution.java',
      contentType: 'text/x-java',
      size: 100,
    };
    const uploadResponse: AttachmentUploadUrl = {
      uploadId: 'up-ans-1',
      uploadUrl: 'https://garage.example.com/ans/up',
      contentType: 'text/x-java',
      expiresAt: '2026-10-29T15:00:00Z',
    };
    httpMock.post.mockReturnValue(of(uploadResponse));

    service.requestAnswerAttachmentUploadUrl('ans-1', uploadRequest).subscribe(result => {
      expect(result).toEqual(uploadResponse);
    });

    let [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
    expect(url).toBe('/community/answers/ans-1/attachments/upload-url');
    expect(body).toEqual(uploadRequest);
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);

    const attachment: PostAttachment = {
      id: 'att-ans-1',
      answerId: 'ans-1',
      filename: 'solution.java',
      fileSize: 100,
      contentType: 'text/x-java',
      uploadedByUserId: 'user-1',
    };
    httpMock.post.mockReturnValue(of(attachment));
    const confirmReq: ConfirmAttachmentUploadRequest = {
      uploadId: 'up-ans-1',
      filename: 'solution.java',
    };

    service.confirmAnswerAttachmentUpload('ans-1', confirmReq).subscribe(result => {
      expect(result).toEqual(attachment);
    });

    [url, body, options] = httpMock.post.mock.calls[1] as MutationCall;
    expect(url).toBe('/community/answers/ans-1/attachments');
    expect(body).toEqual(confirmReq);
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('updates a post via PATCH /community/posts/:id', () => {
    const mockUpdatedPost: Partial<PostDetail> = {
      id: 'p-1',
      title: 'Nuevo título',
      contentMarkdown: 'Nuevo contenido',
    };
    httpMock.patch.mockReturnValue(of(mockUpdatedPost));

    const request = {
      title: 'Nuevo título',
      contentMarkdown: 'Nuevo contenido',
      tags: ['java'],
    };

    let result: PostDetail | undefined;
    service.updatePost('p-1', request).subscribe(res => {
      result = res;
    });

    expect(httpMock.patch).toHaveBeenCalledWith('/community/posts/p-1', request, {
      context: ANY_CONTEXT,
    });
    expect(result).toEqual(mockUpdatedPost);
  });

  it('deletes a post via DELETE /community/posts/:id', () => {
    httpMock.delete.mockReturnValue(of(undefined));

    let completed = false;
    service.deletePost('p-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.delete).toHaveBeenCalledWith('/community/posts/p-1', {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  it('updates an answer via PATCH /community/answers/:id', () => {
    const mockUpdatedAnswer: Partial<ThreadAnswer> = {
      id: 'a-1',
      contentMarkdown: 'Respuesta corregida',
    };
    httpMock.patch.mockReturnValue(of(mockUpdatedAnswer));

    const request = {
      contentMarkdown: 'Respuesta corregida',
      reason: 'Corrección ortográfica',
    };

    let result: ThreadAnswer | undefined;
    service.updateAnswer('a-1', request).subscribe(res => {
      result = res;
    });

    expect(httpMock.patch).toHaveBeenCalledWith('/community/answers/a-1', request, {
      context: ANY_CONTEXT,
    });
    expect(result).toEqual(mockUpdatedAnswer);
  });

  it('deletes an answer via DELETE /community/answers/:id', () => {
    httpMock.delete.mockReturnValue(of(undefined));

    let completed = false;
    service.deleteAnswer('a-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.delete).toHaveBeenCalledWith('/community/answers/a-1', {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  describe('comments', () => {
    const createdComment: PostComment = {
      id: 'c-1',
      cohortId: mockCohortId,
      postId: 'p-1',
      answerId: null,
      authorUserId: 'u-1',
      author: { userId: 'u-1', displayName: 'Ada', avatarUrl: null },
      contentText: 'Buen punto',
      isHidden: false,
      isDeleted: false,
      createdAt: '2026-10-22T10:00:00Z',
    };

    it('comments a question via POST /community/posts/:id/comments', () => {
      httpMock.post.mockReturnValue(of(createdComment));

      let result: PostComment | undefined;
      service.commentPost('p-1', 'Buen punto').subscribe(res => (result = res));

      expect(result).toEqual(createdComment);
      const [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
      expect(url).toBe('/community/posts/p-1/comments');
      // Comments are written in Markdown now; the backend keeps the older ones as TEXT
      expect(body).toEqual({ contentText: 'Buen punto', contentFormat: 'MARKDOWN' });
      // The composer shows the failure inline, so the global toast must not fire as well
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('comments an answer via POST /community/answers/:id/comments', () => {
      httpMock.post.mockReturnValue(of({ ...createdComment, answerId: 'a-1' }));

      let result: PostComment | undefined;
      service.commentAnswer('a-1', 'Gracias').subscribe(res => (result = res));

      expect(result?.answerId).toBe('a-1');
      const [url, body, options] = httpMock.post.mock.calls[0] as MutationCall;
      expect(url).toBe('/community/answers/a-1/comments');
      expect(body).toEqual({ contentText: 'Gracias', contentFormat: 'MARKDOWN' });
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('deletes an own comment via DELETE /community/comments/:id', () => {
      httpMock.delete.mockReturnValue(of(undefined));

      let completed = false;
      service.deleteComment('c-1').subscribe({
        next: () => {
          completed = true;
        },
      });

      const [url, options] = httpMock.delete.mock.calls[0] as [string, { context: HttpContext }];
      expect(url).toBe('/community/comments/c-1');
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(completed).toBe(true);
    });

    it('edits an own comment via PATCH /community/comments/:id as Markdown', () => {
      const edited = { id: 'c-1', contentText: 'Texto nuevo', contentFormat: 'MARKDOWN' };
      httpMock.patch.mockReturnValue(of(edited));

      let result: unknown;
      service.updateComment('c-1', 'Texto nuevo').subscribe(res => {
        result = res;
      });

      const [url, body, options] = httpMock.patch.mock.calls[0] as [
        string,
        unknown,
        { context: HttpContext },
      ];
      expect(url).toBe('/community/comments/c-1');
      expect(body).toEqual({ contentText: 'Texto nuevo', contentFormat: 'MARKDOWN' });
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(result).toEqual(edited);
    });
  });

  it('validates a post with POST /community/posts/{postId}/validation', () => {
    httpMock.post.mockReturnValue(of(undefined));

    let completed = false;
    service.validatePost('p-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.post).toHaveBeenCalledWith('/community/posts/p-1/validation', null, {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  it('invalidates a post with DELETE /community/posts/{postId}/validation', () => {
    httpMock.delete.mockReturnValue(of(undefined));

    let completed = false;
    service.invalidatePost('p-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.delete).toHaveBeenCalledWith('/community/posts/p-1/validation', {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  it('validates an answer with POST /community/answers/{answerId}/validation', () => {
    httpMock.post.mockReturnValue(of(undefined));

    let completed = false;
    service.validateAnswer('a-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.post).toHaveBeenCalledWith('/community/answers/a-1/validation', null, {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  it('invalidates an answer with DELETE /community/answers/{answerId}/validation', () => {
    httpMock.delete.mockReturnValue(of(undefined));

    let completed = false;
    service.invalidateAnswer('a-1').subscribe({
      next: () => {
        completed = true;
      },
    });

    expect(httpMock.delete).toHaveBeenCalledWith('/community/answers/a-1/validation', {
      context: ANY_CONTEXT,
    });
    expect(completed).toBe(true);
  });

  describe('side column resources', () => {
    type Request = { url: string; params: HttpParams; context: HttpContext } | undefined;

    /** The request function the service handed to `HttpGenericService.resource`. */
    const requestOf = (call: number): (() => Request) =>
      httpMock.resource.mock.calls[call][0] as () => Request;

    it('asks for the summary of the cohort without a toast', () => {
      const cohortId = signal<string | undefined>(undefined);
      service.stats(cohortId);

      expect(requestOf(0)()).toBeUndefined();

      cohortId.set(mockCohortId);
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/summary`);
      expect(request?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('asks for the most used tags of the cohort, without a prefix and without a toast', () => {
      const cohortId = signal<string | undefined>(undefined);
      service.popularTags(cohortId);

      expect(requestOf(0)()).toBeUndefined();

      cohortId.set(mockCohortId);
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/tags`);
      expect(request?.params.keys()).toEqual([]);
      expect(request?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('asks for a few posts of the whole community for a tab, without a forum and without a toast', () => {
      const query = signal<
        { cohortId: string; tab: 'unanswered' | 'featured'; size: number } | undefined
      >(undefined);
      service.postsPreview(query);

      expect(requestOf(0)()).toBeUndefined();

      query.set({ cohortId: mockCohortId, tab: 'featured', size: 3 });
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/posts`);
      expect(request?.params.get('tab')).toBe('featured');
      expect(request?.params.get('size')).toBe('3');
      expect(request?.params.has('forum_id')).toBe(false);
      expect(request?.params.has('author_scope')).toBe(false);
      expect(request?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('keeps only posts written by students when the preview asks for that author scope', () => {
      const query = signal<
        | {
            cohortId: string;
            tab: 'unanswered';
            size: number;
            authorScope?: FeedAuthorScope;
          }
        | undefined
      >(undefined);
      service.postsPreview(query);

      query.set({ cohortId: mockCohortId, tab: 'unanswered', size: 3, authorScope: 'students' });
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/posts`);
      expect(request?.params.get('tab')).toBe('unanswered');
      expect(request?.params.get('author_scope')).toBe('students');
    });
  });

  describe('moderate', () => {
    it('leaves an empty reason out, so the backend records «Sin motivo»', () => {
      httpMock.post.mockReturnValue(of({}));

      service
        .moderate('POST', 'post-1', { action: 'REOPEN', reason: '   ', reportId: null })
        .subscribe();

      const [url, body] = httpMock.post.mock.calls.at(-1) as [string, Record<string, unknown>];
      expect(url).toBe('/community/posts/post-1/moderation');
      expect(body['reason']).toBeUndefined();
      expect(JSON.parse(JSON.stringify(body))).toEqual({ action: 'REOPEN', reportId: null });
    });

    it('sends a written reason trimmed', () => {
      httpMock.post.mockReturnValue(of({}));

      service
        .moderate('POST', 'post-1', { action: 'CLOSE', reason: '  resuelta  ', reportId: null })
        .subscribe();

      const [, body] = httpMock.post.mock.calls.at(-1) as [string, Record<string, unknown>];
      expect(body['reason']).toBe('resuelta');
    });
  });

  describe('forums resource', () => {
    type Request = { url: string; context: HttpContext } | undefined;

    it('stays idle until a cohort is given, then reads its forums without a toast', () => {
      const cohortId = signal<string | undefined>(undefined);
      service.forums(cohortId);
      const request = httpMock.resource.mock.calls[0][0] as () => Request;

      expect(request()).toBeUndefined();

      cohortId.set(mockCohortId);
      expect(request()?.url).toBe(`/community/cohorts/${mockCohortId}/forums`);
      expect(request()?.context.get(SKIP_ERROR_TOAST)).toBe(true);

      cohortId.set('c-200');
      expect(request()?.url).toBe('/community/cohorts/c-200/forums');
    });
  });

  describe('moderation audit resource', () => {
    type Request = { url: string; params: HttpParams; context: HttpContext } | undefined;

    const requestOf = (call: number): (() => Request) =>
      httpMock.resource.mock.calls[call][0] as () => Request;

    it('asks for the moderation audit page with pagination and optional filters without a toast', () => {
      const query = signal<ModerationAuditQuery | undefined>(undefined);
      service.moderationAuditPage(query);

      expect(requestOf(0)()).toBeUndefined();

      query.set({
        cohortId: mockCohortId,
        page: 0,
        size: 10,
        action: 'HIDE_CONTENT',
        moderatorUserId: 'mod-1',
      });
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/moderation-audit`);
      expect(request?.params.get('page')).toBe('0');
      expect(request?.params.get('size')).toBe('10');
      expect(request?.params.get('action')).toBe('HIDE_CONTENT');
      expect(request?.params.get('moderator_user_id')).toBe('mod-1');
      expect(request?.context.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('omits action and moderator when filters are empty', () => {
      const query = signal<ModerationAuditQuery | undefined>(undefined);
      service.moderationAuditPage(query);

      query.set({ cohortId: mockCohortId, page: 2, size: 20 });
      const request = requestOf(0)();
      expect(request?.url).toBe(`/community/cohorts/${mockCohortId}/moderation-audit`);
      expect(request?.params.get('page')).toBe('2');
      expect(request?.params.get('size')).toBe('20');
      expect(request?.params.has('action')).toBe(false);
      expect(request?.params.has('moderator_user_id')).toBe(false);
    });

    it('adapts the backend page so the platform role and the delegation reach the view', () => {
      service.moderationAuditPage(() => undefined);
      const options = httpMock.resource.mock.calls[0][1] as
        { parse?: (raw: unknown) => ModerationAuditPage } | undefined;

      const page = options?.parse?.(transformKeys(MODERATION_AUDIT_BACKEND_PAGE, snakeToCamel));
      expect(page?.items[1]).toMatchObject({
        moderatorRole: 'STUDENT',
        isDelegated: true,
        action: 'EDIT_TITLE',
      });
    });
  });

  describe('error ownership', () => {
    const BODY = {} as never;
    const cohort = (): string => mockCohortId;
    const pageQuery = (): never => ({ cohortId: mockCohortId, page: 0, size: 20 }) as never;
    const previewQuery = (): never => ({ cohortId: mockCohortId, size: 3 }) as never;

    // Combine other methods or use raw XHR, so they add no interceptor request of their own.
    const COMPOSED = [
      'loadCohortData',
      'uploadAnswerAttachment',
      'uploadAttachment',
      'uploadAttachmentBytes',
    ];

    // One entry per public method that sends a request. A new method must be added here.
    const REQUESTS: Record<string, () => unknown> = {
      getCommunity: () => service.getCommunity(mockCohortId),
      getMe: () => service.getMe(mockCohortId),
      getForums: () => service.getForums(mockCohortId),
      forums: () => service.forums(cohort),
      createForum: () => service.createForum(mockCohortId, BODY),
      reorderForums: () => service.reorderForums(mockCohortId, ['f-1']),
      updateForum: () => service.updateForum('f-1', BODY),
      deleteForum: () => service.deleteForum('f-1'),
      reportPage: () => service.reportPage(pageQuery),
      moderationAuditPage: () => service.moderationAuditPage(pageQuery),
      stats: () => service.stats(cohort),
      popularTags: () => service.popularTags(cohort),
      postsPreview: () => service.postsPreview(previewQuery),
      createReport: () => service.createReport(mockCohortId, BODY),
      moderate: () => service.moderate('POST', 'p-1', BODY),
      resolveReport: () => service.resolveReport('r-1', BODY),
      createPost: () => service.createPost('f-1', BODY),
      votePost: () => service.votePost('p-1', 1),
      voteAnswer: () => service.voteAnswer('a-1', 1),
      searchPosts: () => service.searchPosts(mockCohortId, 'text'),
      getPostThread: () => service.getPostThread('p-1'),
      createAnswer: () => service.createAnswer('p-1', 'text'),
      acceptAnswer: () => service.acceptAnswer('a-1'),
      getAttachmentDownloadUrl: () => service.getAttachmentDownloadUrl('att-1'),
      deleteAttachment: () => service.deleteAttachment('att-1'),
      validatePost: () => service.validatePost('p-1'),
      invalidatePost: () => service.invalidatePost('p-1'),
      validateAnswer: () => service.validateAnswer('a-1'),
      invalidateAnswer: () => service.invalidateAnswer('a-1'),
      requestAttachmentUploadUrl: () => service.requestAttachmentUploadUrl('p-1', BODY),
      confirmAttachmentUpload: () => service.confirmAttachmentUpload('p-1', BODY),
      requestAnswerAttachmentUploadUrl: () => service.requestAnswerAttachmentUploadUrl('a-1', BODY),
      confirmAnswerAttachmentUpload: () => service.confirmAnswerAttachmentUpload('a-1', BODY),
      updatePost: () => service.updatePost('p-1', BODY),
      deletePost: () => service.deletePost('p-1'),
      updateAnswer: () => service.updateAnswer('a-1', BODY),
      deleteAnswer: () => service.deleteAnswer('a-1'),
      commentPost: () => service.commentPost('p-1', 'text'),
      commentAnswer: () => service.commentAnswer('a-1', 'text'),
      deleteComment: () => service.deleteComment('c-1'),
      updateComment: () => service.updateComment('c-1', 'text'),
    };

    /** The context of the last request, reading the request function of a resource. */
    const lastContext = (): HttpContext | undefined => {
      const { get, put, post, patch, delete: remove, resource } = httpMock;
      const calls = [get, put, post, patch, remove, resource].flatMap(mock =>
        mock.mock.calls.map((args, index) => ({
          args,
          isResource: mock === resource,
          order: mock.mock.invocationCallOrder[index],
        })),
      );
      const last = calls.sort((a, b) => b.order - a.order)[0];
      const options = last.isResource
        ? (last.args[0] as () => { context?: HttpContext })()
        : (last.args.at(-1) as { context?: HttpContext } | undefined);
      return options?.context;
    };

    it('declares every public method', () => {
      const methods = Object.getOwnPropertyNames(CommunityService.prototype).filter(
        name => name !== 'constructor',
      );

      expect(methods.sort()).toEqual([...Object.keys(REQUESTS), ...COMPOSED].sort());
    });

    it.each(Object.keys(REQUESTS))('%s leaves the failure to the screen', name => {
      REQUESTS[name]();

      expect(lastContext()?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it.each(Object.keys(REQUESTS))('%s gives each request its own context', name => {
      REQUESTS[name]();
      const first = lastContext();
      REQUESTS[name]();

      expect(lastContext()).not.toBe(first);
    });
  });
});
