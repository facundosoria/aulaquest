import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Location } from '@angular/common';
import { Component, inject } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Route, Router, UrlTree, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { unsavedChangesGuard } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { MyAttemptsPage } from '../../../challenges/data-access/my-attempts.models';
import { MyAttemptsService } from '../../../challenges/data-access/my-attempts.service';
import { CohortChallengesService } from '../../data-access/cohort-challenges.service';
import {
  CohortChallenge,
  CohortMe,
  Forum,
  PostDetail,
  PostResponse,
} from '../../data-access/community.models';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityService } from '../../data-access/community.service';
import { CommunityStore } from '../../data-access/community.store';
import { PostEditorComponent, SubmitPostEvent } from '../../ui/post-editor/post-editor.component';
import { PostEditorPageComponent } from './post-editor-page.component';

describe('PostEditorPageComponent', () => {
  let fixture: ComponentFixture<PostEditorPageComponent>;
  let component: PostEditorPageComponent;
  let communityServiceMock: {
    createPost: ReturnType<typeof vi.fn>;
    uploadAttachment: ReturnType<typeof vi.fn>;
  };
  let myAttemptsServiceMock: { listAll: ReturnType<typeof vi.fn> };
  let cohortChallengesMock: { list: ReturnType<typeof vi.fn> };
  let permissionsMock: { can: ReturnType<typeof vi.fn> };
  let store: InstanceType<typeof CommunityStore>;
  const cohortLoader = { retry: vi.fn() };
  let routerMock: { navigate: ReturnType<typeof vi.fn>; events: Subject<unknown> };
  let toastMock: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let activatedRouteMock: {
    snapshot: {
      paramMap: { get: ReturnType<typeof vi.fn> };
      queryParamMap: { get: ReturnType<typeof vi.fn>; getAll: ReturnType<typeof vi.fn> };
    };
    parent?: { snapshot: { paramMap: { get: ReturnType<typeof vi.fn> } } };
  };

  const mockMe: CohortMe = {
    userId: 'u-1',
    cohortId: 'cohort-100',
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
      cohortId: 'cohort-100',
      title: 'Dudas generales',
      description: 'Consultas',
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-2',
      cohortId: 'cohort-100',
      title: 'Desafíos prácticos',
      description: 'Soluciones',
      displayOrder: 2,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  const mockPostResponse: PostResponse = {
    id: 'post-1',
    forumId: 'f-1',
    cohortId: 'cohort-100',
    postType: 'QUESTION',
    status: 'OPEN',
    title: 'Pregunta sobre grafos',
    contentMarkdown: 'Explicación detallada...',
    authorUserId: 'u-99',
    challengeId: null,
    score: 0,
    answersCount: 0,
    tags: [{ id: 1, name: 'grafos', slug: 'grafos' }],
    createdAt: '2026-10-21T12:00:00Z',
  };

  const createApiError = (status: number, slug: string): ApiError =>
    new ApiError(
      {
        type: `https://api.tpi.com/errors/${slug}`,
        title: 'Error',
        status,
        detail: 'detail',
        instance: '/community',
        requestId: 'req-1',
      },
      slug as never,
    );

  const UUID_PATTERN = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
  const CHALLENGE_UUID = '123e4567-e89b-12d3-a456-426614174000';

  /** Published challenges of the cohort, as Roadmap lists them. */
  const mockCohortChallenges: CohortChallenge[] = [
    { challengeId: 'chal-1', title: 'Desafío 1' },
    { challengeId: 'chal-2', title: 'Desafío 2' },
    { challengeId: 'chal-3', title: 'Desafío 3 (sin completar)' },
    { challengeId: CHALLENGE_UUID, title: null },
  ];

  const mockAttemptsData: MyAttemptsPage = {
    data: [
      {
        challengeId: 'chal-1',
        courseId: 'cohort-100',
        title: 'Desafío 1',
        type: 'PRACTICAL',
        detail: {
          attemptId: 'att-1',
          attemptNumber: 1,
          status: 'COMPLETED',
          startedAt: '2026-10-20T10:00:00Z',
          submittedAt: '2026-10-20T11:00:00Z',
          completedAt: '2026-10-20T11:00:00Z',
          score: 100,
          effectiveScore: 100,
          verdict: 'PASSED',
          closureReason: null,
          late: false,
          durationMinutes: 60,
        },
      },
      {
        challengeId: 'chal-2',
        courseId: 'cohort-100',
        title: 'Desafío 2',
        type: 'PRACTICAL',
        detail: {
          attemptId: 'att-2',
          attemptNumber: 1,
          status: 'COMPLETED',
          startedAt: '2026-10-20T10:00:00Z',
          submittedAt: '2026-10-20T11:00:00Z',
          completedAt: '2026-10-20T11:00:00Z',
          score: 90,
          effectiveScore: 90,
          verdict: 'PASSED',
          closureReason: null,
          late: false,
          durationMinutes: 60,
        },
      },
      {
        challengeId: 'chal-other-cohort',
        courseId: 'cohort-other-999',
        title: 'Desafío Otra Cohorte',
        type: 'PRACTICAL',
        detail: {
          attemptId: 'att-3',
          attemptNumber: 1,
          status: 'COMPLETED',
          startedAt: null,
          submittedAt: null,
          completedAt: null,
          score: null,
          effectiveScore: null,
          verdict: null,
          closureReason: null,
          late: false,
          durationMinutes: null,
        },
      },
      {
        challengeId: 'chal-open',
        courseId: 'cohort-100',
        title: 'Desafío En Curso',
        type: 'PRACTICAL',
        detail: {
          attemptId: 'att-4',
          attemptNumber: 1,
          status: 'STARTED',
          startedAt: null,
          submittedAt: null,
          completedAt: null,
          score: null,
          effectiveScore: null,
          verdict: null,
          closureReason: null,
          late: false,
          durationMinutes: null,
        },
      },
    ],
    pagination: { page: 0, pageSize: 50, totalItems: 4, totalPages: 1 },
  };

  beforeEach(async () => {
    communityServiceMock = {
      createPost: vi.fn().mockReturnValue(of(mockPostResponse)),
      uploadAttachment: vi.fn().mockReturnValue(
        of({
          id: 'attachment-1',
          filename: 'Main.java',
          fileSize: 4,
          contentType: 'text/x-java',
          uploadedByUserId: 'u-1',
        }),
      ),
    };

    myAttemptsServiceMock = { listAll: vi.fn().mockReturnValue(of(mockAttemptsData.data)) };

    cohortChallengesMock = { list: vi.fn().mockReturnValue(of(mockCohortChallenges)) };

    permissionsMock = { can: vi.fn((c: string) => c !== 'previewChallenges') };

    routerMock = {
      navigate: vi.fn().mockResolvedValue(true),
      events: new Subject(),
    };

    toastMock = {
      success: vi.fn(),
      error: vi.fn(),
    };

    activatedRouteMock = {
      snapshot: {
        paramMap: { get: vi.fn().mockReturnValue(null) },
        queryParamMap: { get: vi.fn().mockReturnValue(null), getAll: vi.fn().mockReturnValue([]) },
      },
      parent: {
        snapshot: {
          paramMap: {
            get: vi
              .fn()
              .mockImplementation((k: string) => (k === 'cohortId' ? 'cohort-100' : null)),
          },
        },
      },
    };

    await TestBed.configureTestingModule({
      imports: [PostEditorPageComponent],
      providers: [
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        CommunityStore,
        { provide: CommunityService, useValue: communityServiceMock },
        { provide: CommunityCohortLoader, useValue: cohortLoader },
        { provide: MyAttemptsService, useValue: myAttemptsServiceMock },
        { provide: CohortChallengesService, useValue: cohortChallengesMock },
        { provide: PermissionsService, useValue: permissionsMock },
        { provide: Router, useValue: routerMock },
        { provide: BreadcrumbService, useValue: { bindPageCrumbs: vi.fn() } },
        { provide: ActivatedRoute, useValue: activatedRouteMock },
        { provide: ToastService, useValue: toastMock },
      ],
    }).compileComponents();

    store = TestBed.inject(CommunityStore);
    store.applyCohortData({
      me: mockMe,
      community: {
        id: 'comm-1',
        cohortId: 'cohort-100',
        courseBaseId: 'course-1',
        name: 'Comunidad Cohorte 100',
        status: 'ACTIVE',
        createdAt: '2026-10-19T00:00:00Z',
        archivedAt: null,
      },
      forums: mockForums,
    });

    fixture = TestBed.createComponent(PostEditorPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('titles the editor with an h2: the course header owns the only h1', () => {
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelectorAll('h1, [aria-level="1"]')).toHaveLength(0);
    expect(root.querySelector('app-post-editor [aria-level="2"]')?.textContent?.trim()).toBe(
      'Hacer una pregunta',
    );
  });

  it('adds only Comunidad in front of the trail and leaves the course to the layout', () => {
    const [crumbs, placement] = vi.mocked(TestBed.inject(BreadcrumbService).bindPageCrumbs).mock
      .calls[0];

    // The course layout already puts the course in front of the trail.
    expect(placement).toBe('before');
    expect(crumbs()).toEqual([{ label: 'Comunidad', path: '/courses/cohort-100/community' }]);
  });

  it('adds no crumb when the feed hosts the editor in its drawer', () => {
    fixture.componentRef.setInput('embedded', true);
    const [crumbs] = vi.mocked(TestBed.inject(BreadcrumbService).bindPageCrumbs).mock.calls[0];

    expect(crumbs()).toEqual([]);
  });

  it('initializes forums from store and resolves cohortId from parent route', () => {
    expect(component.cohortId()).toBe('cohort-100');
    expect(component.forums().length).toBe(2);
    expect(component.initialType()).toBe('QUESTION');
  });

  it('preselects forum and resolution post type when query parameters are present in URL', () => {
    activatedRouteMock.snapshot.queryParamMap.get = vi.fn().mockImplementation((key: string) => {
      if (key === 'foro') return 'f-2';
      if (key === 'tipo') return 'resolution';
      return null;
    });

    const queryFixture = TestBed.createComponent(PostEditorPageComponent);
    const queryComponent = queryFixture.componentInstance;
    queryFixture.detectChanges();

    expect(queryComponent.selectedForumId()).toBe('f-2');
    expect(queryComponent.initialType()).toBe('CHALLENGE_RESOLUTION');
  });

  it('falls back to first active forum when requested forum in query param does not exist in forums()', () => {
    activatedRouteMock.snapshot.queryParamMap.get = vi.fn().mockImplementation((key: string) => {
      if (key === 'foro') return 'non-existent-forum-id';
      return null;
    });

    const queryFixture = TestBed.createComponent(PostEditorPageComponent);
    const queryComponent = queryFixture.componentInstance;
    queryFixture.detectChanges();

    expect(queryComponent.selectedForumId()).toBe('f-1');
  });

  it('submits a valid QUESTION, invokes service, toasts success, and navigates to the forum feed', () => {
    const payload: SubmitPostEvent = {
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar DFS en Java?',
      contentMarkdown: 'Tengo una duda con el algoritmo...',
      tags: ['java', 'dfs'],
    };

    component.onSubmit(payload);

    expect(communityServiceMock.createPost).toHaveBeenCalledWith('f-1', {
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar DFS en Java?',
      contentMarkdown: 'Tengo una duda con el algoritmo...',
      tags: ['java', 'dfs'],
    });

    expect(toastMock.success).toHaveBeenCalledWith(
      expect.stringContaining('Publicación creada'),
      expect.stringContaining('pregunta ha sido publicada'),
    );

    expect(routerMock.navigate).toHaveBeenCalledWith(['/courses', 'cohort-100', 'community'], {
      queryParams: { foro: 'f-1' },
    });
  });

  it('submits a valid CHALLENGE_RESOLUTION with challengeId, and toasts resolution message', () => {
    const payload: SubmitPostEvent = {
      forumId: 'f-2',
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: '123e4567-e89b-12d3-a456-426614174000',
      title: 'Mi solución en Java con Dijkstra',
      contentMarkdown: 'Comparto mi código...',
      tags: ['java', 'dijkstra'],
    };

    component.onSubmit(payload);

    expect(communityServiceMock.createPost).toHaveBeenCalledWith('f-2', {
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: '123e4567-e89b-12d3-a456-426614174000',
      title: 'Mi solución en Java con Dijkstra',
      contentMarkdown: 'Comparto mi código...',
      tags: ['java', 'dijkstra'],
    });

    expect(toastMock.success).toHaveBeenCalledWith(
      expect.stringContaining('Publicación creada'),
      expect.stringContaining('resolución ha sido publicada'),
    );
  });

  it('rejects a six megabyte attachment before creating a post', () => {
    component.onAttachmentFilesSelected([new File([new Uint8Array(6 * 1024 * 1024)], 'Main.java')]);
    component.onSubmit({
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar DFS en Java?',
      contentMarkdown: 'Tengo una duda con el algoritmo...',
      tags: ['java', 'dfs'],
    });

    expect(component.attachmentUploads()[0]?.status).toBe('invalid');
    expect(communityServiceMock.createPost).not.toHaveBeenCalled();
    expect(communityServiceMock.uploadAttachment).not.toHaveBeenCalled();
  });

  it('creates the post before uploading a Java file and retries without duplicating the post', () => {
    communityServiceMock.uploadAttachment
      .mockReturnValueOnce(throwError(() => new Error('Garage unavailable')))
      .mockReturnValueOnce(
        of({
          id: 'attachment-1',
          filename: 'Main.java',
          fileSize: 4,
          contentType: 'text/x-java',
          uploadedByUserId: 'u-1',
        }),
      );
    component.onAttachmentFilesSelected([new File(['code'], 'Main.java')]);
    const payload: SubmitPostEvent = {
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar DFS en Java?',
      contentMarkdown: 'Tengo una duda con el algoritmo...',
      tags: ['java', 'dfs'],
    };

    component.onSubmit(payload);

    expect(communityServiceMock.createPost).toHaveBeenCalledTimes(1);
    expect(communityServiceMock.uploadAttachment).toHaveBeenCalledWith(
      'post-1',
      expect.any(File),
      { filename: 'Main.java', contentType: 'text/x-java', size: 4 },
      expect.any(Function),
    );
    expect(component.attachmentUploads()[0]?.status).toBe('failed');
    expect(component.postAlreadyCreated()).toBe(true);

    component.onSubmit(payload);

    expect(communityServiceMock.createPost).toHaveBeenCalledTimes(1);
    expect(communityServiceMock.uploadAttachment).toHaveBeenCalledTimes(2);
    expect(component.attachmentUploads()).toEqual([]);
    expect(routerMock.navigate).toHaveBeenCalledTimes(1);
  });

  it('marks non-retryable upload failures (403/409) with retryable: false', () => {
    communityServiceMock.createPost.mockReturnValue(of(mockPostResponse));
    communityServiceMock.uploadAttachment.mockReturnValue(throwError(() => ({ status: 409 })));
    component.onAttachmentFilesSelected([new File(['code'], 'Main.java')]);
    const payload: SubmitPostEvent = {
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: '¿Cómo implementar DFS en Java?',
      contentMarkdown: 'Tengo una duda con el algoritmo...',
      tags: ['java', 'dfs'],
    };

    component.onSubmit(payload);

    expect(component.attachmentUploads()[0]?.status).toBe('failed');
    expect(component.attachmentUploads()[0]?.retryable).toBe(false);
    expect(component.attachmentUploads()[0]?.errorKey).toBe(
      'community.attachments.errors.conflict',
    );
  });

  it('handles backend 403 resolution-not-allowed-yet error and exposes user-friendly message', () => {
    const error = createApiError(403, 'resolution-not-allowed-yet');

    communityServiceMock.createPost.mockReturnValue(throwError(() => error));

    const payload: SubmitPostEvent = {
      forumId: 'f-2',
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: '123e4567-e89b-12d3-a456-426614174000',
      title: 'Resolución de desafío',
      contentMarkdown: 'Código...',
      tags: ['java'],
    };

    component.onSubmit(payload);

    expect(component.loading()).toBe(false);
    expect(component.serverError()).toContain(
      'No podés publicar una resolución hasta que hayas cerrado tu intento',
    );
    expect(routerMock.navigate).not.toHaveBeenCalled();
  });

  it('handles backend 422 challenge-not-found error', () => {
    const error = createApiError(422, 'challenge-not-found');

    communityServiceMock.createPost.mockReturnValue(throwError(() => error));

    const payload: SubmitPostEvent = {
      forumId: 'f-2',
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: '123e4567-e89b-12d3-a456-426614174000',
      title: 'Resolución de desafío',
      contentMarkdown: 'Código...',
      tags: ['java'],
    };

    component.onSubmit(payload);

    expect(component.loading()).toBe(false);
    expect(component.serverError()).toContain('El desafío especificado no existe en el catálogo');
  });

  it('handles backend 409 community-read-only error', () => {
    const error = createApiError(409, 'community-read-only');

    communityServiceMock.createPost.mockReturnValue(throwError(() => error));

    const payload: SubmitPostEvent = {
      forumId: 'f-1',
      postType: 'QUESTION',
      challengeId: null,
      title: 'Pregunta en comunidad archivada',
      contentMarkdown: 'Texto...',
      tags: ['duda'],
    };

    component.onSubmit(payload);

    expect(component.loading()).toBe(false);
    expect(component.serverError()).toContain('La comunidad está archivada');
  });

  it('navigates back to community feed upon cancellation', () => {
    component.onCancel();
    expect(routerMock.navigate).toHaveBeenCalledWith(['/courses', 'cohort-100', 'community'], {
      queryParams: { foro: 'f-1', tab: null },
    });
  });

  describe('embedded in a drawer', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('embedded', true);
      fixture.detectChanges();
    });

    it('has no back link and no heading of its own: the drawer has them', () => {
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('app-back-link')).toBeNull();
      expect(host.querySelector('app-post-editor .form-header')).toBeNull();
    });

    it('asks the host to close on cancel instead of navigating', () => {
      const closeRequested = vi.fn();
      component.closeRequested.subscribe(closeRequested);

      component.onCancel();

      expect(closeRequested).toHaveBeenCalledTimes(1);
      expect(routerMock.navigate).not.toHaveBeenCalled();
    });

    it('does not navigate after publishing from the feed drawer', () => {
      const published = vi.fn();
      component.published.subscribe(published);

      component.onSubmit({
        forumId: 'f-1',
        postType: 'QUESTION',
        challengeId: null,
        title: '¿Cómo implementar DFS en Java?',
        contentMarkdown: 'Tengo una duda con el algoritmo...',
        tags: ['java'],
      });

      expect(published).toHaveBeenCalledTimes(1);
      expect(routerMock.navigate).not.toHaveBeenCalled();
    });
  });

  it('retries through the cohort loader with the selected forum, unless it is already loading', () => {
    store.setLoading(true);
    component.retry();
    expect(cohortLoader.retry).not.toHaveBeenCalled();

    store.setLoading(false);
    component.retry();
    expect(cohortLoader.retry).toHaveBeenCalledWith(
      'cohort-100',
      component.selectedForumId() || null,
    );
  });

  it('shows a back link to the community above the editor', () => {
    const backLink = (fixture.nativeElement as HTMLElement).querySelector('app-back-link');

    expect(backLink?.textContent).toContain('Volver a la comunidad');
  });

  it('goes back to the forum and feed tab the editor was opened from', () => {
    activatedRouteMock.snapshot.queryParamMap.get = vi.fn().mockImplementation((key: string) => {
      if (key === 'foro') return 'f-2';
      if (key === 'tab') return 'unanswered';
      return null;
    });

    const queryFixture = TestBed.createComponent(PostEditorPageComponent);
    const queryComponent = queryFixture.componentInstance;
    queryFixture.detectChanges();

    expect(queryComponent.returnParams()).toEqual({ foro: 'f-2', tab: 'unanswered' });
    queryComponent.onCancel();
    expect(routerMock.navigate).toHaveBeenCalledWith(['/courses', 'cohort-100', 'community'], {
      queryParams: { foro: 'f-2', tab: 'unanswered' },
    });
  });

  it('ignores an unknown tab when going back', () => {
    activatedRouteMock.snapshot.queryParamMap.get = vi
      .fn()
      .mockImplementation((key: string) => (key === 'tab' ? 'nope' : null));

    const queryFixture = TestBed.createComponent(PostEditorPageComponent);
    queryFixture.detectChanges();

    expect(queryFixture.componentInstance.returnParams()['tab']).toBeNull();
  });

  describe('challenge picker', () => {
    const asStaff = (): void => {
      permissionsMock.can.mockImplementation((c: string) => c === 'previewChallenges');
      store.applyCohortData({
        me: { ...mockMe, cohortRole: 'PROFESSOR' },
        community: store.community()!,
        forums: mockForums,
      });
    };

    const settled = async (): Promise<PostEditorPageComponent> => {
      myAttemptsServiceMock.listAll.mockClear();
      const created = TestBed.createComponent(PostEditorPageComponent);
      created.detectChanges();
      await created.whenStable();
      created.detectChanges();
      return created.componentInstance;
    };

    it('asks Roadmap for the challenges of the cohort', async () => {
      await settled();
      expect(cohortChallengesMock.list).toHaveBeenCalledWith('cohort-100');
    });

    it('lets a student pick only the challenges he completed, with their titles', async () => {
      const page = await settled();

      expect(myAttemptsServiceMock.listAll).toHaveBeenCalledOnce();
      expect(myAttemptsServiceMock.listAll.mock.calls[0][0]).toMatchObject({ status: 'COMPLETED' });
      // chal-3 is published but never completed, chal-open is STARTED, the UUID one has no attempt.
      expect(page.challengesList()).toEqual([
        { id: 'chal-1', title: 'Desafío 1' },
        { id: 'chal-2', title: 'Desafío 2' },
      ]);
    });

    it('lets staff pick every challenge of the cohort', async () => {
      asStaff();
      const page = await settled();

      expect(page.challengesList().map(option => option.id)).toEqual([
        'chal-1',
        'chal-2',
        'chal-3',
        CHALLENGE_UUID,
      ]);
    });

    it('lets a global admin without a cohort role pick every challenge', async () => {
      permissionsMock.can.mockImplementation((c: string) => c === 'previewChallenges');
      store.applyCohortData({
        me: { ...mockMe, cohortRole: 'STUDENT' },
        community: store.community()!,
        forums: mockForums,
      });
      const page = await settled();

      expect(page.challengesList().map(option => option.id)).toEqual([
        'chal-1',
        'chal-2',
        'chal-3',
        CHALLENGE_UUID,
      ]);
    });

    it('labels a challenge without title with a neutral text, never with its UUID', async () => {
      asStaff();
      const page = await settled();

      const untitled = page.challengesList().find(option => option.id === CHALLENGE_UUID);
      expect(untitled?.title).toBe('Desafío sin título');
      expect(page.challengesList().some(option => UUID_PATTERN.test(option.title))).toBe(false);
    });

    it('treats a blank title as untitled', async () => {
      asStaff();
      cohortChallengesMock.list.mockReturnValue(of([{ challengeId: 'chal-1', title: '   ' }]));
      const page = await settled();

      expect(page.challengesList()).toEqual([{ id: 'chal-1', title: 'Desafío sin título' }]);
    });

    it('offers nothing to a student who completed none of the challenges', async () => {
      myAttemptsServiceMock.listAll.mockReturnValue(of([]));

      const page = await settled();

      expect(page.challengesList()).toEqual([]);
      expect(page.challengesFailed()).toBe(false);
      expect(page.challengesLoading()).toBe(false);
    });

    it.each([403, 503])('reports a %s from Roadmap as a failure with retry', async status => {
      cohortChallengesMock.list.mockReturnValue(
        throwError(() => createApiError(status, 'forbidden')),
      );
      const page = await settled();

      expect(page.challengesFailed()).toBe(true);
      expect(page.challengesList()).toEqual([]);

      cohortChallengesMock.list.mockReturnValue(of(mockCohortChallenges));
      page.retryChallenges();
      await fixture.whenStable();
      expect(page.challengesFailed()).toBe(false);
      expect(page.challengesList().length).toBe(2);
    });

    it('also reports a failure of the attempts of a student and retries them', async () => {
      myAttemptsServiceMock.listAll.mockReturnValue(throwError(() => new Error('down')));
      const page = await settled();

      expect(page.challengesFailed()).toBe(true);
      expect(page.challengesList()).toEqual([]);

      myAttemptsServiceMock.listAll.mockReturnValue(of(mockAttemptsData.data));
      page.retryChallenges();
      await fixture.whenStable();
      expect(page.challengesFailed()).toBe(false);
      expect(page.challengesList().length).toBe(2);
    });

    it('preselects the challenge of the route with the title of the list', async () => {
      activatedRouteMock.snapshot.queryParamMap.get = vi.fn().mockImplementation((key: string) => {
        if (key === 'desafio') return 'chal-2';
        return null;
      });
      const page = await settled();

      expect(page.routeChallengeId()).toBe('chal-2');
      expect(page.initialType()).toBe('CHALLENGE_RESOLUTION');
      expect(page.initialChallengeId()).toBe('chal-2');
      expect(page.challengesList().find(option => option.id === 'chal-2')?.title).toBe('Desafío 2');
    });

    it('does not preselect nor list a route challenge the person may not resolve', async () => {
      activatedRouteMock.snapshot.queryParamMap.get = vi.fn().mockImplementation((key: string) => {
        if (key === 'desafio') return 'chal-999';
        return null;
      });
      const page = await settled();

      expect(page.initialType()).toBe('CHALLENGE_RESOLUTION');
      expect(page.initialChallengeId()).toBe('');
      expect(page.challengesList().some(option => option.id === 'chal-999')).toBe(false);
    });
  });

  it('does not read own attempts for a role without them, such as a professor', () => {
    myAttemptsServiceMock.listAll.mockClear();
    permissionsMock.can.mockImplementation(
      (capability: string) => capability !== 'viewOwnAttempts',
    );
    TestBed.createComponent(PostEditorPageComponent);
    expect(permissionsMock.can).toHaveBeenCalledWith('viewOwnAttempts');
    expect(myAttemptsServiceMock.listAll).not.toHaveBeenCalled();
  });

  it('does not create a second post while the first publication is pending', () => {
    const response = new Subject<PostResponse>();
    communityServiceMock.createPost.mockReturnValue(response);
    const payload: SubmitPostEvent = {
      forumId: 'f-1',
      postType: 'QUESTION',
      title: 'A valid question title',
      contentMarkdown: '**Question**',
      tags: ['java'],
      challengeId: null,
    };
    component.onSubmit(payload);
    component.onSubmit(payload);
    expect(communityServiceMock.createPost).toHaveBeenCalledTimes(1);
    response.complete();
  });
  it('retains backend field errors for inline correction after a rejected request', () => {
    const failure = createApiError(422, 'validation-failed');
    failure.problem.errors = [{ field: 'content_markdown', code: 'VALIDATION', params: {} }];
    communityServiceMock.createPost.mockReturnValue(throwError(() => failure));
    component.onSubmit({
      forumId: 'f-1',
      postType: 'QUESTION',
      title: 'Question title',
      contentMarkdown: '**draft**',
      tags: ['java'],
    });
    expect(component.fieldErrors()).toEqual({ contentMarkdown: 'serverField' });
    component.clearField('contentMarkdown');
    expect(component.fieldErrors()).toEqual({});
    expect(component.serverError()).toBeNull();
  });

  it('keeps the draft until the user confirms leaving and reuses the pending decision', async () => {
    component.formDirty.set(true);
    const decision = component.canLeave();
    expect(component.canLeave()).toBe(decision);
    expect(component.confirmLeave()).toBe(true);
    component.resolveLeave(false);
    expect(await decision).toBe(false);
    expect(component.dirty()).toBe(true);
    const confirmed = component.canLeave();
    component.resolveLeave(true);
    expect(await confirmed).toBe(true);
  });

  it('keeps the publishing texts in the leave modal when a new post is written', () => {
    component.formDirty.set(true);
    void component.canLeave();
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('¿Salir sin publicar?');
    expect(text).toContain('Vas a perder el contenido de esta pregunta.');
    expect(text).toContain('Salir sin publicar');
    expect(text).not.toContain('Salir sin guardar');
  });

  it('debounces tag suggestions and suppresses results for an obsolete prefix', async () => {
    const http = TestBed.inject(HttpTestingController);
    component.tagPrefix.set('ja');
    fixture.detectChanges();
    http.expectNone(request => request.url.includes('/tags'));
    await new Promise(resolve => setTimeout(resolve, 330));
    fixture.detectChanges();
    const request = http.expectOne('/api/community/cohorts/cohort-100/tags?q=ja');
    request.flush([{ id: 'tag-java', name: 'java', normalizedName: 'java', usageCount: 2 }]);
    await fixture.whenStable();
    expect(component.tagSuggestions().map(tag => tag.name)).toEqual(['java']);
    component.tagPrefix.set('sp');
    fixture.detectChanges();
    expect(component.tagSuggestions()).toEqual([]);
    fixture.destroy();
    http.verify({ ignoreCancelled: true });
  });
  it('does not warn about a discarded attachment when the remaining editor is pristine', () => {
    component.onAttachmentFilesSelected([
      new File(['content'], 'Main.java', { type: 'text/x-java' }),
    ]);
    fixture.detectChanges();
    expect(component.dirty()).toBe(true);
    component.onAttachmentUploadRemoved(component.attachmentUploads()[0].id);
    fixture.detectChanges();
    expect(component.dirty()).toBe(false);
    expect(component.canLeave()).toBe(true);
  });

  describe('edit mode', () => {
    const THREAD = ['/courses', 'cohort-100', 'community', 'posts', 'post-1'];
    let getPostThread: ReturnType<typeof vi.fn>;
    let updatePost: ReturnType<typeof vi.fn>;

    const detail = (patch: Partial<PostDetail> = {}): PostDetail =>
      ({
        id: 'post-1',
        cohortId: 'cohort-100',
        forumId: 'f-1',
        authorUserId: 'u-1',
        postType: 'QUESTION',
        challengeId: null,
        title: 'Pregunta sobre grafos',
        contentMarkdown: 'Explicación detallada...',
        status: 'OPEN',
        isDeleted: false,
        tags: [{ id: 1, name: 'grafos', slug: 'grafos' }],
        attachments: [],
        comments: [],
        answers: [],
        ...patch,
      }) as unknown as PostDetail;

    const open = async (
      post: PostDetail | Observable<PostDetail> = detail(),
      role: CohortMe['cohortRole'] = 'STUDENT',
      me: Partial<CohortMe> = {},
      settle = true,
    ): Promise<PostEditorPageComponent> => {
      permissionsMock.can.mockImplementation((c: string) =>
        c === 'previewChallenges'
          ? role === 'PROFESSOR' || role === 'ADMIN' || role === 'GESTOR'
          : c !== 'previewChallenges',
      );
      store.applyCohortData({
        me: { ...mockMe, cohortRole: role, ...me },
        community: store.community()!,
        forums: mockForums,
      });
      getPostThread = vi.fn().mockReturnValue('pipe' in post ? post : of(post));
      updatePost = vi.fn().mockReturnValue(of(detail()));
      Object.assign(communityServiceMock, { getPostThread, updatePost });
      activatedRouteMock.snapshot.paramMap.get = vi
        .fn()
        .mockImplementation((key: string) => (key === 'postId' ? 'post-1' : null));
      fixture = TestBed.createComponent(PostEditorPageComponent);
      fixture.detectChanges();
      if (settle) await fixture.whenStable();
      fixture.detectChanges();
      component = fixture.componentInstance;
      return component;
    };

    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const editor = (): PostEditorComponent | undefined =>
      fixture.debugElement.query(By.directive(PostEditorComponent))?.componentInstance as
        PostEditorComponent | undefined;

    it('loads the post of the route and opens the editor with its values', async () => {
      await open();

      expect(getPostThread).toHaveBeenCalledWith('post-1', 0, 1);
      expect(editor()?.title()).toBe('Pregunta sobre grafos');
      expect(editor()?.isEditMode()).toBe(true);
      expect(root().textContent).toContain('Volver a la publicación');
    });

    it('does not ask for challenges nor attempts, which only a new post needs', async () => {
      cohortChallengesMock.list.mockClear();
      await open();

      expect(cohortChallengesMock.list).not.toHaveBeenCalled();
    });

    it('shows the loading state while the post arrives', async () => {
      const pending = new Subject<PostDetail>();
      await open(pending, 'STUDENT', {}, false);

      expect(editor()).toBeUndefined();
      expect(root().querySelector('generic-page-loading')).not.toBeNull();
    });

    it('explains a failed load and retries it', async () => {
      await open(throwError(() => createApiError(500, 'internal-error')));

      expect(editor()).toBeUndefined();
      expect(root().querySelector('app-error-state')).not.toBeNull();
      getPostThread.mockClear();
      getPostThread.mockReturnValue(of(detail()));
      component.retryPost();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(getPostThread).toHaveBeenCalledOnce();
      expect(editor()).toBeDefined();
    });

    it.each([
      ['a student who is not the author', detail({ authorUserId: 'u-99' }), 'STUDENT'],
      ['a locked post, even for its author', detail({ status: 'LOCKED' }), 'STUDENT'],
      ['a deleted post', detail({ isDeleted: true }), 'PROFESSOR'],
    ] as const)('does not open the editor for %s', async (_name, post, role) => {
      await open(post, role);

      expect(editor()).toBeUndefined();
      expect(root().querySelector('generic-callout[tone="warning"]')?.textContent).toContain(
        'No podés editar esta publicación',
      );
    });

    it('says the community is read only instead', async () => {
      await open(detail(), 'STUDENT', { isReadOnly: true });

      expect(editor()).toBeUndefined();
      expect(root().querySelector('generic-callout[tone="warning"]')?.textContent).toContain(
        'solo lectura',
      );
    });

    it('lets staff edit a post of someone else, asking for a reason', async () => {
      await open(detail({ authorUserId: 'u-99' }), 'PROFESSOR');

      expect(editor()).toBeDefined();
      expect(editor()?.reasonRequired()).toBe(true);
      expect(editor()?.canEditBody()).toBe(true);
    });

    it('lets a moderator who only edits titles and tags change them but not the text', async () => {
      store.applyCohortData({
        me: {
          ...mockMe,
          permissions: { ...mockMe.permissions, canEditTagsAndTitles: true },
        },
        community: store.community()!,
        forums: mockForums,
      });
      getPostThread = vi.fn().mockReturnValue(of(detail({ authorUserId: 'u-99' })));
      Object.assign(communityServiceMock, { getPostThread, updatePost: vi.fn() });
      activatedRouteMock.snapshot.paramMap.get = vi
        .fn()
        .mockImplementation((key: string) => (key === 'postId' ? 'post-1' : null));
      fixture = TestBed.createComponent(PostEditorPageComponent);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(editor()?.canEditBody()).toBe(false);
      expect(editor()?.reasonRequired()).toBe(true);
    });

    it('lets the author edit without a reason and goes back to the thread', async () => {
      await open();
      expect(editor()?.reasonRequired()).toBe(false);

      const form = editor()!;
      form.edit('title', 'Pregunta sobre grafos dirigidos');
      fixture.detectChanges();
      root()
        .querySelector('form')!
        .dispatchEvent(new Event('submit', { cancelable: true }));

      expect(updatePost).toHaveBeenCalledWith('post-1', {
        title: 'Pregunta sobre grafos dirigidos',
        tags: ['grafos'],
      });
      expect(toastMock.success).toHaveBeenCalledWith('Publicación actualizada correctamente.');
      expect(routerMock.navigate).toHaveBeenCalledWith(THREAD);
      expect(component.canLeave()).toBe(true);
    });

    it('stays on the editor with a message when the save fails', async () => {
      await open();
      updatePost.mockReturnValue(throwError(() => createApiError(409, 'conflict')));
      component.onUpdate({ title: 'Pregunta sobre grafos dirigidos' });

      expect(routerMock.navigate).not.toHaveBeenCalled();
      expect(component.loading()).toBe(false);
      expect(component.serverError()).toBe('Esta publicación está bloqueada.');
    });

    it.each([
      [createApiError(409, 'community-read-only'), 'community.thread.errors.readOnly'],
      [createApiError(409, 'conflict'), 'community.thread.errors.locked'],
      [createApiError(403, 'access-denied'), 'community.thread.errors.accessDenied'],
      [createApiError(500, 'internal-error'), 'community.thread.edit.error'],
    ])('maps %# to its own message', async (error, key) => {
      await open();
      updatePost.mockReturnValue(throwError(() => error));
      component.onUpdate({ title: 'Otro título más largo' });

      const expected = TestBed.inject(I18nPort).t(key);
      expect(component.serverError()).toBe(expected);
      expect(expected).not.toBe(key);
    });

    it('marks the fields the backend rejected on a validation error', async () => {
      await open();
      const rejection = new ApiError(
        {
          type: 'https://api.tpi.com/errors/validation',
          title: 'Validation',
          status: 422,
          detail: 'detail',
          instance: '/community',
          requestId: 'req-1',
          errors: [{ field: 'title', code: 'TOO_SHORT' }],
        } as never,
        'validation',
      );
      updatePost.mockReturnValue(throwError(() => rejection));
      component.onUpdate({ title: 'corto' });

      expect(component.fieldErrors().title).toBeDefined();
      expect(component.serverError()).toBe('Revisá los datos ingresados en la edición.');
    });

    it('does not send twice while a save is running', async () => {
      await open();
      updatePost.mockReturnValue(new Subject());
      component.onUpdate({ title: 'Otro título más largo' });
      component.onUpdate({ title: 'Otro título más largo' });

      expect(updatePost).toHaveBeenCalledOnce();
    });

    it('goes back to the thread when the person cancels', async () => {
      await open();
      component.onCancel();

      expect(routerMock.navigate).toHaveBeenCalledWith(THREAD);
    });

    it('asks before leaving with unsaved changes and not otherwise', async () => {
      await open();
      expect(component.canLeave()).toBe(true);

      editor()!.edit('title', 'Pregunta sobre grafos dirigidos');
      fixture.detectChanges();
      const decision = component.canLeave();
      expect(component.confirmLeave()).toBe(true);
      component.resolveLeave(true);
      await expect(decision).resolves.toBe(true);
    });

    it('keeps creating posts as before', () => {
      expect(component.isEditMode).toBe(false);
    });
  });
});

@Component({ selector: 'app-thread-stub', template: 'thread' })
class ThreadStubComponent {}

describe('PostEditorPageComponent leaving the edit page (real router and modal)', () => {
  const EDIT = '/courses/cohort-100/community/posts/post-1/edit';
  const THREAD = '/courses/cohort-100/community/posts/post-1';
  let harness: RouterTestingHarness;
  let router: Router;

  const post = {
    id: 'post-1',
    cohortId: 'cohort-100',
    forumId: 'f-1',
    authorUserId: 'u-1',
    postType: 'QUESTION',
    challengeId: null,
    title: 'Pregunta sobre grafos',
    contentMarkdown: 'Explicación detallada...',
    status: 'OPEN',
    isDeleted: false,
    tags: [{ id: 1, name: 'grafos', slug: 'grafos' }],
    attachments: [],
    comments: [],
    answers: [],
  } as unknown as PostDetail;

  const me: CohortMe = {
    userId: 'u-1',
    cohortId: 'cohort-100',
    cohortRole: 'STUDENT',
    isCohortModerator: false,
    isReadOnly: false,
    permissions: { canCreatePosts: true, canReply: true, canVote: true } as CohortMe['permissions'],
  };

  const page = (): PostEditorPageComponent =>
    harness.routeDebugElement!.componentInstance as PostEditorPageComponent;
  const root = (): HTMLElement => harness.routeNativeElement!;
  const text = (): string => root().textContent ?? '';
  const buttonByText = (label: string): HTMLElement =>
    Array.from(root().querySelectorAll<HTMLElement>('button')).find(b =>
      b.textContent?.includes(label),
    )!;
  const settle = async (): Promise<void> => {
    await new Promise(resolve => setTimeout(resolve, 30));
    harness.detectChanges();
  };

  const editTitle = (): void => {
    const input = root().querySelector<HTMLInputElement>(
      'input[name="title"], #post-title, input',
    )!;
    input.value = 'Pregunta sobre grafos dirigidos';
    input.dispatchEvent(new Event('input', { bubbles: true }));
  };

  const dirtyThenCancel = async (): Promise<void> => {
    editTitle();
    harness.detectChanges();
    buttonByText('Cancelar').click();
    await settle();
  };

  const setup = async (
    editGuards: (typeof unsavedChangesGuard)[] = [unsavedChangesGuard],
    extraRoutes: Route[] = [],
  ): Promise<void> => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([
          {
            path: 'courses/:cohortId/community/posts/:postId/edit',
            canDeactivate: editGuards,
            component: PostEditorPageComponent,
          },
          { path: 'courses/:cohortId/community/posts/:postId', component: ThreadStubComponent },
          { path: 'other', component: ThreadStubComponent },
          ...extraRoutes,
        ]),
        CommunityStore,
        {
          provide: CommunityService,
          useValue: { getPostThread: vi.fn().mockReturnValue(of(post)) },
        },
        { provide: CommunityCohortLoader, useValue: { retry: vi.fn() } },
        { provide: MyAttemptsService, useValue: { listAll: vi.fn().mockReturnValue(of([])) } },
        { provide: CohortChallengesService, useValue: { list: vi.fn().mockReturnValue(of([])) } },
        { provide: PermissionsService, useValue: { can: vi.fn().mockReturnValue(false) } },
        { provide: BreadcrumbService, useValue: { bindPageCrumbs: vi.fn() } },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
      ],
    });
    TestBed.inject(CommunityStore).applyCohortData({
      me,
      community: {
        id: 'comm-1',
        cohortId: 'cohort-100',
        courseBaseId: 'course-1',
        name: 'Comunidad',
        status: 'ACTIVE',
        createdAt: '2026-10-19T00:00:00Z',
        archivedAt: null,
      },
      forums: [],
    });
    router = TestBed.inject(Router);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(EDIT);
    await harness.fixture.whenStable();
    harness.detectChanges();
  };

  const alertDialogs = (): number => (text().includes('Seguir escribiendo') ? 1 : 0);
  const waitReal = (ms: number): Promise<void> => new Promise(resolve => setTimeout(resolve, ms));
  /** Resolves with false when the navigation does not finish in time (never an unbounded wait). */
  const navigatesWithin = async (url: string, ms: number): Promise<boolean> => {
    const done = router.navigateByUrl(url);
    return Promise.race([done, waitReal(ms).then(() => false)]);
  };
  const settleAll = async (): Promise<void> => {
    await settle();
    await waitReal(100);
    harness.detectChanges();
  };

  it('returns to the thread after confirming "Salir sin guardar" and keeps navigating', async () => {
    await setup();
    await dirtyThenCancel();
    expect(text()).toContain('Seguir escribiendo');

    buttonByText('Salir sin guardar').click();
    await settle();

    expect(router.url).toBe(THREAD);
    await router.navigateByUrl('/other');
    expect(router.url).toBe('/other');
  });

  it('keeps the draft and closes the modal on "Seguir escribiendo", then still asks again', async () => {
    await setup();
    await dirtyThenCancel();

    buttonByText('Seguir escribiendo').click();
    await settle();

    expect(router.url).toBe(EDIT);
    expect(text()).not.toContain('Seguir escribiendo');
    expect(page().dirty()).toBe(true);

    await dirtyThenCancel();
    expect(text()).toContain('Seguir escribiendo');
    buttonByText('Salir sin guardar').click();
    await settle();
    expect(router.url).toBe(THREAD);
  });

  it('says the edit is lost, not that nothing is published, when leaving in edit mode', async () => {
    await setup();
    await dirtyThenCancel();

    expect(text()).toContain('¿Salir sin guardar?');
    expect(text()).toContain('Vas a perder los cambios de esta publicación.');
    expect(text()).toContain('Salir sin guardar');
    expect(text()).not.toContain('Salir sin publicar');
    expect(text()).toContain('Seguir escribiendo');
  });

  it('does not deadlock when the router checks canDeactivate twice for the same navigation', async () => {
    await setup([unsavedChangesGuard, unsavedChangesGuard]);
    await dirtyThenCancel();

    buttonByText('Salir sin guardar').click();
    await settleAll();

    expect(router.url).toBe(THREAD);
    expect(alertDialogs()).toBe(0);
    expect(await navigatesWithin('/other', 500)).toBe(true);
    expect(router.url).toBe('/other');
  });

  it('does not deadlock when a redirect navigation starts right after the confirmation', async () => {
    await setup([unsavedChangesGuard]);
    // The thread route redirects: a second navigation begins while the editor is still active.
    router.resetConfig([
      {
        path: 'courses/:cohortId/community/posts/:postId/edit',
        canDeactivate: [unsavedChangesGuard],
        component: PostEditorPageComponent,
      },
      {
        path: 'courses/:cohortId/community/posts/:postId',
        canActivate: [(): UrlTree => inject(Router).parseUrl('/moved')],
        component: ThreadStubComponent,
      },
      { path: 'moved', component: ThreadStubComponent },
      { path: 'other', component: ThreadStubComponent },
    ]);
    await dirtyThenCancel();

    buttonByText('Salir sin guardar').click();
    await settleAll();

    expect(router.url).toBe('/moved');
    expect(alertDialogs()).toBe(0);
    expect(await navigatesWithin('/other', 500)).toBe(true);
  });

  it('answers true again at once after the person confirmed leaving', async () => {
    await setup();
    editTitle();
    harness.detectChanges();

    const first = page().canLeave();
    harness.detectChanges();
    buttonByText('Salir sin guardar').click();
    await expect(first).resolves.toBe(true);

    expect(page().canLeave()).toBe(true);
  });

  it('asks again after the person decided to stay', async () => {
    await setup();
    editTitle();
    harness.detectChanges();

    const first = page().canLeave();
    harness.detectChanges();
    buttonByText('Seguir escribiendo').click();
    await expect(first).resolves.toBe(false);
    await settle();
    const again = page().canLeave();
    await settle();
    expect(again).toBeInstanceOf(Promise);
    expect(page().confirmLeave()).toBe(true);
    expect(alertDialogs()).toBe(1);
  });

  it('asks again after an approved navigation ends cancelled by another guard', async () => {
    await setup(
      [unsavedChangesGuard],
      [{ path: 'blocked', canActivate: [(): boolean => false], component: ThreadStubComponent }],
    );
    editTitle();
    harness.detectChanges();
    const blocked = router.navigateByUrl('/blocked');
    await settle();
    buttonByText('Salir sin guardar').click();
    await blocked;
    await settleAll();
    expect(router.url).toBe(EDIT);

    const again = page().canLeave();
    await settle();
    expect(again).toBeInstanceOf(Promise);
    expect(alertDialogs()).toBe(1);
  });

  it('resolves the leave decision when the navigation comes from the Back button', async () => {
    await setup();
    await router.navigateByUrl('/other');
    router.initialNavigation();
    await router.navigateByUrl(EDIT);
    harness.detectChanges();
    editTitle();
    harness.detectChanges();

    TestBed.inject(Location).back();
    await waitReal(100);
    await settle();
    expect(text()).toContain('Seguir escribiendo');
    buttonByText('Salir sin guardar').click();
    await settleAll();

    expect(router.url).toBe('/other');
    expect(alertDialogs()).toBe(0);
  });
});
