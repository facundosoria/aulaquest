import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import {
  ActivatedRoute,
  NavigationCancel,
  NavigationCancellationCode,
  NavigationEnd,
  NavigationError,
  Router,
  convertToParamMap,
  provideRouter,
  type ParamMap,
} from '@angular/router';
import { GenericMarkdownEditor } from '@2026-p4-fe/ui';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ApiError } from '../../../../core/models/problem-details.model';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  AgentNote,
  FeedItem,
  PostComment,
  PostDetail,
  ThreadAnswer,
  Forum,
} from '../../data-access/community.models';
import { CohortChallengesService } from '../../data-access/cohort-challenges.service';
import { CommunityCohortLoader } from '../../data-access/community-cohort-loader';
import { CommunityService } from '../../data-access/community.service';
import { CommunityStore } from '../../data-access/community.store';
import { ChallengeResolutionLinkComponent } from '../../ui/challenge-resolution-link/challenge-resolution-link.component';
import { CommentThreadComponent } from '../../ui/comment-thread/comment-thread.component';
import { CommunityMarkdownComponent } from '../../ui/community-markdown/community-markdown.component';
import { ReportButtonComponent } from '../../ui/report-button/report-button.component';
import {
  REVEALED_CLASS,
  REVEALED_HIGHLIGHT_MS,
  ThreadPageComponent,
} from './thread-page.component';

describe('ThreadPageComponent', () => {
  let component: ThreadPageComponent;
  let fixture: ComponentFixture<ThreadPageComponent>;
  let store: CommunityStore;
  /** Fragment of the URL of the thread (`#answer-<id>`, `#comment-<id>`). */
  let fragment$: BehaviorSubject<string | null>;
  let queryParams$: BehaviorSubject<ParamMap>;
  let communityService: {
    getPostThread: ReturnType<typeof vi.fn>;
    createAnswer: ReturnType<typeof vi.fn>;
    acceptAnswer: ReturnType<typeof vi.fn>;
    votePost: ReturnType<typeof vi.fn>;
    voteAnswer: ReturnType<typeof vi.fn>;
    getAttachmentDownloadUrl: ReturnType<typeof vi.fn>;
    deleteAttachment: ReturnType<typeof vi.fn>;
    uploadAttachment: ReturnType<typeof vi.fn>;
    uploadAnswerAttachment: ReturnType<typeof vi.fn>;
    updatePost: ReturnType<typeof vi.fn>;
    deletePost: ReturnType<typeof vi.fn>;
    updateAnswer: ReturnType<typeof vi.fn>;
    deleteAnswer: ReturnType<typeof vi.fn>;
    moderate: ReturnType<typeof vi.fn>;
    searchPosts: ReturnType<typeof vi.fn>;
    commentPost: ReturnType<typeof vi.fn>;
    commentAnswer: ReturnType<typeof vi.fn>;
    deleteComment: ReturnType<typeof vi.fn>;
    updateComment: ReturnType<typeof vi.fn>;
    validatePost: ReturnType<typeof vi.fn>;
    invalidatePost: ReturnType<typeof vi.fn>;
    validateAnswer: ReturnType<typeof vi.fn>;
    invalidateAnswer: ReturnType<typeof vi.fn>;
  };
  let cohortChallenges: { list: ReturnType<typeof vi.fn> };
  let permissions: { can: ReturnType<typeof vi.fn> };
  let toastService: {
    error: ReturnType<typeof vi.fn>;
    success: ReturnType<typeof vi.fn>;
    info: ReturnType<typeof vi.fn>;
    dismiss: ReturnType<typeof vi.fn>;
  };

  const fakeDictionary = {
    'community.author.unknown': 'Autor desconocido',
    'community.title': 'Comunidad',
    'community.thread.joinConversation': 'Sumate a la conversación',
    'community.thread.revealMissing': 'Este contenido ya no está disponible.',
    'community.thread.answersCount': 'Respuestas ({{ count }})',
    'community.thread.viewsCount': '{{ count }} vistas',
    'community.thread.answersTitle': 'Respuestas',
    'community.thread.yourAnswerTitle': 'Tu respuesta',
    'community.thread.answerPlaceholder': 'Escribe tu respuesta...',
    'community.thread.submitAnswer': 'Publicar respuesta',
    'community.thread.submitting': 'Publicando...',
    'community.thread.answerRequired': 'La respuesta no puede estar vacía',
    'community.thread.acceptedBadge': 'Respuesta aceptada',
    'community.thread.teacherValidatedBadge': 'Validada por el docente',
    'community.thread.acceptAsSolution': 'Aceptar respuesta',
    'community.thread.unacceptSolution': 'Quitar aceptación',
    'community.thread.validateOfficially': 'Validar',
    'community.thread.unvalidateOfficially': 'Quitar validación',
    'community.thread.errors.validateFailed': 'No se pudo actualizar la validación docente.',
    'community.thread.errors.locked': 'Esta publicación está cerrada.',
    'community.thread.errors.readOnly': 'La comunidad se encuentra en modo solo lectura.',
    'community.thread.errors.accessDenied': 'No tenés permisos para realizar esta acción.',
    'community.thread.lockedNotice': 'Esta publicación está cerrada.',
    'community.thread.readOnlyNotice': 'La comunidad está en solo lectura.',
    'community.thread.deletedPost': 'Publicación eliminada.',
    'community.thread.deletedAnswer': 'Respuesta eliminada.',
    'community.thread.badgeFeatured': 'Destacada',
    'community.thread.loadMore': 'Cargar más respuestas',
    'community.thread.loadingMore': 'Cargando más respuestas...',
    'community.thread.report': 'Reportar',
    'community.thread.reportSent': 'Reporte enviado para moderación.',
    'community.thread.status.OPEN': 'Abierta',
    'community.thread.status.ANSWERED': 'Respondida',
    'community.thread.status.SOLVED': 'Resuelta',
    'community.thread.status.LOCKED': 'Cerrada',
    'community.thread.status.DUPLICATE': 'Duplicada',
    'community.thread.attachments.title': 'Archivos adjuntos',
    'community.thread.attachments.download': 'Descargar',
    'community.thread.attachments.downloadAria': 'Descargar {{ filename }}',
    'community.thread.attachments.delete': 'Eliminar',
    'community.thread.attachments.deleteAria': 'Eliminar archivo adjunto {{ filename }}',
    'community.thread.attachments.deleteConfirmTitle': 'Eliminar archivo adjunto',
    'community.thread.attachments.deleteConfirmMessage':
      '¿Estás seguro de que deseas eliminar «{{ filename }}»? Esta acción no se puede deshacer.',
    'community.thread.attachments.deleteConfirm': 'Eliminar',
    'community.thread.attachments.deleteCancel': 'Cancelar',
    'community.thread.attachments.deleteSuccess': 'Archivo adjunto eliminado correctamente.',
    'community.thread.attachments.deleteError': 'No se pudo eliminar el archivo adjunto.',
    'community.thread.attachments.downloadError': 'No se pudo obtener el enlace de descarga.',
    'community.attachments.title': 'Archivos adjuntos',
    'community.attachments.description': 'Te quedan {{ remaining }} lugares.',
    'community.attachments.chooseFiles': 'Elegir archivos',
    'community.attachments.queueLabel': 'Archivos seleccionados',
    'community.attachments.pickerTitle': 'Adjuntar archivos',
    'community.attachments.pickerDescription': 'Hasta 10 archivos de 5 MB.',
    'community.attachments.dropzoneLabel': 'Soltá los archivos acá',
    'community.attachments.dropzoneHint': 'o elegilos desde tu dispositivo',
    'community.attachments.maxSizeHint': 'Hasta {{ maxSizeMb }} MB',
    'community.attachments.cancel': 'Cancelar',
    'community.attachments.addSelected': 'Agregar seleccionados',
    'community.attachments.upload': 'Subir archivos',
    'community.attachments.retry': 'Reintentar',
    'community.attachments.remove': 'Quitar archivo',
    'community.attachments.removeAria': 'Quitar {{ filename }}',
    'community.attachments.status.queued': 'En espera',
    'community.attachments.status.uploading': 'Subiendo',
    'community.attachments.status.confirming': 'Confirmando',
    'community.attachments.status.failed': 'No se pudo subir',
    'community.attachments.status.invalid': 'Revisá este archivo',
    'community.attachments.status.percent': '{{ percent }} por ciento transferido',
    'community.attachments.errors.uploadFailed': 'No se pudo subir {{ filename }}.',
    'community.attachments.success': 'Archivos adjuntos cargados.',
    'community.thread.errors.submitFailed': 'No se pudo publicar la respuesta.',
    'community.thread.errors.answerAttachmentsFailed':
      'Publicamos tu respuesta, pero no pudimos subir: {{ filenames }}.',
    'community.thread.errors.acceptFailed': 'No se pudo actualizar la solución.',
    'community.votes.upvote': 'Votar a favor',
    'community.votes.downvote': 'Votar en contra',
    'community.votes.score': 'Puntuación: {{ score }}',
    'community.votes.ownContent': 'No podés votar tu propio contenido',
    'community.votes.errors.selfVote': 'No podés votar tu propio contenido.',
    'community.votes.errors.conflict': 'Esta publicación se encuentra cerrada.',
    'community.votes.errors.forbidden': 'No tenés permiso para votar en esta cohorte.',
    'community.votes.errors.readOnly': 'La comunidad se encuentra en modo solo lectura.',
    'community.votes.errors.generic': 'No se pudo registrar tu voto.',
    'community.errorState.title': 'Error',
    'community.errorState.description': 'No se pudo cargar',
    'community.errorState.notFound.title': 'Hilo no encontrado',
    'community.errorState.notFound.description': 'No encontramos este hilo',
    'community.errorState.forbidden.title': 'Hilo sin acceso',
    'community.errorState.forbidden.description': 'No tenés acceso a este hilo',
    'community.errorState.retry': 'Reintentar',
    'community.thread.actions.postLabel': 'Acciones de la publicación',
    'community.thread.actions.answerLabel': 'Acciones de la respuesta',
    'community.thread.actions.edit': 'Editar',
    'community.thread.actions.delete': 'Eliminar',
    'community.thread.edit.title': 'Editar publicación',
    'community.thread.edit.answerTitle': 'Editar respuesta',
    'community.thread.edit.contentLabel': 'Contenido',
    'community.thread.edit.reasonLabel': 'Motivo de la edición',
    'community.thread.edit.reasonHint': 'Obligatorio al editar contenido ajeno.',
    'community.thread.edit.save': 'Guardar cambios',
    'community.thread.edit.saving': 'Guardando...',
    'community.thread.edit.cancel': 'Cancelar',
    'community.thread.edit.errors.contentRequired': 'El contenido no puede estar vacío.',
    'community.thread.edit.errors.contentLength':
      'El contenido no puede superar los 30.000 caracteres.',
    'community.thread.edit.errors.reasonRequired':
      'El motivo es obligatorio al editar contenido ajeno.',
    'community.thread.edit.errors.reasonLength': 'El motivo no puede superar los 500 caracteres.',
    'community.thread.edit.errors.validationFailed': 'Revisá los datos ingresados en la edición.',
    'community.thread.edit.summary.title': 'Revisa los siguientes campos:',
    'community.thread.edit.savingInProgress':
      'Esperá a que termine de guardarse la edición actual.',
    'community.thread.edit.unsavedWarning':
      'Tenés cambios sin guardar en la edición actual. Guardá o cancelá antes de editar otro contenido.',
    'community.thread.edit.successPost': 'Publicación actualizada correctamente.',
    'community.thread.edit.successAnswer': 'Respuesta actualizada correctamente.',
    'community.thread.edit.error':
      'No se pudieron guardar los cambios. Intenta de nuevo más tarde.',
    'community.thread.deleteConfirm.postTitle': '¿Eliminar publicación?',
    'community.thread.deleteConfirm.postMessage':
      '¿Estás seguro de que deseas eliminar esta publicación?',
    'community.thread.deleteConfirm.answerTitle': '¿Eliminar respuesta?',
    'community.thread.deleteConfirm.answerMessage':
      '¿Estás seguro de que deseas eliminar esta respuesta?',
    'community.thread.deleteConfirm.confirm': 'Eliminar',
    'community.thread.deleteConfirm.cancel': 'Cancelar',
    'community.thread.deleteConfirm.successPost': 'Publicación eliminada correctamente.',
    'community.thread.deleteConfirm.successAnswer': 'Respuesta eliminada correctamente.',
    'community.thread.deleteConfirm.error':
      'No se pudo eliminar el contenido. Intenta de nuevo más tarde.',
    'community.thread.deletedContent': 'Contenido eliminado',
    'community.thread.comments.add': 'Comentar',
    'community.thread.comments.toggleAria': 'Comentar. Comentarios: {{ count }}',
    'community.thread.comments.countAria': 'Comentarios: {{ count }}',
    'community.thread.comments.toggleConversationAria':
      'Comentar. Respuestas y comentarios: {{ count }}',
    'community.thread.comments.countConversationAria': 'Respuestas y comentarios: {{ count }}',
    'community.thread.comments.listLabel': 'Comentarios',
    'community.thread.comments.deleted': 'Comentario eliminado',
    'community.thread.comments.hidden': 'Comentario oculto por moderación',
    'community.hidden.badge': 'Oculto',
    'community.hidden.reason': 'Contenido oculto por moderación',
    'community.thread.comments.delete': 'Eliminar comentario',
    'community.thread.comments.composerLabel': 'Tu comentario',
    'community.thread.comments.placeholder': 'Escribí un comentario...',
    'community.thread.comments.submit': 'Publicar comentario',
    'community.thread.comments.submitting': 'Publicando...',
    'community.thread.comments.cancel': 'Cancelar comentario',
    'community.thread.comments.success': 'Comentario publicado.',
    'community.thread.comments.errors.required': 'Escribí un comentario antes de enviarlo.',
    'community.thread.comments.errors.submitFailed': 'No se pudo publicar el comentario.',
    'community.thread.comments.errors.locked': 'La publicación está cerrada.',
    'community.thread.comments.errors.readOnly': 'La comunidad está en modo solo lectura.',
    'community.thread.comments.errors.accessDenied': 'No tenés permiso para comentar.',
    'community.thread.comments.errors.notFound': 'El contenido ya no está disponible.',
    'community.thread.comments.errors.validationFailed': 'Revisá el comentario.',
    'community.thread.comments.deleteConfirm.success': 'Comentario eliminado.',
    'community.thread.comments.editSuccess': 'Comentario actualizado correctamente.',
  };

  const mockPost: PostDetail = {
    id: 'post-1',
    cohortId: 'c-100',
    forumId: 'f-1',
    authorUserId: 'user-author',
    author: {
      userId: 'user-author',
      displayName: 'Ada Lovelace',
      avatarUrl: null,
    },
    postType: 'QUESTION',
    challengeId: null,
    title: '¿Cómo funciona la recursión?',
    contentMarkdown: 'Tengo dudas sobre cómo definir el caso base.',
    status: 'OPEN',
    canonicalPostId: null,
    score: 10,
    upvotesCount: 12,
    downvotesCount: 2,
    myVote: 0,
    answersCount: 1,
    viewsCount: 45,
    isFeatured: true,
    isTeacherValidated: false,
    isDeleted: false,
    createdAt: '2026-10-19T10:00:00Z',
    updatedAt: '2026-10-19T10:00:00Z',
    tags: [
      { id: 1, name: 'Recursión', slug: 'recursion' },
      { id: 2, name: 'Algoritmos', slug: 'algoritmos' },
    ],
    attachments: [
      {
        id: 'att-1',
        postId: 'post-1',
        filename: 'manual.pdf',
        fileSize: 1024,
        contentType: 'application/pdf',
        uploadedByUserId: 'user-author',
      },
      {
        id: 'att-2',
        postId: 'post-1',
        filename: 'diagram.png',
        fileSize: 2048,
        contentType: 'image/png',
        uploadedByUserId: 'user-other',
        previewUrl: 'https://garage.example.com/diagram.png?signed=preview',
      },
    ],
    comments: [],
    answers: [
      {
        id: 'answer-1',
        postId: 'post-1',
        authorUserId: 'user-other',
        author: {
          userId: 'user-other',
          displayName: 'Alan Turing',
          avatarUrl: null,
        },
        contentMarkdown: 'El caso base detiene la recursión retornando un valor constante.',
        score: 5,
        upvotesCount: 5,
        downvotesCount: 0,
        myVote: 0,
        isAccepted: false,
        isTeacherValidated: true,
        isHidden: false,
        isDeleted: false,
        createdAt: '2026-10-19T11:00:00Z',
        updatedAt: '2026-10-19T11:00:00Z',
      },
    ],
    page: 0,
    size: 50,
    totalAnswers: 1,
    totalPages: 1,
  };

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });
  beforeEach(async () => {
    // The text preview of an attachment reads its file with fetch.
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: true,
        arrayBuffer: () => Promise.resolve(new TextEncoder().encode('code').buffer),
      }),
    );
    fragment$ = new BehaviorSubject<string | null>(null);
    queryParams$ = new BehaviorSubject<ParamMap>(convertToParamMap({}));
    communityService = {
      getPostThread: vi.fn().mockReturnValue(of(mockPost)),
      createAnswer: vi.fn(),
      acceptAnswer: vi.fn(),
      votePost: vi
        .fn()
        .mockReturnValue(of({ score: 11, upvotesCount: 13, downvotesCount: 2, myVote: 1 })),
      voteAnswer: vi
        .fn()
        .mockReturnValue(of({ score: 6, upvotesCount: 6, downvotesCount: 0, myVote: 1 })),
      getAttachmentDownloadUrl: vi.fn().mockReturnValue(
        of({
          url: 'https://garage.example.com/file?signed=true',
          expiresAt: '2026-10-21T18:00:00Z',
        }),
      ),
      deleteAttachment: vi.fn().mockReturnValue(of(void 0)),
      uploadAttachment: vi.fn().mockReturnValue(
        of({
          id: 'attachment-uploaded',
          postId: 'post-1',
          filename: 'Main.java',
          fileSize: 4,
          contentType: 'text/x-java',
          uploadedByUserId: 'user-author',
        }),
      ),
      uploadAnswerAttachment: vi.fn(),
      updatePost: vi.fn().mockReturnValue(of(mockPost)),
      deletePost: vi.fn().mockReturnValue(of(void 0)),
      updateAnswer: vi.fn().mockReturnValue(of(mockPost.answers[0])),
      deleteAnswer: vi.fn().mockReturnValue(of(void 0)),
      moderate: vi.fn().mockReturnValue(of({ action: 'CLOSE', hidden: false })),
      searchPosts: vi.fn().mockReturnValue(of({ items: [], page: 0, size: 8, total: 0 })),
      commentPost: vi.fn(),
      commentAnswer: vi.fn(),
      deleteComment: vi.fn().mockReturnValue(of(void 0)),
      updateComment: vi.fn(),
      validatePost: vi.fn().mockReturnValue(of(void 0)),
      invalidatePost: vi.fn().mockReturnValue(of(void 0)),
      validateAnswer: vi.fn().mockReturnValue(of(void 0)),
      invalidateAnswer: vi.fn().mockReturnValue(of(void 0)),
    };

    cohortChallenges = { list: vi.fn().mockReturnValue(of([])) };
    permissions = { can: vi.fn().mockReturnValue(false) };

    toastService = {
      error: vi.fn(),
      success: vi.fn(),
      info: vi.fn(),
      dismiss: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [ThreadPageComponent],
      providers: [
        CommunityStore,
        provideFakeI18n(fakeDictionary),
        provideRouter([]),
        { provide: CommunityService, useValue: communityService },
        { provide: CohortChallengesService, useValue: cohortChallenges },
        { provide: PermissionsService, useValue: permissions },
        { provide: ToastService, useValue: toastService },
        {
          provide: ActivatedRoute,
          useValue: {
            fragment: fragment$,
            queryParamMap: queryParams$,
            paramMap: of({
              get: (key: string): string | null => (key === 'postId' ? 'post-1' : null),
            }),
            snapshot: {
              paramMap: {
                get: (key: string): string | null => (key === 'postId' ? 'post-1' : null),
              },
              get queryParamMap(): ParamMap {
                return queryParams$.value;
              },
            },
            parent: {
              paramMap: of({
                get: (key: string): string | null => (key === 'cohortId' ? 'c-100' : null),
              }),
              snapshot: {
                paramMap: {
                  get: (key: string): string | null => (key === 'cohortId' ? 'c-100' : null),
                },
              },
            },
          },
        },
      ],
    }).compileComponents();

    store = TestBed.inject(CommunityStore);
    store.setMe({
      userId: 'user-author',
      cohortId: 'c-100',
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
    });

    fixture = TestBed.createComponent(ThreadPageComponent);
    component = fixture.componentInstance;
  });

  it('provides fresh, isolated coordinator instances per component instance (no singleton leakage)', () => {
    const fixture1 = TestBed.createComponent(ThreadPageComponent);
    const fixture2 = TestBed.createComponent(ThreadPageComponent);

    const comp1 = fixture1.componentInstance;
    const comp2 = fixture2.componentInstance;

    // Coordinators are scoped to each component instance
    expect(comp1.attachments).not.toBe(comp2.attachments);
    expect(comp1.reactions).not.toBe(comp2.reactions);
    expect(comp1.moderation).not.toBe(comp2.moderation);

    // Modifying state in comp1 does not affect comp2
    comp1.moderation.isEditingPost.set(true);
    expect(comp2.moderation.isEditingPost()).toBe(false);

    comp1.attachments.attachmentUploads.set([
      {
        id: 'upload-1',
        file: new File([], 'test.png'),
        status: 'queued',
        progress: 0,
        errorKey: null,
      },
    ]);
    expect(comp2.attachments.attachmentUploads()).toEqual([]);

    fixture1.destroy();
    fixture2.destroy();
  });

  it('shows a single comments counter in the post footer and no separate answers counter', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const footer = compiled.querySelector('footer.thread-actions-bar')!;
    expect(footer.querySelectorAll('app-comment-button')).toHaveLength(1);
    expect(footer.querySelector('.stat-item[aria-label="Respuestas (1)"]')).toBeNull();
    expect(footer.querySelector('generic-icon[name="scroll"]')).toBeNull();
    expect(footer.querySelector('generic-icon[name="eye"]')).not.toBeNull();
  });

  it('renders question details, tags, author, and answers count', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const title = compiled.querySelector('app-page generic-title');
    expect(title?.textContent?.trim()).toBe('¿Cómo funciona la recursión?');
    expect(document.title).toBe('¿Cómo funciona la recursión? · Comunidad');

    const author = compiled.querySelector('.author-name');
    expect(author?.textContent?.trim()).toBe('Ada Lovelace');

    const body = compiled.querySelector('.markdown-content');
    expect(body?.textContent).toContain('Tengo dudas sobre cómo definir el caso base.');

    const tags = compiled.querySelectorAll('.tags-row generic-badge');
    expect(tags.length).toBe(2);

    const answersHeading = compiled.querySelector('#answers-heading');
    expect(answersHeading?.textContent).toContain('Respuestas (1)');
  });

  it('shows the question as the page title and its author, time and status in the card', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-page generic-title')?.textContent?.trim()).toBe(
      '¿Cómo funciona la recursión?',
    );
    const metaRow = compiled.querySelector('.thread-main-card .thread-meta-row');
    expect(metaRow?.querySelector('.author-name')?.textContent?.trim()).toBe('Ada Lovelace');
    expect(metaRow?.querySelector('time')).not.toBeNull();
    expect(metaRow?.querySelector('generic-badge')).not.toBeNull();
    expect(compiled.querySelector('.thread-main-card h1')).toBeNull();
  });

  it('titles the thread with an h2: the course header owns the only h1', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelectorAll('h1, [aria-level="1"]')).toHaveLength(0);
    expect(compiled.querySelector('app-page [aria-level="2"]')?.textContent?.trim()).toBe(
      '¿Cómo funciona la recursión?',
    );
  });

  describe('thread as conversation', () => {
    const render = async (post: PostDetail = mockPost): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const follows = (first: Element | null, second: Element | null): boolean =>
      !!first &&
      !!second &&
      (first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING) !== 0;

    it('goes back to the community, keeping the feed the card was opened from', async () => {
      queryParams$.next(convertToParamMap({ foro: 'f-2', tab: 'featured', page: '2' }));
      const host = await render();

      const back = host.querySelector<HTMLAnchorElement>('app-page app-back-link a');
      expect(back?.textContent?.trim()).toBe('Comunidad');
      expect(back?.getAttribute('href')).toBe(
        '/courses/c-100/community?foro=f-2&tab=featured&page=2',
      );
    });

    it('goes back to the exact place of moderation it was opened from', async () => {
      queryParams$.next(
        convertToParamMap({ from: 'moderation', status: 'RESOLVED', page: '1', search: 'spam' }),
      );
      const host = await render();

      const back = host.querySelector<HTMLAnchorElement>('app-page app-back-link a');
      expect(back?.textContent?.trim()).toBe('community.moderation.title');
      expect(back?.getAttribute('href')).toBe(
        '/courses/c-100/community/moderation?status=RESOLVED&page=1&search=spam',
      );
    });

    it('leaves the course crumb to the course layout', () => {
      const bind = vi.spyOn(BreadcrumbService.prototype, 'bindPageCrumbs');
      TestBed.createComponent(ThreadPageComponent);
      const placements = bind.mock.calls.map(([, placement]) => placement);
      bind.mockRestore();

      // The course layout already puts the course in front of the trail.
      expect(placements).not.toContain('before');
    });

    it('ends the breadcrumb in the post title', async () => {
      await render();

      const labels = TestBed.inject(BreadcrumbService)
        .items()
        .map(item => item.label);
      expect(labels.slice(-2)).toEqual(['Comunidad', '¿Cómo funciona la recursión?']);
    });

    it('shows each answer as author and time, then the body, then its actions', async () => {
      const host = await render();
      const answer = host.querySelector('#answer-answer-1')!;
      const header = answer.querySelector('.answer-header');
      const body = answer.querySelector('.answer-body');
      const actions = answer.querySelector('.answer-actions-bar');

      expect(header?.querySelector('generic-avatar')).not.toBeNull();
      expect(header?.querySelector('time')).not.toBeNull();
      expect(follows(header, body)).toBe(true);
      expect(follows(body, actions)).toBe(true);
      expect(actions?.querySelector('app-comment-button')).not.toBeNull();
    });

    it('nests the comments of an answer below it', async () => {
      const comment: PostComment = {
        id: 'comment-1',
        postId: 'post-1',
        answerId: 'answer-1',
        authorUserId: 'user-other',
        author: { userId: 'user-other', displayName: 'Alan Turing', avatarUrl: null },
        contentText: 'Sobre tu respuesta',
        isHidden: false,
        isDeleted: false,
        createdAt: '2026-10-22T10:00:00Z',
      };
      const host = await render({
        ...mockPost,
        answers: [{ ...mockPost.answers[0], comments: [comment] }],
      });
      const answer = host.querySelector('#answer-answer-1')!;
      const nest = answer.querySelector('.comment-nest');

      expect(nest?.textContent).toContain('Sobre tu respuesta');
      expect(follows(answer.querySelector('.answer-body'), nest)).toBe(true);
    });

    describe('a link to an answer or a comment (URL fragment)', () => {
      const scrollIntoView = vi.fn();
      const comment: PostComment = {
        id: 'comment-1',
        postId: 'post-1',
        answerId: 'answer-1',
        authorUserId: 'user-other',
        author: { userId: 'user-other', displayName: 'Alan Turing', avatarUrl: null },
        contentText: 'Sobre tu respuesta',
        isHidden: false,
        isDeleted: false,
        createdAt: '2026-10-22T10:00:00Z',
      };
      const answerNumber = (n: number): PostDetail['answers'][number] => ({
        ...mockPost.answers[0],
        id: `answer-${n}`,
      });

      beforeEach(() => {
        scrollIntoView.mockClear();
        Element.prototype.scrollIntoView = scrollIntoView;
      });

      afterEach(() => {
        delete (Element.prototype as { scrollIntoView?: unknown }).scrollIntoView;
      });

      /** Lets the render that follows the load run, which is when the element can be found. */
      const settle = async (): Promise<void> => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
      };

      it('scrolls to the answer and gives it the focus', async () => {
        fragment$.next('answer-answer-1');

        const host = await render();
        await settle();

        expect(scrollIntoView).toHaveBeenCalledTimes(1);
        expect(document.activeElement).toBe(host.querySelector('#answer-answer-1'));
      });

      it('scrolls to the comment and gives it the focus', async () => {
        fragment$.next('comment-comment-1');

        const host = await render({
          ...mockPost,
          answers: [{ ...mockPost.answers[0], comments: [comment] }],
        });
        await settle();

        expect(scrollIntoView).toHaveBeenCalledTimes(1);
        expect(document.activeElement).toBe(host.querySelector('#comment-comment-1'));
      });

      it('reads the next page of answers when the one it points at is not loaded yet', async () => {
        fragment$.next('answer-answer-51');
        const firstPage = Array.from({ length: 50 }, (_, index) => answerNumber(index + 1));
        communityService.getPostThread
          .mockReturnValueOnce(of({ ...mockPost, answers: firstPage, totalAnswers: 51 }))
          .mockReturnValueOnce(
            of({ ...mockPost, answers: [answerNumber(51)], totalAnswers: 51, page: 1 }),
          );

        fixture.detectChanges();
        await settle();
        await settle();

        expect(communityService.getPostThread).toHaveBeenCalledWith('post-1', 1, 50);
        expect(document.activeElement).toBe(
          (fixture.nativeElement as HTMLElement).querySelector('#answer-answer-51'),
        );
      });

      it('leaves the thread at the top when the content is not there', async () => {
        fragment$.next('answer-answer-404');

        await render();
        await settle();

        expect(scrollIntoView).not.toHaveBeenCalled();
        expect(communityService.getPostThread).toHaveBeenCalledTimes(1);
        expect(document.activeElement?.id ?? '').not.toContain('answer-');
      });

      it('does not move anything without a fragment', async () => {
        await render();
        await settle();

        expect(scrollIntoView).not.toHaveBeenCalled();
        expect(
          (fixture.nativeElement as HTMLElement).querySelector(`.${REVEALED_CLASS}`),
        ).toBeNull();
      });

      describe('notice when the content is no longer there', () => {
        const notice = (host: HTMLElement): Element | undefined =>
          Array.from(host.querySelectorAll('[role="status"]')).find(el =>
            el.textContent?.includes('Este contenido ya no está disponible'),
          );

        it('tells the viewer the linked content is no longer available', async () => {
          fragment$.next('answer-answer-404');

          const host = await render();
          await settle();

          expect(notice(host)).toBeDefined();
        });

        it('shows no notice when the content is found', async () => {
          fragment$.next('answer-answer-1');

          const host = await render();
          await settle();

          expect(notice(host)).toBeUndefined();
          expect(host.textContent).not.toContain('Este contenido ya no está disponible');
        });

        it('takes the notice away when the link changes to content that is there', async () => {
          fragment$.next('answer-answer-404');
          const host = await render();
          await settle();

          fragment$.next('answer-answer-1');
          await settle();

          expect(notice(host)).toBeUndefined();
        });
      });

      describe('highlight of the revealed content', () => {
        beforeEach(() => {
          // Plain fake timers: the clock only moves when the test moves it.
          vi.useFakeTimers();
        });

        afterEach(() => {
          vi.useRealTimers();
        });

        /** Runs the pending renders and lets the clock move `ms` forward. */
        const advance = async (ms: number): Promise<void> => {
          await vi.advanceTimersByTimeAsync(ms);
          fixture.detectChanges();
        };

        it('highlights the answer for a moment', async () => {
          fragment$.next('answer-answer-1');

          const host = await render();
          await advance(0);
          const answer = host.querySelector('#answer-answer-1');

          expect(answer?.classList).toContain(REVEALED_CLASS);
          await advance(REVEALED_HIGHLIGHT_MS - 1);
          expect(answer?.classList).toContain(REVEALED_CLASS);
          await advance(1);
          expect(answer?.classList).not.toContain(REVEALED_CLASS);
        });

        it('highlights the comment for a moment', async () => {
          fragment$.next('comment-comment-1');

          const host = await render({
            ...mockPost,
            answers: [{ ...mockPost.answers[0], comments: [comment] }],
          });
          await advance(0);
          const target = host.querySelector('#comment-comment-1');

          expect(target?.classList).toContain(REVEALED_CLASS);
          expect(host.querySelector('#answer-answer-1')?.classList).not.toContain(REVEALED_CLASS);
          await advance(REVEALED_HIGHLIGHT_MS);
          expect(target?.classList).not.toContain(REVEALED_CLASS);
        });

        it('drops the highlight when the thread is left', async () => {
          fragment$.next('answer-answer-1');

          await render();
          await advance(0);
          const revealedId = (): string =>
            (fixture.componentInstance as unknown as { revealedId(): string }).revealedId();
          expect(revealedId()).toBe('answer-answer-1');
          fixture.destroy();

          expect(revealedId()).toBe('');
        });
      });
    });

    describe('an answer hidden by moderation', () => {
      const hiddenThread = (contentMarkdown: string | null): PostDetail => ({
        ...mockPost,
        answers: [{ ...mockPost.answers[0], isHidden: true, contentMarkdown }],
      });

      it('leaves only the notice when the viewer cannot read it: no author, votes or actions', async () => {
        const host = await render(hiddenThread(null));
        const answer = host.querySelector('#answer-answer-1')!;

        expect(answer.querySelector('app-community-hidden-content-notice')).not.toBeNull();
        expect(answer.textContent).toContain('Contenido oculto por moderación');
        expect(answer.querySelector('.answer-header')).toBeNull();
        expect(answer.querySelector('app-vote-buttons')).toBeNull();
        expect(answer.querySelector('.answer-actions-bar')).toBeNull();
        expect(answer.querySelector('app-community-report-button')).toBeNull();
        expect(answer.querySelector('app-comment-thread')).toBeNull();
      });

      it('shows the notice above the text to whoever can read it, without report or votes', async () => {
        const host = await render(hiddenThread('Texto que solo ve el equipo'));
        const answer = host.querySelector('#answer-answer-1')!;
        const notice = answer.querySelector('app-community-hidden-content-notice');
        const text = answer.querySelector('app-community-markdown');

        expect(notice).not.toBeNull();
        expect(follows(notice, text)).toBe(true);
        expect(answer.textContent).toContain('Texto que solo ve el equipo');
        expect(answer.querySelector('.answer-header')).not.toBeNull();
        expect(answer.querySelector('app-community-report-button')).toBeNull();
        expect(answer.querySelector<HTMLButtonElement>('app-vote-buttons button')?.disabled).toBe(
          true,
        );
      });

      it('does not touch an answer that is not hidden', async () => {
        const host = await render();
        const answer = host.querySelector('#answer-answer-1')!;

        expect(answer.querySelector('app-community-hidden-content-notice')).toBeNull();
        expect(answer.querySelector('.answer-header')).not.toBeNull();
      });
    });

    describe('content format', () => {
      it('draws an HTML post and answer with the safe subset: a table yes, script and style no', async () => {
        const html =
          '<table><tr><td>1</td></tr></table><script>alert(1)</script><style>p{display:none}</style><p style="color:red">x</p>';
        const host = await render({
          ...mockPost,
          contentMarkdown: html,
          contentFormat: 'HTML',
          answers: [{ ...mockPost.answers[0], contentMarkdown: html, contentFormat: 'HTML' }],
        });

        const bodies = host.querySelectorAll(
          '.thread-body app-community-markdown, #answer-answer-1 app-community-markdown',
        );
        expect(bodies.length).toBeGreaterThanOrEqual(2);
        for (const body of Array.from(bodies)) {
          expect(body.querySelector('table td')?.textContent).toBe('1');
          expect(body.querySelector('script, style, [style]')).toBeNull();
        }
      });

      it('reads a post and an answer with no format as Markdown', async () => {
        const host = await render({
          ...mockPost,
          contentMarkdown: 'Texto con **negrita** y <b>html</b>',
          contentFormat: null,
          answers: [
            { ...mockPost.answers[0], contentMarkdown: 'Otro **texto**', contentFormat: undefined },
          ],
        });

        const post = host.querySelector('.thread-body app-community-markdown')!;
        expect(post.querySelector('strong')?.textContent).toBe('negrita');
        expect(post.querySelector('b')).toBeNull();
        expect(
          host.querySelector('#answer-answer-1 app-community-markdown strong')?.textContent,
        ).toBe('texto');
      });
    });

    it('shows an empty state while nobody answered', async () => {
      const host = await render({ ...mockPost, answers: [], totalAnswers: 0 });
      const empty = host.querySelector('.answers-section generic-empty-state');

      expect(empty?.textContent).toContain('community.thread.emptyAnswers.title');
      expect(empty?.textContent).toContain('community.thread.emptyAnswers.description');
    });

    it('invites to join the conversation above the answers', async () => {
      const host = await render();
      const composer = host.querySelector('.your-answer-section');

      expect(composer?.querySelector('h2')?.textContent?.trim()).toBe('Sumate a la conversación');
      expect(composer?.querySelector('generic-markdown-editor')?.textContent).toContain(
        'Tu respuesta',
      );
      expect(follows(composer, host.querySelector('.answers-list'))).toBe(true);
    });
  });

  it('preserves long question and normal answer names in the shared author without duplicating accessible avatar names', async () => {
    const displayName = `María ${'Fernández '.repeat(30)}`.trim();
    communityService.getPostThread.mockReturnValue(
      of({ ...mockPost, author: { ...mockPost.author, displayName } }),
    );
    fixture.detectChanges();
    await fixture.whenStable();
    const host = fixture.nativeElement as HTMLElement;
    const names = Array.from(host.querySelectorAll('app-community-author generic-text')).map(name =>
      name.textContent?.trim(),
    );

    expect(names).toEqual([displayName, 'Alan Turing']);
    expect(
      host.querySelectorAll('app-community-author generic-avatar[aria-hidden="true"]'),
    ).toHaveLength(2);
  });

  it('renders the question body as Markdown and shows raw HTML as text', async () => {
    communityService.getPostThread.mockReturnValue(
      of({
        ...mockPost,
        contentMarkdown: '# Título\n\nUna **idea** clave\n\n<script>alert(1)</script>',
      }),
    );
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const body = (fixture.nativeElement as HTMLElement).querySelector('.markdown-content')!;
    expect(body.querySelector('h2')?.textContent).toBe('Título');
    expect(body.querySelector('strong')?.textContent).toBe('idea');
    expect(body.querySelector('script')).toBeNull();
    expect(body.textContent).toContain('<script>alert(1)</script>');
    expect(body.textContent).not.toContain('**');
  });

  it('disables voting on own content without a request, and keeps it on content of others', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const pills = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('app-vote-buttons'),
    );
    const [postPill, answerPill] = pills.map(pill => ({
      disabled: Array.from(pill.querySelectorAll('button')).map(b => b.disabled),
      reason: pill.querySelector('.community-vote-own')?.textContent?.trim() ?? null,
    }));

    expect(postPill.disabled).toEqual([true, true]);
    expect(postPill.reason).toBe('No podés votar tu propio contenido');
    expect(answerPill.disabled).toEqual([false, false]);
    expect(answerPill.reason).toBeNull();
    expect(communityService.votePost).not.toHaveBeenCalled();
  });

  it('shows the upload zone to the author and hides it from another viewer', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        '.post-content-col app-post-attachment-upload',
      ),
    ).toBeTruthy();

    store.setMe({
      ...store.me()!,
      userId: 'user-other',
    });
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        '.post-content-col app-post-attachment-upload',
      ),
    ).toBeNull();
  });

  it('renders attachments in answers and comments when present', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    component.answers.set([
      {
        ...mockPost.answers[0],
        id: 'answer-1',
        attachments: [
          {
            id: 'att-ans-1',
            answerId: 'answer-1',
            filename: 'doc.pdf',
            fileSize: 2048,
            contentType: 'application/pdf',
            uploadedByUserId: 'u-1',
            previewUrl: 'https://garage.example.com/doc.pdf',
          },
        ],
      },
    ]);
    fixture.detectChanges();

    const answerArticle = (fixture.nativeElement as HTMLElement).querySelector('#answer-answer-1');
    expect(answerArticle).not.toBeNull();
    const answerAttachments = answerArticle?.querySelector('app-post-attachments');
    expect(answerAttachments).not.toBeNull();
  });

  it('uploads an author-selected Java file and appends the confirmed attachment to the thread', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const file = new File(['code'], 'Main.java');
    component.onAttachmentFilesSelected([file]);
    component.onUploadAttachments();

    expect(communityService.uploadAttachment).toHaveBeenCalledWith(
      'post-1',
      file,
      { filename: 'Main.java', contentType: 'text/x-java', size: 4 },
      expect.any(Function),
    );
    expect(component.post()?.attachments.some(item => item.id === 'attachment-uploaded')).toBe(
      true,
    );
    expect(component.attachmentUploads()).toEqual([]);
  });

  it('shows attachments from the preview URLs of the detail without signing one per image', async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(communityService.getAttachmentDownloadUrl).not.toHaveBeenCalled();
    const img = (fixture.nativeElement as HTMLElement).querySelector('app-post-attachments img');
    expect(img?.getAttribute('src')).toBe('https://garage.example.com/diagram.png?signed=preview');
  });

  it('signs a preview for an uploaded text file, which the upload answer does not carry', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    component.onAttachmentFilesSelected([new File(['code'], 'Main.java')]);
    component.onUploadAttachments();

    expect(communityService.getAttachmentDownloadUrl).toHaveBeenCalledWith('attachment-uploaded');
    const uploaded = component.post()?.attachments.find(item => item.id === 'attachment-uploaded');
    expect(uploaded?.previewUrl).toBe('https://garage.example.com/file?signed=true');
  });

  it('keeps a failed thread upload retryable and does not add it before confirmation', async () => {
    communityService.uploadAttachment
      .mockReturnValueOnce(throwError(() => new Error('Garage unavailable')))
      .mockReturnValueOnce(
        of({
          id: 'attachment-retried',
          postId: 'post-1',
          filename: 'Main.java',
          fileSize: 4,
          contentType: 'text/x-java',
          uploadedByUserId: 'user-author',
        }),
      );
    fixture.detectChanges();
    await fixture.whenStable();
    component.onAttachmentFilesSelected([new File(['code'], 'Main.java')]);
    component.onUploadAttachments();

    expect(component.attachmentUploads()[0]?.status).toBe('failed');
    expect(component.post()?.attachments.some(item => item.id === 'attachment-retried')).toBe(
      false,
    );

    const id = component.attachmentUploads()[0].id;
    component.onRetryAttachmentUpload(id);

    expect(communityService.uploadAttachment).toHaveBeenCalledTimes(2);
    expect(component.attachmentUploads()).toEqual([]);
    expect(component.post()?.attachments.some(item => item.id === 'attachment-retried')).toBe(true);
  });

  it('disables attachment uploads and replies when the post is HIDDEN', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.canUploadAttachments()).toBe(true);
    component.post.update(p => (p ? { ...p, status: 'HIDDEN' } : p));
    expect(component.canUploadAttachments()).toBe(false);
    expect(component.canReply()).toBe(false);
    expect(component.statusBadgeTone('HIDDEN')).toBe('danger');
  });

  describe('displayed status with an accepted answer', () => {
    const setAccepted = (accepted: boolean): void => {
      component.answers.update(list => list.map(a => ({ ...a, isAccepted: accepted })));
    };
    const badgeText = (): string =>
      (fixture.nativeElement as HTMLElement).querySelector('.badges-row generic-badge')
        ?.textContent ?? '';

    it('shows SOLVED for an OPEN post with an accepted answer', async () => {
      fixture.detectChanges();
      await fixture.whenStable();

      setAccepted(true);
      fixture.detectChanges();

      expect(component.displayStatus()).toBe('SOLVED');
      expect(badgeText()).toContain('Resuelta');
    });

    it('keeps OPEN when no answer is accepted', async () => {
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.displayStatus()).toBe('OPEN');
      expect(badgeText()).toContain('Abierta');
    });

    it.each(['CLOSED', 'LOCKED', 'DUPLICATE', 'HIDDEN'] as const)(
      'keeps %s even with an accepted answer',
      async status => {
        fixture.detectChanges();
        await fixture.whenStable();

        component.post.update(p => (p ? { ...p, status } : p));
        setAccepted(true);

        expect(component.displayStatus()).toBe(status);
      },
    );

    it('goes back to OPEN when the answer is unaccepted locally', async () => {
      fixture.detectChanges();
      await fixture.whenStable();

      setAccepted(true);
      expect(component.displayStatus()).toBe('SOLVED');
      setAccepted(false);
      fixture.detectChanges();

      expect(component.displayStatus()).toBe('OPEN');
      expect(badgeText()).toContain('Abierta');
    });
  });

  it('ignores retrying non-retryable failed uploads in thread', async () => {
    communityService.uploadAttachment.mockReturnValueOnce(throwError(() => ({ status: 409 })));
    fixture.detectChanges();
    await fixture.whenStable();
    component.onAttachmentFilesSelected([new File(['code'], 'Main.java')]);
    component.onUploadAttachments();

    expect(component.attachmentUploads()[0]?.status).toBe('failed');
    expect(component.attachmentUploads()[0]?.retryable).toBe(false);

    const id = component.attachmentUploads()[0].id;
    component.onRetryAttachmentUpload(id);
    expect(communityService.uploadAttachment).toHaveBeenCalledTimes(1);
  });

  it('displays answers list with teacher validated badge', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const answerCard = compiled.querySelector('.answer-card');
    expect(answerCard).not.toBeNull();
    expect(answerCard?.textContent).toContain('Alan Turing');
    expect(answerCard?.textContent).toContain('Validada por el docente');
  });

  it('allows post author to toggle answer acceptance', async () => {
    const updatedPost = {
      ...mockPost,
      status: 'SOLVED' as const,
      answers: [
        {
          ...mockPost.answers[0],
          isAccepted: true,
        },
      ],
    };
    communityService.acceptAnswer.mockReturnValue(of(updatedPost));

    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const acceptBtn = compiled.querySelector<HTMLButtonElement>('.actions-right button');
    expect(acceptBtn).not.toBeNull();

    acceptBtn!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(communityService.acceptAnswer).toHaveBeenCalledWith('answer-1');
    expect(component.post()?.status).toBe('SOLVED');
    expect(component.answers()[0].isAccepted).toBe(true);
  });

  it('guards against double-click while accepting an answer', async () => {
    communityService.acceptAnswer.mockReturnValue(of(mockPost));

    fixture.detectChanges();
    await fixture.whenStable();

    component.isAcceptingAnswer.set(true);
    component.onToggleAccept(mockPost.answers[0]);

    expect(communityService.acceptAnswer).not.toHaveBeenCalled();
  });

  it('shows translated error toast when acceptAnswer fails', async () => {
    communityService.acceptAnswer.mockReturnValue(throwError(() => new Error('Server error')));

    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    const acceptBtn = compiled.querySelector<HTMLButtonElement>('.actions-right button');
    acceptBtn!.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(toastService.error).toHaveBeenCalledWith('No se pudo actualizar la solución.');
  });

  it('submits a new answer, appends to list, clears input, and updates totalAnswers', async () => {
    const createdAnswer: ThreadAnswer = {
      id: 'answer-new',
      postId: 'post-1',
      authorUserId: 'user-author',
      author: {
        userId: 'user-author',
        displayName: 'Ada Lovelace',
        avatarUrl: null,
      },
      contentMarkdown: '¡Gracias a todos por las respuestas!',
      score: 0,
      upvotesCount: 0,
      downvotesCount: 0,
      myVote: 0,
      isAccepted: false,
      isTeacherValidated: false,
      isHidden: false,
      isDeleted: false,
      createdAt: '2026-10-19T12:00:00Z',
      updatedAt: '2026-10-19T12:00:00Z',
    };
    communityService.createAnswer.mockReturnValue(of(createdAnswer));

    fixture.detectChanges();
    await fixture.whenStable();

    component.answerText.set('¡Gracias a todos por las respuestas!');
    component.onSubmitAnswer();

    expect(communityService.createAnswer).toHaveBeenCalledWith(
      'post-1',
      '¡Gracias a todos por las respuestas!',
      'MARKDOWN',
    );
    expect(component.answers().length).toBe(2);
    expect(component.answerText()).toBe('');
    expect(component.post()?.totalAnswers).toBe(2);
  });

  it('shows translated error toast when submitAnswer fails', async () => {
    communityService.createAnswer.mockReturnValue(throwError(() => new Error('Server failure')));

    fixture.detectChanges();
    await fixture.whenStable();

    component.answerText.set('Una respuesta cualquiera');
    component.onSubmitAnswer();

    expect(toastService.error).toHaveBeenCalledWith('No se pudo publicar la respuesta.');
    expect(component.isSubmitting()).toBe(false);
  });

  describe('attachments of a new answer', () => {
    const queueFiles = (...names: string[]): void =>
      component.answerAttachmentUploads.set(
        names.map(name => ({
          id: name,
          file: new File(['content'], name),
          progress: 0,
          status: 'queued',
          errorKey: null,
        })),
      );

    const submit = async (): Promise<void> => {
      communityService.createAnswer.mockReturnValue(
        of({ ...mockPost.answers[0], id: 'answer-new' }),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      component.answerText.set('Una respuesta cualquiera');
      component.onSubmitAnswer();
    };

    const uploaded = (filename: string): object => ({
      id: `attachment-${filename}`,
      filename,
      fileSize: 7,
      contentType: 'application/pdf',
      uploadedByUserId: 'user-author',
    });

    it('names every failed file in one toast and keeps the uploaded ones', async () => {
      queueFiles('a.pdf', 'b.pdf', 'c.pdf');
      communityService.uploadAnswerAttachment
        .mockReturnValueOnce(throwError(() => new Error('Upload failed')))
        .mockReturnValueOnce(of(uploaded('b.pdf')))
        .mockReturnValueOnce(throwError(() => new Error('Upload failed')));

      await submit();

      expect(
        component
          .answers()
          .at(-1)
          ?.attachments?.map(item => item.filename),
      ).toContain('b.pdf');
      expect(toastService.error).toHaveBeenCalledTimes(1);
      expect(toastService.error).toHaveBeenCalledWith(
        'Publicamos tu respuesta, pero no pudimos subir: a.pdf, c.pdf.',
      );
    });

    it('raises no toast when every file uploads', async () => {
      queueFiles('a.pdf');
      communityService.uploadAnswerAttachment.mockReturnValueOnce(of(uploaded('a.pdf')));

      await submit();

      expect(toastService.error).not.toHaveBeenCalled();
    });
  });

  it('validates that empty answer text cannot be submitted', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    component.answerText.set('   ');
    component.onSubmitAnswer();

    expect(communityService.createAnswer).not.toHaveBeenCalled();
    expect(component.answerError()).toBe('community.thread.answerRequired');
  });

  it('optimistically updates post score and vote, and confirms on server response', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    communityService.votePost.mockReturnValue(
      of({ score: 11, upvotesCount: 13, downvotesCount: 2, myVote: 1 }),
    );

    component.onVotePost(1);

    expect(component.post()?.score).toBe(11);
    expect(component.post()?.myVote).toBe(1);
    expect(communityService.votePost).toHaveBeenCalledWith('post-1', 1);
  });

  it('disables vote capability when user lacks canVote permission', async () => {
    store.setMe({
      ...store.me()!,
      permissions: {
        ...store.me()!.permissions,
        canVote: false,
      },
    });

    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.canVote()).toBe(false);

    component.onVotePost(1);
    expect(communityService.votePost).not.toHaveBeenCalled();
  });

  it('rolls back post vote and score on failure and shows error toast', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const apiError = new ApiError(
      {
        type: 'https://tpi.utn.frc/errors/self-vote',
        title: 'Self vote',
        status: 422,
        detail: 'Cannot vote own post',
        instance: '/api/community/posts/post-1/vote',
        requestId: 'req-1',
      },
      null,
    );
    communityService.votePost.mockReturnValue(throwError(() => apiError));

    component.onVotePost(1);

    expect(component.post()?.score).toBe(10);
    expect(component.post()?.myVote).toBe(0);
    expect(toastService.error).toHaveBeenCalledWith('No podés votar tu propio contenido.');
  });

  it('optimistically updates answer vote and rolls back on failure', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    communityService.voteAnswer.mockReturnValue(throwError(() => new Error('Vote network error')));

    component.onVoteAnswer('answer-1', 1);

    expect(component.answers()[0].score).toBe(5);
    expect(component.answers()[0].myVote).toBe(0);
    expect(toastService.error).toHaveBeenCalledWith('No se pudo registrar tu voto.');
  });

  it('paginates additional answers when hasMoreAnswers is true', async () => {
    const postWithMore: PostDetail = {
      ...mockPost,
      totalAnswers: 55,
      answers: [mockPost.answers[0]],
    };
    communityService.getPostThread.mockReturnValue(of(postWithMore));

    fixture = TestBed.createComponent(ThreadPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.hasMoreAnswers()).toBe(true);

    const pageTwoAnswer: ThreadAnswer = {
      ...mockPost.answers[0],
      id: 'answer-2',
      contentMarkdown: 'Segunda respuesta',
    };
    const nextPagePost: PostDetail = {
      ...postWithMore,
      page: 1,
      answers: [pageTwoAnswer],
    };
    communityService.getPostThread.mockReturnValue(of(nextPagePost));

    component.onLoadMoreAnswers();

    expect(communityService.getPostThread).toHaveBeenCalledWith('post-1', 0, 50);
    expect(component.answers().length).toBe(2);
    expect(component.isLoadingMore()).toBe(false);
  });

  it('handles attachment download request and creates download link', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    const downloadSpy = vi
      .spyOn(component.attachments, 'triggerBrowserDownload')
      .mockImplementation(() => undefined);

    component.onDownloadAttachment(mockPost.attachments[0]);

    expect(communityService.getAttachmentDownloadUrl).toHaveBeenCalledWith('att-1');
    expect(downloadSpy).toHaveBeenCalledWith(
      'https://garage.example.com/file?signed=true',
      'manual.pdf',
    );
  });

  it('shows error toast when attachment download fails', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    communityService.getAttachmentDownloadUrl.mockReturnValue(
      throwError(() => new Error('Forbidden')),
    );

    component.onDownloadAttachment(mockPost.attachments[0]);

    expect(toastService.error).toHaveBeenCalledWith('No se pudo obtener el enlace de descarga.');
  });

  it('handles attachment deletion, updates post state and announces success toast', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.post()?.attachments.length).toBe(2);

    component.onDeleteAttachment(mockPost.attachments[0]);

    expect(communityService.deleteAttachment).toHaveBeenCalledWith('att-1');
    expect(component.post()?.attachments.length).toBe(1);
    expect(component.post()?.attachments[0].id).toBe('att-2');
    expect(toastService.success).toHaveBeenCalledWith('Archivo adjunto eliminado correctamente.');
  });

  it('shows error toast when attachment deletion fails', async () => {
    fixture.detectChanges();
    await fixture.whenStable();

    communityService.deleteAttachment.mockReturnValue(throwError(() => new Error('Server error')));

    component.onDeleteAttachment(mockPost.attachments[0]);

    expect(toastService.error).toHaveBeenCalledWith('No se pudo eliminar el archivo adjunto.');
  });

  it('renders locked callout and hides answer form when post is LOCKED', async () => {
    const lockedPost = { ...mockPost, status: 'LOCKED' as const };
    communityService.getPostThread.mockReturnValue(of(lockedPost));

    fixture = TestBed.createComponent(ThreadPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Esta publicación está cerrada.');
    expect(compiled.querySelector('.your-answer-section')).toBeNull();
  });

  it('renders danger callout when thread loading fails and allows retry', async () => {
    communityService.getPostThread.mockReturnValue(throwError(() => new Error('Network error')));

    fixture = TestBed.createComponent(ThreadPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('generic-callout[tone="danger"]')).not.toBeNull();

    // Now restore mock and click retry
    communityService.getPostThread.mockReturnValue(of(mockPost));
    component.loadThread();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.post()).toEqual(mockPost);
    expect(compiled.querySelector('app-page generic-title')).not.toBeNull();
  });

  describe('ERR-215: explains why the thread could not be loaded', () => {
    const failWith = (status: number): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: '',
          status,
          detail: 'raw backend text',
          instance: '/api/community/posts/post-1',
          requestId: 'req-1',
        },
        null,
      );

    const calloutText = async (error: unknown): Promise<string> => {
      communityService.getPostThread.mockReturnValue(throwError(() => error));
      fixture = TestBed.createComponent(ThreadPageComponent);
      fixture.detectChanges();
      await fixture.whenStable();
      return (fixture.nativeElement as HTMLElement).querySelector('generic-callout')!.textContent;
    };

    it('says the thread was not found on a 404, not the generic text', async () => {
      const text = await calloutText(failWith(404));
      expect(text).toContain('No encontramos este hilo');
      expect(text).not.toContain('No se pudo cargar');
    });

    it('says the reader has no access on a 403', async () => {
      expect(await calloutText(failWith(403))).toContain('No tenés acceso a este hilo');
    });

    it('keeps the generic text when the cause is unknown', async () => {
      expect(await calloutText(new Error('Network error'))).toContain('No se pudo cargar');
    });
  });

  describe('when the cohort failed to load', () => {
    const openThread = async (): Promise<HTMLElement> => {
      store.setError('community.errorState');
      fixture.detectChanges();
      await fixture.whenStable();
      return fixture.nativeElement as HTMLElement;
    };

    const retryButton = (root: HTMLElement): HTMLButtonElement =>
      [...root.querySelectorAll<HTMLButtonElement>('.thread-cohort-error button')].find(
        button => button.textContent.trim() === 'Reintentar',
      )!;

    it('warns when the cohort failed to load', async () => {
      const root = await openThread();

      const notice = root.querySelector('.thread-cohort-error generic-callout');
      expect(notice?.textContent).toContain('No se pudo cargar');
      expect(root.querySelector('.thread-main-card')).not.toBeNull();
    });

    it('shows no notice when the cohort loaded', async () => {
      fixture.detectChanges();
      await fixture.whenStable();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('.thread-cohort-error')).toBeNull();
    });

    it('retries the cohort without reloading the thread', async () => {
      const retry = vi
        .spyOn(TestBed.inject(CommunityCohortLoader), 'retry')
        .mockImplementation(() => undefined);
      const root = await openThread();
      communityService.getPostThread.mockClear();

      retryButton(root).click();

      expect(retry).toHaveBeenCalledWith('c-100', null);
      expect(communityService.getPostThread).not.toHaveBeenCalled();
    });

    it('moves focus to the post when retrying', async () => {
      vi.spyOn(TestBed.inject(CommunityCohortLoader), 'retry').mockImplementation(() =>
        store.setError(null),
      );
      const root = await openThread();

      retryButton(root).click();
      await fixture.whenStable();

      expect(document.activeElement).toBe(root.querySelector('.thread-main-card'));
    });
  });

  describe('HU-C2.6-T3: permissions and actions menu', () => {
    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    });

    it('allows author to edit and delete their own open post', () => {
      expect(component.canEditPost(mockPost)).toBe(true);
      expect(component.canDeletePost(mockPost)).toBe(true);

      const items = component.getPostMenuItems(mockPost);
      expect(items.map(i => i.id)).toEqual(['edit', 'delete']);
    });

    it('forbids author to edit post when LOCKED but allows delete', () => {
      const lockedPost = { ...mockPost, status: 'LOCKED' as const };
      expect(component.canEditPost(lockedPost)).toBe(false);
      expect(component.canDeletePost(lockedPost)).toBe(true);
    });

    it('forbids all edits and deletes when post isDeleted or community is readOnly', () => {
      const deletedPost = { ...mockPost, isDeleted: true };
      expect(component.canEditPost(deletedPost)).toBe(false);
      expect(component.canDeletePost(deletedPost)).toBe(false);

      store.setCommunity({
        id: 'comm-1',
        cohortId: 'c-100',
        courseBaseId: 'base-1',
        name: 'Prog IV',
        status: 'READ_ONLY',
        createdAt: '2026-10-19T00:00:00Z',
        archivedAt: '2026-10-20T00:00:00Z',
      });
      expect(component.canEditPost(mockPost)).toBe(false);
      expect(component.canDeletePost(mockPost)).toBe(false);
    });

    it('is read only when the forum of the post is archived, even in an active community', () => {
      const archivedForum: Forum = {
        id: 'f-1',
        cohortId: 'c-100',
        title: 'Foro viejo',
        description: null,
        displayOrder: 1,
        isOfficial: false,
        isArchived: true,
        createdByUserId: 'u-1',
        createdAt: '2026-10-19T00:00:00Z',
      };
      store.setForums([archivedForum]);

      expect(component.forumArchived()).toBe(true);
      expect(component.isReadOnly()).toBe(true);
      expect(component.canEditPost(mockPost)).toBe(false);
      expect(component.canDeletePost(mockPost)).toBe(false);
      expect(component.canReply()).toBe(false);
      expect(component.canVote()).toBe(false);
      expect(component.canCommentPost()).toBe(false);
      expect(component.canUploadAttachments()).toBe(false);
    });

    it('allows staff to edit and delete third-party posts', () => {
      store.setMe({
        userId: 'prof-1',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: true,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      expect(component.canEditPost(mockPost)).toBe(true);
      expect(component.canDeletePost(mockPost)).toBe(true);
    });

    it('allows student moderator to edit tags and title of third-party post but not delete', () => {
      store.setMe({
        userId: 'student-mod',
        cohortId: 'c-100',
        cohortRole: 'STUDENT',
        isCohortModerator: true,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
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
      });

      expect(component.canEditPost(mockPost)).toBe(true);
      expect(component.canDeletePost(mockPost)).toBe(false);
      expect(component.getPostMenuItems(mockPost).map(i => i.id)).toEqual(['edit']);
    });

    it('manages answer permissions according to author and staff roles', () => {
      const answer = mockPost.answers[0]; // author is 'user-other'
      // Current user is 'user-author'
      expect(component.canEditAnswer(answer)).toBe(false);
      expect(component.canDeleteAnswer(answer)).toBe(false);

      // Now set current user to answer author
      store.setMe({
        userId: answer.authorUserId,
        cohortId: 'c-100',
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
      });
      expect(component.canEditAnswer(answer)).toBe(true);
      expect(component.canDeleteAnswer(answer)).toBe(true);
    });
  });

  describe('editing the post from the thread menu', () => {
    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    });

    it('lets the person leave right away when nothing is typed', () => {
      expect(component.canLeave()).toBe(true);
    });

    it('asks before leaving with an answer draft, and stays when the person goes back', async () => {
      component.answerText.set('Mi respuesta a medio escribir');

      const decision = component.canLeave();
      expect(decision).toBeInstanceOf(Promise);
      expect(component.confirmLeave()).toBe(true);

      component.resolveLeave(false);
      await expect(decision).resolves.toBe(false);
      expect(component.confirmLeave()).toBe(false);
      expect(component.answerText()).toBe('Mi respuesta a medio escribir');
    });

    it('asks before leaving with an answer draft, and leaves once confirmed', async () => {
      component.answerText.set('Mi respuesta a medio escribir');

      const decision = component.canLeave();
      component.resolveLeave(true);

      await expect(decision).resolves.toBe(true);
    });

    it('navigates to the unified editor route when Edit is selected', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.onPostMenuSelect({ id: 'edit', label: 'Editar' });

      expect(navigate).toHaveBeenCalledWith([
        '/courses',
        'c-100',
        'community',
        'posts',
        'post-1',
        'edit',
      ]);
    });

    it('does not open an inline post form any more', async () => {
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.onPostMenuSelect({ id: 'edit', label: 'Editar' });
      fixture.detectChanges();
      await fixture.whenStable();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('#edit-post-title-input')).toBeNull();
      expect(host.querySelector('.post-content-col .inline-edit-form')).toBeNull();
      expect(host.querySelector('app-page generic-title')).not.toBeNull();
    });
  });

  describe('#2294: answer editors', () => {
    /** The kit editor inside the element that matches `selector`. */
    const editorIn = (selector: string): GenericMarkdownEditor =>
      fixture.debugElement
        .query(By.css(selector))
        .query(By.directive(GenericMarkdownEditor))
        .injector.get(GenericMarkdownEditor);

    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    });

    it('writes a new answer as Markdown in the kit editor and sends it', () => {
      const composer = editorIn('.your-answer-section');
      expect(composer.variant()).toBe('tabs');
      expect(composer.label()).toBe('Tu respuesta');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          '.your-answer-section generic-textarea',
        ),
      ).toBeNull();
      communityService.createAnswer.mockReturnValue(
        of({ ...mockPost.answers[0], id: 'answer-new', contentMarkdown: 'Uso **signals**' }),
      );

      composer.value.set('Uso **signals** y `List<String>`');
      fixture.detectChanges();
      component.onSubmitAnswer();
      fixture.detectChanges();

      expect(communityService.createAnswer).toHaveBeenCalledWith(
        'post-1',
        'Uso **signals** y `List<String>`',
        'MARKDOWN',
      );
      expect(composer.value()).toBe('');
    });

    /** The buttons of the Markdown / HTML selector inside the element that matches `selector`. */
    const formatButtons = (selector: string): HTMLButtonElement[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          `${selector} app-community-content-editor generic-segmented button`,
        ),
      );

    it('sends a new answer in the format chosen in the selector, and goes back to Markdown after', () => {
      const composer = editorIn('.your-answer-section');
      communityService.createAnswer.mockReturnValue(
        of({
          ...mockPost.answers[0],
          id: 'answer-new',
          contentMarkdown: '<table><tr><td>1</td></tr></table>',
        }),
      );

      formatButtons('.your-answer-section')[1].click();
      composer.value.set('<table><tr><td>1</td></tr></table>');
      fixture.detectChanges();
      expect(component.answerFormat()).toBe('HTML');
      component.onSubmitAnswer();
      fixture.detectChanges();

      expect(communityService.createAnswer).toHaveBeenCalledWith(
        'post-1',
        '<table><tr><td>1</td></tr></table>',
        'HTML',
      );
      // The answer is added with the format that was sent, even if the response does not echo it
      expect(component.answers().at(-1)?.contentFormat).toBe('HTML');
      expect(component.answerFormat()).toBe('MARKDOWN');
    });

    it('previews a new HTML answer as HTML', () => {
      const composer = editorIn('.your-answer-section');
      formatButtons('.your-answer-section')[1].click();
      composer.value.set('<table><tr><td>1</td></tr></table><script>alert(1)</script>');
      composer.mode.set('preview');
      fixture.detectChanges();

      const preview = fixture.debugElement
        .query(By.css('.your-answer-section'))
        .query(By.directive(CommunityMarkdownComponent));
      const element = preview.nativeElement as HTMLElement;
      expect(preview.injector.get(CommunityMarkdownComponent).format()).toBe('html');
      expect(element.querySelector('table td')?.textContent).toBe('1');
      expect(element.querySelector('script')).toBeNull();
    });

    it('edits an HTML answer in HTML and sends the format with the body', () => {
      const answer = {
        ...mockPost.answers[0],
        contentMarkdown: '<p>hola</p>',
        contentFormat: 'HTML' as const,
      };
      communityService.updateAnswer.mockReturnValue(
        of({ ...answer, contentMarkdown: '<p>chau</p>' }),
      );
      component.startEditAnswer(answer);
      fixture.detectChanges();

      expect(component.editAnswerFormat()).toBe('HTML');
      expect(formatButtons('.inline-edit-form')[1].getAttribute('aria-pressed')).toBe('true');

      editorIn('.inline-edit-form').value.set('<p>chau</p>');
      component.editAnswerReason.set('Corrección');
      component.submitEditAnswer();

      expect(communityService.updateAnswer).toHaveBeenCalledWith('answer-1', {
        contentMarkdown: '<p>chau</p>',
        contentFormat: 'HTML',
        reason: 'Corrección',
      });
    });

    it('previews a new answer through app-community-markdown at the level of a published answer', () => {
      const composer = editorIn('.your-answer-section');
      composer.value.set('# Pasos\n\nUso `List<String>`');
      composer.mode.set('preview');
      fixture.detectChanges();

      const preview = fixture.debugElement
        .query(By.css('.your-answer-section'))
        .query(By.directive(CommunityMarkdownComponent));
      const markdown = preview.injector.get(CommunityMarkdownComponent);
      expect(markdown.source()).toBe('# Pasos\n\nUso `List<String>`');
      expect(markdown.topHeadingLevel()).toBe(3);
      expect((preview.nativeElement as HTMLElement).querySelector('h3')?.textContent).toBe('Pasos');
    });

    it('treats a draft typed in the editor as unsaved when leaving the thread', () => {
      editorIn('.your-answer-section').value.set('Mi respuesta a medio escribir');

      expect(component.canLeave()).toBeInstanceOf(Promise);
    });

    it('loads an existing answer into the tabs editor with its limit, and keeps the reason as plain text', () => {
      const answer = mockPost.answers[0];
      component.startEditAnswer(answer);
      fixture.detectChanges();

      const editor = editorIn('.inline-edit-form');
      expect(editor.variant()).toBe('tabs');
      expect(editor.value()).toBe(answer.contentMarkdown);
      expect(editor.maxLength()).toBe(30000);
      expect(editor.showCount()).toBe(true);
      expect(editor.required()).toBe(true);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.inline-edit-form generic-textarea'),
      ).not.toBeNull();
    });

    it('previews an answer being edited through app-community-markdown', () => {
      const answer = mockPost.answers[0];
      component.startEditAnswer(answer);
      fixture.detectChanges();

      editorIn('.inline-edit-form').mode.set('preview');
      fixture.detectChanges();

      const preview = fixture.debugElement
        .query(By.css('.inline-edit-form'))
        .query(By.directive(CommunityMarkdownComponent));
      const markdown = preview.injector.get(CommunityMarkdownComponent);
      expect(markdown.source()).toBe(answer.contentMarkdown);
      expect(markdown.topHeadingLevel()).toBe(3);
    });

    it('sends the Markdown the edit editor emits', () => {
      const answer = mockPost.answers[0];
      communityService.updateAnswer.mockReturnValue(
        of({ ...answer, contentMarkdown: 'Respuesta **editada**' }),
      );
      component.startEditAnswer(answer);
      fixture.detectChanges();

      editorIn('.inline-edit-form').value.set('Respuesta **editada**');
      component.editAnswerReason.set('Corrección de formato');
      component.submitEditAnswer();

      expect(communityService.updateAnswer).toHaveBeenCalledWith('answer-1', {
        contentMarkdown: 'Respuesta **editada**',
        contentFormat: 'MARKDOWN',
        reason: 'Corrección de formato',
      });
    });

    it('moves the focus to the edit editor when editing starts', () => {
      const focus = vi.spyOn(GenericMarkdownEditor.prototype, 'focus');
      component.startEditAnswer(mockPost.answers[0]);
      fixture.detectChanges();
      TestBed.tick();

      expect(focus).toHaveBeenCalled();
      focus.mockRestore();
    });
  });

  describe('HU-C2.6-T3: answer inline editing', () => {
    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    });

    it('starts, validates and submits answer inline editing', () => {
      const answer = mockPost.answers[0];
      component.startEditAnswer(answer);
      expect(component.editingAnswerId()).toBe('answer-1');
      expect(component.editAnswerContent()).toBe(answer.contentMarkdown);

      // Validate empty content and missing reason (since answer is third-party)
      component.editAnswerContent.set('');
      component.editAnswerReason.set('');
      component.submitEditAnswer();
      expect(component.editAnswerSubmitted()).toBe(true);
      expect(component.editAnswerIssues().content).toBe(
        'community.thread.edit.errors.contentRequired',
      );
      expect(component.editAnswerIssues().reason).toBe(
        'community.thread.edit.errors.reasonRequired',
      );
      expect(communityService.updateAnswer).not.toHaveBeenCalled();

      // Fix content and set reason, then submit
      const updatedAnswer: ThreadAnswer = {
        ...answer,
        contentMarkdown: 'Respuesta editada y clara',
      };
      communityService.updateAnswer.mockReturnValue(of(updatedAnswer));
      component.editAnswerContent.set('Respuesta editada y clara');
      component.editAnswerReason.set('Corrección de estilo y claridad');

      component.submitEditAnswer();

      expect(communityService.updateAnswer).toHaveBeenCalledWith('answer-1', {
        contentMarkdown: 'Respuesta editada y clara',
        contentFormat: 'MARKDOWN',
        reason: 'Corrección de estilo y claridad',
      });
      expect(component.editingAnswerId()).toBeNull();
      expect(toastService.success).toHaveBeenCalledWith('Respuesta actualizada correctamente.');
    });

    it('submits answer edit without reason when current user is answer author', () => {
      const answer = mockPost.answers[0];
      store.setMe({
        ...store.me()!,
        userId: answer.authorUserId,
      });

      const updatedAnswer: ThreadAnswer = {
        ...answer,
        contentMarkdown: 'Mi propia respuesta editada',
      };
      communityService.updateAnswer.mockReturnValue(of(updatedAnswer));

      component.startEditAnswer(answer);
      expect(component.isAnswerReasonRequired()).toBe(false);

      component.editAnswerContent.set('Mi propia respuesta editada');
      component.submitEditAnswer();

      expect(communityService.updateAnswer).toHaveBeenCalledWith('answer-1', {
        contentMarkdown: 'Mi propia respuesta editada',
        contentFormat: 'MARKDOWN',
      });
      expect(component.editingAnswerId()).toBeNull();
      expect(toastService.success).toHaveBeenCalledWith('Respuesta actualizada correctamente.');
    });

    it('handles server errors when editing answer', () => {
      communityService.updateAnswer.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://api.example.com/errors/access-denied',
                title: 'Forbidden',
                status: 403,
                detail: 'Not allowed',
                instance: '/answers/answer-1',
                requestId: 'req-access-denied',
              },
              'access-denied',
            ),
        ),
      );

      const answer = mockPost.answers[0];
      component.startEditAnswer(answer);
      component.editAnswerContent.set('Contenido válido y suficiente');
      component.editAnswerReason.set('Motivo para editar respuesta ajena');
      component.submitEditAnswer();

      expect(component.isUpdatingAnswer()).toBe(false);
      expect(toastService.error).toHaveBeenCalledWith(
        'No tenés permisos para realizar esta acción.',
      );
    });

    it('handles 422 validation server error when editing answer', () => {
      communityService.updateAnswer.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://api.example.com/errors/validation',
                title: 'Validation Failed',
                status: 422,
                detail: 'Invalid content format',
                instance: '/answers/answer-1',
                requestId: 'req-val-ans-1',
              },
              'validation',
            ),
        ),
      );

      const answer = mockPost.answers[0];
      component.startEditAnswer(answer);
      component.editAnswerContent.set('Contenido válido y suficiente');
      component.editAnswerReason.set('Motivo válido');
      component.submitEditAnswer();

      expect(component.isUpdatingAnswer()).toBe(false);
      expect(toastService.error).toHaveBeenCalledWith('Revisá los datos ingresados en la edición.');
    });
  });

  describe('HU-C2.6-T3: in-page delete confirmation', () => {
    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    });

    it('opens confirm modal for post and, on confirm, goes back to the feed of its forum', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      component.requestDeletePost(mockPost);
      expect(component.isDeleteConfirmOpen()).toBe(true);
      expect(component.deleteTarget()).toEqual({ type: 'post', id: 'post-1' });

      component.confirmDelete();

      expect(communityService.deletePost).toHaveBeenCalledWith('post-1');
      expect(component.isDeleteConfirmOpen()).toBe(false);
      expect(toastService.success).toHaveBeenCalledWith('Publicación eliminada correctamente.');
      expect(navigate).toHaveBeenCalledWith(['/courses', 'c-100', 'community'], {
        queryParams: { foro: 'f-1' },
      });
    });

    it('cancels delete modal without calling service', () => {
      component.requestDeletePost(mockPost);
      component.cancelDelete();

      expect(component.isDeleteConfirmOpen()).toBe(false);
      expect(component.deleteTarget()).toBeNull();
      expect(communityService.deletePost).not.toHaveBeenCalled();
    });

    it('opens confirm modal for answer and deletes on confirm, staying on the thread', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
      const answer = mockPost.answers[0];
      component.requestDeleteAnswer(answer);
      expect(component.isDeleteConfirmOpen()).toBe(true);
      expect(component.deleteTarget()).toEqual({ type: 'answer', id: 'answer-1' });

      component.confirmDelete();

      expect(communityService.deleteAnswer).toHaveBeenCalledWith('answer-1');
      expect(component.isDeleteConfirmOpen()).toBe(false);
      expect(component.answers()).toHaveLength(0);
      expect(component.visibleAnswers()).toHaveLength(0);
      expect(component.post()?.totalAnswers).toBe(0);
      expect(component.post()?.answersCount).toBe(0);
      expect(component.conversationSize()).toBe(0);
      expect(toastService.success).toHaveBeenCalledWith('Respuesta eliminada correctamente.');
      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('notes of the course @agente', () => {
    const note = (extra: Partial<AgentNote>): AgentNote => ({
      id: 'note-1',
      triggerType: 'POST',
      triggerId: 'post-1',
      status: 'READY',
      contentMarkdown: 'El caso base corta la recursión.',
      createdAt: '2026-10-22T12:00:00Z',
      ...extra,
    });

    async function load(post: PostDetail): Promise<HTMLElement> {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('puts each visible note under the post or the answer that asked', async () => {
      const host = await load({
        ...mockPost,
        agentNotes: [
          note({}),
          note({
            id: 'note-2',
            triggerType: 'ANSWER',
            triggerId: 'answer-1',
            answerId: 'answer-1',
          }),
          note({ id: 'note-3', isHidden: true }),
        ],
      });

      expect(component.postAgentNotes().map(n => n.id)).toEqual(['note-1']);
      expect(component.agentNotesOf('answer-1').map(n => n.id)).toEqual(['note-2']);
      expect(host.querySelectorAll('app-agent-note.thread-agent-note').length).toBe(1);
      expect(host.querySelectorAll('app-agent-note.answer-agent-note').length).toBe(1);
    });

    it('offers no button to mention the agent', async () => {
      const host = await load({ ...mockPost, agentNotes: [] });

      expect(host.textContent).not.toContain('Mencionar al agente');
    });
  });

  describe('status moderation (close, reopen, lock, unlock)', () => {
    const asModerator = (permissions: {
      canCloseQuestions: boolean;
      canLockPosts: boolean;
    }): void => {
      const me = store.me();
      if (!me) throw new Error('store.me() not seeded');
      store.setMe({
        ...me,
        userId: 'user-moderator',
        cohortRole: 'PROFESSOR',
        permissions: { ...me.permissions, ...permissions },
      });
    };

    const load = async (post: PostDetail): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      return fixture.nativeElement as HTMLElement;
    };

    const menuIds = (): string[] =>
      component
        .getPostMenuItems(component.post()!)
        .map(i => i.id)
        .filter(id => id.startsWith('moderate:'));

    it('offers close and lock to a moderator with both permissions on an open question', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);

      expect(menuIds()).toEqual(['moderate:CLOSE', 'moderate:LOCK']);
    });

    it('offers reopen on a closed question and unlock on a locked one', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });

      await load({ ...mockPost, status: 'CLOSED' });
      expect(menuIds()).toEqual(['moderate:REOPEN', 'moderate:LOCK']);

      await load({ ...mockPost, status: 'LOCKED' });
      expect(menuIds()).toEqual(['moderate:UNLOCK']);
    });

    it('offers no status action without the permission', async () => {
      asModerator({ canCloseQuestions: false, canLockPosts: false });
      await load(mockPost);

      expect(menuIds()).toEqual([]);
    });

    it('offers no status action in a read-only community', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const me = store.me()!;
      store.setMe({ ...me, isReadOnly: true });
      await load(mockPost);

      expect(menuIds()).toEqual([]);
    });

    it('opens the inline reason panel when a status action is picked', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const compiled = await load(mockPost);

      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      fixture.detectChanges();

      expect(component.moderationAction()).toBe('CLOSE');
      expect(compiled.querySelector('app-community-post-moderation-panel')).not.toBeNull();
    });

    it('shows the panel under the header of the question, not in an overlay', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const compiled = await load(mockPost);
      const overlays = 'generic-modal, generic-drawer';
      const overlaysBefore = compiled.querySelectorAll(overlays).length;

      component.onPostMenuSelect({ id: 'moderate:LOCK', label: 'Bloquear' });
      fixture.detectChanges();

      const panel = compiled.querySelector(
        '.thread-main-card .post-content-col > app-community-post-moderation-panel',
      );
      expect(panel?.previousElementSibling?.matches('header.thread-header')).toBe(true);
      expect(compiled.querySelectorAll(overlays).length).toBe(overlaysBefore);
    });

    it('closes the panel on cancel without running the action', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const compiled = await load(mockPost);
      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      fixture.detectChanges();

      component.cancelModeration();
      fixture.detectChanges();

      expect(component.moderationAction()).toBeNull();
      expect(compiled.querySelector('app-community-post-moderation-panel')).toBeNull();
      expect(communityService.moderate).not.toHaveBeenCalled();
    });

    it('does not close the panel while the action is being sent', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);
      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      component.isModerating.set(true);

      component.cancelModeration();

      expect(component.moderationAction()).toBe('CLOSE');
    });

    it('gives the focus back to the actions menu when the panel is cancelled', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const compiled = await load(mockPost);
      document.body.appendChild(compiled);
      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      fixture.detectChanges();

      component.cancelModeration();
      fixture.detectChanges();

      expect(document.activeElement).toBe(compiled.querySelector('#post-actions-dropdown button'));
      compiled.remove();
    });

    it('moves the focus to the title of the question once the action ran', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      const compiled = await load(mockPost);
      document.body.appendChild(compiled);
      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      fixture.detectChanges();

      component.confirmModeration({ reason: 'Ya está resuelta' });
      fixture.detectChanges();

      expect(document.activeElement).toBe(compiled.querySelector('app-page generic-title'));
      compiled.remove();
    });

    it('sends the action with its reason and confirms with a toast', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);

      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      component.confirmModeration({ reason: 'Ya está resuelta en clase' });

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'post-1', {
        action: 'CLOSE',
        reason: 'Ya está resuelta en clase',
        reportId: null,
      });
      expect(component.post()?.status).toBe('CLOSED');
      expect(component.moderationAction()).toBeNull();
      expect(toastService.success).toHaveBeenCalledWith('community.postModeration.toast.CLOSE');
    });

    it('closes locally without requesting the thread again', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);
      const calls = communityService.getPostThread.mock.calls.length;

      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      component.confirmModeration({ reason: 'Ya está resuelta en clase' });

      expect(communityService.getPostThread.mock.calls.length).toBe(calls);
      expect(component.post()?.status).toBe('CLOSED');
      expect(toastService.success).toHaveBeenCalledWith('community.postModeration.toast.CLOSE');
    });

    it('reopens locally', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load({ ...mockPost, status: 'CLOSED' });
      const calls = communityService.getPostThread.mock.calls.length;

      component.onPostMenuSelect({ id: 'moderate:REOPEN', label: 'Reabrir' });
      component.confirmModeration({ reason: 'Falta una aclaración' });

      expect(communityService.getPostThread.mock.calls.length).toBe(calls);
      expect(component.post()?.status).toBe('OPEN');
    });

    it('still refreshes the status after UNLOCK', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load({ ...mockPost, status: 'LOCKED' });
      communityService.getPostThread.mockReturnValue(of({ ...mockPost, status: 'OPEN' }));

      component.onPostMenuSelect({ id: 'moderate:UNLOCK', label: 'Desbloquear' });
      component.confirmModeration({ reason: 'Ya se calmó la discusión' });

      expect(communityService.getPostThread).toHaveBeenLastCalledWith('post-1', 0, 1);
      expect(component.post()?.status).toBe('OPEN');
    });

    it('keeps the answers it already loaded when it applies the status', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);
      communityService.getPostThread.mockReturnValue(
        of({ ...mockPost, status: 'LOCKED', answers: [] }),
      );

      component.onPostMenuSelect({ id: 'moderate:LOCK', label: 'Bloquear' });
      component.confirmModeration({ reason: 'Discusión fuera de tema' });

      expect(component.post()?.status).toBe('LOCKED');
      expect(component.answers()).toHaveLength(1);
    });

    it('explains a conflict inside the dialog and refreshes the status', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);
      communityService.moderate.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://api.example.com/errors/conflict',
                title: 'Conflict',
                status: 409,
                detail: 'Only an open post can be closed',
                instance: '/posts/post-1/moderation',
                requestId: 'req-moderation',
              },
              'conflict',
            ),
        ),
      );
      communityService.getPostThread.mockClear();
      communityService.getPostThread.mockReturnValue(of({ ...mockPost, status: 'CLOSED' }));

      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      component.confirmModeration({ reason: 'motivo' });

      expect(component.moderationErrorKey()).toBe('community.postModeration.errors.conflict');
      expect(component.moderationAction()).toBe('CLOSE');
      expect(communityService.getPostThread).toHaveBeenCalledWith('post-1', 0, 1);
      expect(component.post()?.status).toBe('CLOSED');
      expect(toastService.success).not.toHaveBeenCalled();
    });

    it('falls back to the generic message for an unknown failure', async () => {
      asModerator({ canCloseQuestions: true, canLockPosts: true });
      await load(mockPost);
      communityService.moderate.mockReturnValue(throwError(() => new Error('boom')));

      component.onPostMenuSelect({ id: 'moderate:CLOSE', label: 'Cerrar' });
      component.confirmModeration({ reason: 'motivo' });

      expect(component.moderationErrorKey()).toBe('community.postModeration.errors.generic');
      expect(component.isModerating()).toBe(false);
    });

    it('hides the answer form and says the question is closed', async () => {
      const compiled = await load({ ...mockPost, status: 'CLOSED' });

      expect(compiled.querySelector('.your-answer-section')).toBeNull();
      expect(compiled.textContent).toContain('community.thread.closedNotice');
    });

    it('tones the status badge: closed neutral, locked danger', async () => {
      await load(mockPost);

      expect(component.statusBadgeTone('CLOSED')).toBe('neutral');
      expect(component.statusBadgeTone('LOCKED')).toBe('danger');
    });
  });

  describe('mark as duplicate', () => {
    const feedItem = (id: string, status: 'OPEN' | 'DUPLICATE' = 'OPEN'): FeedItem => ({
      id,
      forumId: 'f-1',
      postType: 'QUESTION',
      title: `Pregunta ${id}`,
      status,
      author: { userId: 'u-9', displayName: 'Grace' },
      tags: [],
      score: 0,
      answersCount: 0,
      isFeatured: false,
      hasAcceptedAnswer: false,
      createdAt: '2026-10-19T10:00:00Z',
    });

    const asModerator = (canMarkDuplicates: boolean): void => {
      const me = store.me();
      if (!me) throw new Error('store.me() not seeded');
      store.setMe({
        ...me,
        userId: 'user-moderator',
        cohortRole: 'PROFESSOR',
        permissions: { ...me.permissions, canMarkDuplicates },
      });
    };

    const load = async (post: PostDetail): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      return fixture.nativeElement as HTMLElement;
    };

    const hasDuplicateItem = (): boolean =>
      component.getPostMenuItems(component.post()!).some(item => item.id === 'duplicate');

    it('offers the action only with the permission', async () => {
      asModerator(true);
      await load(mockPost);
      expect(hasDuplicateItem()).toBe(true);

      asModerator(false);
      await load(mockPost);
      expect(hasDuplicateItem()).toBe(false);
    });

    it('does not offer it on a question that is already a duplicate', async () => {
      asModerator(true);
      await load({ ...mockPost, status: 'DUPLICATE' });

      expect(hasDuplicateItem()).toBe(false);
    });

    it('opens the panel from the menu', async () => {
      asModerator(true);
      const compiled = await load(mockPost);

      component.onPostMenuSelect({ id: 'duplicate', label: 'Marcar como duplicada' });
      fixture.detectChanges();

      expect(component.moderationAction()).toBe('DUPLICATE');
      expect(compiled.querySelector('app-community-post-moderation-panel')).not.toBeNull();
    });

    it('searches the cohort and leaves the question itself out of the results', async () => {
      asModerator(true);
      await load(mockPost);
      communityService.searchPosts.mockReturnValue(
        of({
          items: [feedItem('post-1'), feedItem('post-2'), feedItem('post-3', 'DUPLICATE')],
          page: 0,
          size: 8,
          total: 3,
        }),
      );

      component.onDuplicateSearch('recursión');

      expect(communityService.searchPosts).toHaveBeenCalledWith('c-100', 'recursión');
      expect(component.duplicateResults().map(item => item.id)).toEqual(['post-2']);
      expect(component.isSearchingDuplicates()).toBe(false);
    });

    it('clears the results when the search is emptied', async () => {
      asModerator(true);
      await load(mockPost);
      communityService.searchPosts.mockReturnValue(
        of({ items: [feedItem('post-2')], page: 0, size: 8, total: 1 }),
      );
      component.onDuplicateSearch('recursión');
      communityService.searchPosts.mockClear();

      component.onDuplicateSearch('');

      expect(component.duplicateResults()).toEqual([]);
      expect(communityService.searchPosts).not.toHaveBeenCalled();
    });

    it('flags a failed search', async () => {
      asModerator(true);
      await load(mockPost);
      communityService.searchPosts.mockReturnValue(throwError(() => new Error('down')));

      component.onDuplicateSearch('recursión');

      expect(component.duplicateSearchFailed()).toBe(true);
      expect(component.isSearchingDuplicates()).toBe(false);
    });

    it('sends DUPLICATE with the original and refreshes the post', async () => {
      asModerator(true);
      await load(mockPost);
      communityService.getPostThread.mockReturnValue(
        of({
          ...mockPost,
          status: 'DUPLICATE',
          canonicalPostId: 'post-2',
          canonicalPost: { id: 'post-2', title: 'Pregunta original' },
        }),
      );
      component.onPostMenuSelect({ id: 'duplicate', label: 'Marcar como duplicada' });

      component.confirmModeration({ canonicalPostId: 'post-2', reason: 'Misma duda' });

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'post-1', {
        action: 'DUPLICATE',
        reason: 'Misma duda',
        reportId: null,
        canonicalPostId: 'post-2',
      });
      expect(component.post()?.status).toBe('DUPLICATE');
      expect(component.post()?.canonicalPost?.title).toBe('Pregunta original');
      expect(component.moderationAction()).toBeNull();
      expect(toastService.success).toHaveBeenCalledWith('community.duplicate.toast');
    });

    it('keeps the panel open and explains an invalid original', async () => {
      asModerator(true);
      await load(mockPost);
      communityService.moderate.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: 'https://api.example.com/errors/validation',
                title: 'Validation failed',
                status: 422,
                detail: 'La pregunta original debe ser de la misma cohorte',
                instance: '/posts/post-1/moderation',
                requestId: 'req-duplicate',
              },
              'validation',
            ),
        ),
      );
      component.onPostMenuSelect({ id: 'duplicate', label: 'Marcar como duplicada' });

      component.confirmModeration({ canonicalPostId: 'post-2', reason: 'Misma duda' });

      expect(component.moderationErrorKey()).toBe('community.duplicate.errors.invalid');
      expect(component.moderationAction()).toBe('DUPLICATE');
      expect(component.isModerating()).toBe(false);
    });

    it('warns on a duplicate with a router link to the original', async () => {
      const compiled = await load({
        ...mockPost,
        status: 'DUPLICATE',
        canonicalPostId: 'post-2',
        canonicalPost: { id: 'post-2', title: 'Pregunta original' },
      });

      const link = compiled.querySelector<HTMLAnchorElement>('.thread-notice a');
      expect(compiled.querySelector('.thread-notice')?.textContent).toContain(
        'community.duplicate.notice',
      );
      expect(link?.textContent?.trim()).toBe('Pregunta original');
      expect(link?.getAttribute('href')).toBe('/courses/c-100/community/posts/post-2');
    });
  });

  describe('feature and unfeature', () => {
    const asModerator = (canFeaturePosts: boolean): void => {
      const me = store.me();
      if (!me) throw new Error('store.me() not seeded');
      store.setMe({
        ...me,
        userId: 'user-moderator',
        cohortRole: 'PROFESSOR',
        permissions: { ...me.permissions, canFeaturePosts },
      });
    };

    const load = async (post: PostDetail): Promise<void> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
    };

    const featureIds = (): string[] =>
      component
        .getPostMenuItems(component.post()!)
        .map(item => item.id)
        .filter(id => id.endsWith('FEATURE'));

    it('offers to feature a question that is not featured', async () => {
      asModerator(true);
      await load({ ...mockPost, isFeatured: false });

      expect(featureIds()).toEqual(['moderate:FEATURE']);
    });

    it('offers to remove the feature from a featured question', async () => {
      asModerator(true);
      await load({ ...mockPost, isFeatured: true });

      expect(featureIds()).toEqual(['moderate:UNFEATURE']);
    });

    it('offers nothing without the permission', async () => {
      asModerator(false);
      await load(mockPost);

      expect(featureIds()).toEqual([]);
    });

    it('offers nothing on a challenge resolution', async () => {
      asModerator(true);
      await load({ ...mockPost, postType: 'CHALLENGE_RESOLUTION' });

      expect(featureIds()).toEqual([]);
    });

    it('sends FEATURE with the reason and shows the new state', async () => {
      asModerator(true);
      await load({ ...mockPost, isFeatured: false });
      communityService.getPostThread.mockReturnValue(of({ ...mockPost, isFeatured: true }));

      component.onPostMenuSelect({ id: 'moderate:FEATURE', label: 'Destacar' });
      component.confirmModeration({ reason: 'Resume bien la duda de la clase' });

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'post-1', {
        action: 'FEATURE',
        reason: 'Resume bien la duda de la clase',
        reportId: null,
      });
      expect(component.post()?.isFeatured).toBe(true);
      expect(toastService.success).toHaveBeenCalledWith('community.postModeration.toast.FEATURE');
    });

    it('sends FEATURE again to remove the feature, as the backend toggles it', async () => {
      asModerator(true);
      await load({ ...mockPost, isFeatured: true });
      communityService.getPostThread.mockReturnValue(of({ ...mockPost, isFeatured: false }));

      component.onPostMenuSelect({ id: 'moderate:UNFEATURE', label: 'Quitar destacado' });
      component.confirmModeration({ reason: 'Ya no aporta' });

      expect(communityService.moderate).toHaveBeenCalledWith('POST', 'post-1', {
        action: 'FEATURE',
        reason: 'Ya no aporta',
        reportId: null,
      });
      expect(component.post()?.isFeatured).toBe(false);
      expect(toastService.success).toHaveBeenCalledWith('community.postModeration.toast.UNFEATURE');
    });

    it('shows the Destacada badge with its text on a featured question', async () => {
      await load({ ...mockPost, isFeatured: true });

      const badge = (fixture.nativeElement as HTMLElement).querySelector('.badges-row');
      expect(badge?.textContent).toContain('Destacada');
    });
  });

  describe('HU-C2.5-T2: comments', () => {
    const myComment: PostComment = {
      id: 'comment-mine',
      postId: 'post-1',
      answerId: null,
      authorUserId: 'user-author',
      author: { userId: 'user-author', displayName: 'Ada Lovelace', avatarUrl: null },
      contentText: 'Mi aclaración',
      isHidden: false,
      isDeleted: false,
      createdAt: '2026-10-22T10:00:00Z',
    };
    const otherComment: PostComment = {
      ...myComment,
      id: 'comment-other',
      authorUserId: 'user-other',
      author: { userId: 'user-other', displayName: 'Alan Turing', avatarUrl: null },
      contentText: 'Una duda',
    };
    const removedComment: PostComment = {
      ...otherComment,
      id: 'comment-removed',
      contentText: null,
      isDeleted: true,
    };
    const answerComment: PostComment = {
      ...myComment,
      id: 'comment-on-answer',
      answerId: 'answer-1',
      contentText: 'Sobre tu respuesta',
    };
    const threadWithComments: PostDetail = {
      ...mockPost,
      comments: [myComment, otherComment, removedComment],
      answers: [{ ...mockPost.answers[0], comments: [answerComment] }],
    };
    const readOnlyCommunity = {
      id: 'comm-1',
      cohortId: 'c-100',
      courseBaseId: 'base-1',
      name: 'Prog IV',
      status: 'READ_ONLY' as const,
      createdAt: '2026-10-19T00:00:00Z',
      archivedAt: '2026-10-20T00:00:00Z',
    };

    const load = async (post: PostDetail = threadWithComments): Promise<void> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
    };
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const withReplyPermission = (canReply: boolean): void => {
      const me = store.me();
      if (!me) throw new Error('me not set');
      store.setMe({ ...me, permissions: { ...me.permissions, canReply } });
    };
    const fail = (status: number, slug = 'problem'): ApiError =>
      new ApiError(
        {
          type: `https://api.example.com/errors/${slug}`,
          title: 'Problem',
          status,
          detail: 'Problem detail',
          instance: '/posts/post-1/comments',
          requestId: 'req-1',
        },
        null,
      );

    it('renders the comments under the question and under each answer', async () => {
      await load();

      const lists = root().querySelectorAll('app-comment-thread');
      expect(lists.length).toBe(2);
      expect(lists[0].textContent).toContain('Mi aclaración');
      expect(lists[0].textContent).not.toContain('Comentario eliminado');
      expect(lists[1].textContent).toContain('Sobre tu respuesta');
    });

    it('counts only the comments that are still visible', async () => {
      await load();

      expect(component.postCommentCount()).toBe(2);
      expect(component.answerCommentCount(component.answers()[0])).toBe(1);
      const buttons = root().querySelectorAll('app-comment-button');
      // Post button: 1 answer + 2 visible comments; answer button: only its own comment
      expect(buttons[0].textContent?.trim()).toBe('3');
      expect(buttons[1].textContent?.trim()).toBe('1');
    });

    it('shows the answers in the post button when the post has no comments', async () => {
      await load({ ...mockPost, comments: [], totalAnswers: 3 });

      expect(component.conversationSize()).toBe(3);
      const button = root().querySelector('app-comment-button button');
      expect(button?.textContent?.trim()).toBe('3');
    });

    it('words the post button as answers and comments, and the answer button as comments', async () => {
      await load();

      const buttons = root().querySelectorAll('app-comment-button button');
      expect(buttons[0].getAttribute('aria-label')).toBe('Comentar. Respuestas y comentarios: 3');
      expect(buttons[1].getAttribute('aria-label')).toBe('Comentar. Comentarios: 1');
    });

    it('opens the composer from the comment button and closes it on a second click', async () => {
      await load();

      const button = root().querySelector<HTMLButtonElement>('app-comment-button button');
      button?.click();
      fixture.detectChanges();
      expect(component.commentComposerTarget()).toBe('post');
      expect(root().querySelector('app-comment-thread textarea')).not.toBeNull();
      expect(button?.getAttribute('aria-expanded')).toBe('true');

      button?.click();
      fixture.detectChanges();
      expect(component.commentComposerTarget()).toBeNull();
      expect(root().querySelector('app-comment-thread textarea')).toBeNull();
    });

    it('keeps a single composer open at a time', async () => {
      await load();

      component.toggleCommentComposer('post');
      component.toggleCommentComposer('answer-1');

      expect(component.commentComposerTarget()).toBe('answer-1');
    });

    it('posts a comment on the question and appends it without reloading', async () => {
      await load();
      const created = { ...myComment, id: 'comment-new', contentText: 'Nuevo' };
      communityService.commentPost.mockReturnValue(of(created));
      component.toggleCommentComposer('post');

      component.submitComment('post', 'Nuevo');

      expect(communityService.commentPost).toHaveBeenCalledWith('post-1', 'Nuevo');
      // Sent as Markdown: the comment is added as Markdown if the response does not say so
      expect(component.post()?.comments.at(-1)).toEqual({ ...created, contentFormat: 'MARKDOWN' });
      expect(component.commentComposerTarget()).toBeNull();
      expect(component.isCommenting()).toBe(false);
      expect(toastService.success).toHaveBeenCalledWith('Comentario publicado.');
    });

    it('posts a comment on an answer and appends it to that answer', async () => {
      await load();
      const created = { ...answerComment, id: 'comment-new-2', contentText: 'Gracias' };
      communityService.commentAnswer.mockReturnValue(of(created));
      component.toggleCommentComposer('answer-1');

      component.submitComment('answer-1', 'Gracias');

      expect(communityService.commentAnswer).toHaveBeenCalledWith('answer-1', 'Gracias');
      expect(component.answers()[0].comments?.at(-1)).toEqual({
        ...created,
        contentFormat: 'MARKDOWN',
      });
      expect(component.answerCommentCount(component.answers()[0])).toBe(2);
    });

    it('ignores a second submit while the first one is in flight', async () => {
      await load();
      communityService.commentPost.mockReturnValue(new Subject<PostComment>());

      component.submitComment('post', 'Uno');
      component.submitComment('post', 'Dos');

      expect(communityService.commentPost).toHaveBeenCalledTimes(1);
      expect(component.isCommenting()).toBe(true);
    });

    it('keeps the composer open and explains a 409 on a locked thread', async () => {
      await load();
      communityService.commentPost.mockReturnValue(throwError(() => fail(409)));
      component.toggleCommentComposer('post');

      component.submitComment('post', 'Hola');

      expect(component.commentComposerTarget()).toBe('post');
      expect(component.isCommenting()).toBe(false);
      expect(component.commentSubmitError()).toBe('community.thread.comments.errors.locked');
      expect(toastService.error).not.toHaveBeenCalled();
    });

    it('maps read-only, forbidden and unknown failures to their own message', async () => {
      await load();
      const failWith = (error: ApiError): string => {
        communityService.commentPost.mockReturnValue(throwError(() => error));
        component.submitComment('post', 'Hola');
        return component.commentSubmitError();
      };

      expect(failWith(fail(409, 'community-read-only'))).toBe(
        'community.thread.comments.errors.readOnly',
      );
      expect(failWith(fail(403))).toBe('community.thread.comments.errors.accessDenied');
      expect(failWith(fail(404))).toBe('community.thread.comments.errors.notFound');
      expect(failWith(fail(422))).toBe('community.thread.comments.errors.validationFailed');
      expect(failWith(fail(500))).toBe('community.thread.comments.errors.submitFailed');
    });

    it('clears the previous failure when the composer is opened again', async () => {
      await load();
      communityService.commentPost.mockReturnValue(throwError(() => new Error('boom')));
      component.toggleCommentComposer('post');
      component.submitComment('post', 'Hola');
      expect(component.commentSubmitError()).not.toBe('');

      component.toggleCommentComposer('post');
      component.toggleCommentComposer('post');

      expect(component.commentSubmitError()).toBe('');
    });

    it('does not let anyone comment on a locked thread', async () => {
      await load({ ...threadWithComments, status: 'LOCKED' });

      expect(component.canCommentPost()).toBe(false);
      component.toggleCommentComposer('post');
      expect(component.commentComposerTarget()).toBeNull();
      // The counter stays visible, only the button goes away
      expect(root().querySelector('app-comment-button button')).toBeNull();
      expect(root().querySelector('app-comment-button')?.textContent).toContain('3');
    });

    it('still lets the viewer comment on a closed question that takes no answers', async () => {
      await load({ ...threadWithComments, status: 'CLOSED' });

      expect(component.canReply()).toBe(false);
      expect(component.canCommentPost()).toBe(true);
      expect(component.canCommentAnswer(component.answers()[0])).toBe(true);
    });

    it('still lets the viewer comment on a duplicated question', async () => {
      await load({ ...threadWithComments, status: 'DUPLICATE' });

      expect(component.canCommentPost()).toBe(true);
      expect(component.canCommentAnswer(component.answers()[0])).toBe(true);
    });

    it('does not let anyone comment without the reply permission', async () => {
      withReplyPermission(false);
      await load();

      expect(component.canCommentPost()).toBe(false);
      expect(component.canCommentAnswer(component.answers()[0])).toBe(false);
    });

    it('does not let anyone comment in a read-only community', async () => {
      await load();
      store.setCommunity(readOnlyCommunity);

      expect(component.canCommentPost()).toBe(false);
      expect(component.canCommentAnswer(component.answers()[0])).toBe(false);
    });

    it('does not let anyone comment on a deleted question or answer', async () => {
      await load({
        ...threadWithComments,
        answers: [{ ...threadWithComments.answers[0], isDeleted: true }],
      });
      expect(component.canCommentAnswer(component.answers()[0])).toBe(false);

      component.post.update(p => (p ? { ...p, isDeleted: true } : p));
      expect(component.canCommentPost()).toBe(false);
    });

    it('lets people delete only their own live comments', async () => {
      await load();

      expect(component.canDeleteComment(myComment)).toBe(true);
      expect(component.canDeleteComment(otherComment)).toBe(false);
      expect(component.canDeleteComment({ ...myComment, isDeleted: true })).toBe(false);
    });

    it('does not let anyone delete comments in a read-only community', async () => {
      await load();
      store.setCommunity(readOnlyCommunity);

      expect(component.canDeleteComment(myComment)).toBe(false);
    });

    it('opens the inline confirmation without deleting and without the modal', async () => {
      await load();

      component.requestDeleteComment(myComment);

      expect(component.confirmingCommentId()).toBe('comment-mine');
      expect(component.isDeleteConfirmOpen()).toBe(false);
      expect(component.deleteTarget()).toBeNull();
      expect(communityService.deleteComment).not.toHaveBeenCalled();
    });

    it('keeps a single confirmation open: asking for another one replaces it', async () => {
      await load();

      component.requestDeleteComment(myComment);
      component.requestDeleteComment(answerComment);

      expect(component.confirmingCommentId()).toBe('comment-on-answer');
    });

    it('closes the confirmation on cancel and deletes nothing', async () => {
      await load();
      component.requestDeleteComment(myComment);

      component.cancelDeleteComment();

      expect(component.confirmingCommentId()).toBe('');
      expect(communityService.deleteComment).not.toHaveBeenCalled();
    });

    it('marks the comment as removed, closes the confirmation and toasts on confirm', async () => {
      await load();
      component.requestDeleteComment(myComment);

      component.confirmDeleteComment(myComment);

      expect(communityService.deleteComment).toHaveBeenCalledWith('comment-mine');
      expect(component.confirmingCommentId()).toBe('');
      const removed = component.post()?.comments.find(c => c.id === 'comment-mine');
      expect(removed).toBeUndefined();

      expect(component.postCommentCount()).toBe(1);
      expect(toastService.success).toHaveBeenCalledWith('Comentario eliminado.');
    });

    it('deletes a comment that hangs from an answer', async () => {
      await load();

      component.requestDeleteComment(answerComment);
      component.confirmDeleteComment(answerComment);

      expect(communityService.deleteComment).toHaveBeenCalledWith('comment-on-answer');
      expect(
        component.answers()[0].comments?.find(c => c.id === 'comment-on-answer'),
      ).toBeUndefined();
    });

    it('moves the focus to the next comment after deleting', async () => {
      await load();

      component.confirmDeleteComment(myComment);
      await fixture.whenStable();

      expect(document.activeElement?.id).toBe(`comment-${otherComment.id}`);
    });

    it('moves the focus to the comment button when it was the last comment', async () => {
      await load();
      const button = document.querySelector<HTMLElement>('#answer-comment-button-answer-1 button');
      expect(button).not.toBeNull();

      component.confirmDeleteComment(answerComment);
      await fixture.whenStable();

      expect(document.activeElement).toBe(button);
    });

    it('shows a read-only community inline in that comment and keeps the confirmation open', async () => {
      await load();
      communityService.deleteComment.mockReturnValue(
        throwError(() => fail(409, 'community-read-only')),
      );

      component.requestDeleteComment(myComment);
      component.confirmDeleteComment(myComment);

      expect(component.commentDeleteFailure()).toEqual({
        commentId: 'comment-mine',
        message: 'La comunidad se encuentra en modo solo lectura.',
      });
      expect(component.confirmingCommentId()).toBe('comment-mine');
      expect(toastService.error).not.toHaveBeenCalled();
    });

    it.each([403, 404, 409])('keeps the comment and shows the %i inline', async status => {
      await load();
      communityService.deleteComment.mockReturnValue(throwError(() => fail(status)));

      component.requestDeleteComment(myComment);
      component.confirmDeleteComment(myComment);

      expect(component.post()?.comments.find(c => c.id === 'comment-mine')?.isDeleted).toBe(false);
      expect(component.commentDeleteFailure()?.commentId).toBe('comment-mine');
      expect(component.commentDeleteFailure()?.message).not.toBe('');
      expect(component.confirmingCommentId()).toBe('comment-mine');
      expect(toastService.error).not.toHaveBeenCalled();
      expect(component.isDeleting()).toBe(false);
    });

    it('clears the inline failure when the confirmation is reopened or cancelled', async () => {
      await load();
      communityService.deleteComment.mockReturnValue(throwError(() => fail(403)));
      component.requestDeleteComment(myComment);
      component.confirmDeleteComment(myComment);

      component.cancelDeleteComment();
      expect(component.commentDeleteFailure()).toBeNull();

      component.confirmDeleteComment(myComment);
      component.requestDeleteComment(myComment);
      expect(component.commentDeleteFailure()).toBeNull();
    });
  });

  describe('HU-C6.1-T2: report action', () => {
    const reportButtons = (): ReportButtonComponent[] =>
      fixture.debugElement
        .queryAll(By.directive(ReportButtonComponent))
        .map(el => el.componentInstance as ReportButtonComponent);

    const render = async (): Promise<void> => {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    it('offers the report action on third-party content only', async () => {
      // The viewer wrote the question, Alan Turing wrote the answer.
      await render();

      const buttons = reportButtons();
      expect(buttons).toHaveLength(1);
      expect(buttons[0].targetType()).toBe('ANSWER');
      expect(buttons[0].targetId()).toBe('answer-1');
      expect(buttons[0].cohortId()).toBe('c-100');
      expect(buttons[0].author()).toBe('Alan Turing');
    });

    it('offers the report action on the question when someone else wrote it', async () => {
      store.setMe({ ...store.me()!, userId: 'user-viewer' });
      await render();

      const post = reportButtons().find(button => button.targetType() === 'POST');
      expect(post?.targetId()).toBe('post-1');
      expect(post?.author()).toBe('Ada Lovelace');
      expect(reportButtons()).toHaveLength(2);
    });

    it('hides the report action on deleted content', async () => {
      store.setMe({ ...store.me()!, userId: 'user-viewer' });
      communityService.getPostThread.mockReturnValue(
        of({
          ...mockPost,
          isDeleted: true,
          answers: [{ ...mockPost.answers[0], isDeleted: true }],
        }),
      );
      await render();

      expect(reportButtons()).toHaveLength(0);
    });

    it('hides the report action when the community is read-only', async () => {
      store.setMe({ ...store.me()!, userId: 'user-viewer' });
      store.setCommunity({
        id: 'comm-1',
        cohortId: 'c-100',
        courseBaseId: 'base-1',
        name: 'Prog IV',
        status: 'READ_ONLY',
        createdAt: '2026-10-19T00:00:00Z',
        archivedAt: '2026-10-20T00:00:00Z',
      });
      await render();

      expect(reportButtons()).toHaveLength(0);
    });

    it('keeps the report action next to the answer actions menu in the answer header', async () => {
      store.setMe({ ...store.me()!, userId: 'user-viewer', cohortRole: 'PROFESSOR' });
      await render();

      const actions = (fixture.nativeElement as HTMLElement).querySelector(
        '#answer-answer-1 .answer-header-actions',
      );
      expect(actions?.querySelector('app-community-report-button')).not.toBeNull();
      expect(actions?.querySelector('generic-dropdown')).not.toBeNull();
    });
    it('allows teacher to validate an unvalidated answer', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const unvalidatedAnswer: ThreadAnswer = {
        ...mockPost.answers[0],
        isTeacherValidated: false,
      };
      const testPost = { ...mockPost, answers: [unvalidatedAnswer] };
      communityService.getPostThread.mockReturnValue(of(testPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const compiled = fixture.nativeElement as HTMLElement;
      const buttons = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('.answer-actions-bar button'),
      );
      const validateBtn = buttons.find(b => b.textContent?.includes('Validar'));
      expect(validateBtn).toBeDefined();

      validateBtn!.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(communityService.validateAnswer).toHaveBeenCalledWith('answer-1');
      expect(component.answers()[0].isTeacherValidated).toBe(true);
    });

    it('allows teacher to remove validation from a validated answer', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const compiled = fixture.nativeElement as HTMLElement;
      const buttons = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('.answer-actions-bar button'),
      );
      const unvalidateBtn = buttons.find(b => b.textContent?.includes('Quitar validación'));
      expect(unvalidateBtn).toBeDefined();

      unvalidateBtn!.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(communityService.invalidateAnswer).toHaveBeenCalledWith('answer-1');
      expect(component.answers()[0].isTeacherValidated).toBe(false);
    });

    it('allows teacher to validate a challenge resolution post', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const resolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        isTeacherValidated: false,
      };
      communityService.getPostThread.mockReturnValue(of(resolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const compiled = fixture.nativeElement as HTMLElement;
      const validateBtn = compiled.querySelector<HTMLButtonElement>(
        '.thread-actions-bar .actions-right button',
      );
      expect(validateBtn).not.toBeNull();
      expect(validateBtn?.textContent).toContain('Validar');

      validateBtn!.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(communityService.validatePost).toHaveBeenCalledWith('post-1');
      expect(component.post()?.isTeacherValidated).toBe(true);
    });

    it('allows teacher to remove validation from a challenge resolution post', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const resolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        isTeacherValidated: true,
      };
      communityService.getPostThread.mockReturnValue(of(resolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const compiled = fixture.nativeElement as HTMLElement;
      const headerBadge = compiled.querySelector('.thread-header generic-badge[tone="primary"]');
      expect(headerBadge?.textContent).toContain('Validada por el docente');

      const unvalidateBtn = compiled.querySelector<HTMLButtonElement>(
        '.thread-actions-bar .actions-right button',
      );
      expect(unvalidateBtn?.textContent).toContain('Quitar validación');

      unvalidateBtn!.click();
      fixture.detectChanges();
      await fixture.whenStable();

      expect(communityService.invalidatePost).toHaveBeenCalledWith('post-1');
      expect(component.post()?.isTeacherValidated).toBe(false);
    });

    it('handles 403 ApiError when user is forbidden from validating (PROFESSOR_READ_ONLY)', async () => {
      store.setMe({
        userId: 'user-ro-prof',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR_READ_ONLY',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: false,
          canReply: false,
          canVote: false,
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
      });

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      // Verify button is not rendered for PROFESSOR_READ_ONLY
      const compiled = fixture.nativeElement as HTMLElement;
      const validateBtns = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('.answer-actions-bar button'),
      ).filter(
        b => b.textContent?.includes('Validar') || b.textContent?.includes('Quitar validación'),
      );
      expect(validateBtns.length).toBe(0);

      // If an error is returned directly (e.g. via direct call)
      const error403 = new ApiError(
        {
          type: 'https://example.com/errors/access-denied',
          title: 'Forbidden',
          status: 403,
          detail: 'PROFESSOR_READ_ONLY cannot validate officially',
          instance: '/api/community/answers/answer-1/validation',
          requestId: 'req-test-403',
        },
        null,
      );

      communityService.validateAnswer.mockReturnValue(throwError(() => error403));
      // Manually invoking toggle method simulating unauthorized action
      component.onToggleValidateAnswer(mockPost.answers[0]);
      // Since canValidateOfficially is false, onToggleValidateAnswer exits early without calling service
      expect(communityService.validateAnswer).not.toHaveBeenCalled();
    });

    it('displays both accepted and teacher validated marks on an answer (CA3)', async () => {
      const doubleMarkedAnswer: ThreadAnswer = {
        ...mockPost.answers[0],
        isAccepted: true,
        isTeacherValidated: true,
      };
      const testPost = { ...mockPost, answers: [doubleMarkedAnswer] };
      communityService.getPostThread.mockReturnValue(of(testPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const compiled = fixture.nativeElement as HTMLElement;
      const answerCard = compiled.querySelector('.answer-card');
      expect(answerCard).not.toBeNull();
      expect(answerCard?.textContent).toContain('Respuesta aceptada');
      expect(answerCard?.textContent).toContain('Validada por el docente');

      const badges = answerCard?.querySelectorAll('.answer-badges generic-badge');
      expect(badges?.length).toBe(2);
    });
    it('guards against double-click while validating the main post', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const resolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        isTeacherValidated: false,
      };
      communityService.getPostThread.mockReturnValue(of(resolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      component.isValidatingPost.set(true);
      component.onToggleValidatePost();

      expect(communityService.validatePost).not.toHaveBeenCalled();
    });

    it('guards against double-click while validating an answer', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      component.validatingAnswerIds.set(new Set(['answer-1']));
      component.onToggleValidateAnswer(mockPost.answers[0]);

      expect(communityService.validateAnswer).not.toHaveBeenCalled();
      expect(communityService.invalidateAnswer).not.toHaveBeenCalled();
    });

    it('hides validation buttons when post is LOCKED', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const lockedResolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        status: 'LOCKED',
        isTeacherValidated: true,
      };
      communityService.getPostThread.mockReturnValue(of(lockedResolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.canValidatePost()).toBe(false);
      expect(component.canValidateOfficially()).toBe(false);

      const compiled = fixture.nativeElement as HTMLElement;
      const validateBtns = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('button'),
      ).filter(
        b => b.textContent?.includes('Validar') || b.textContent?.includes('Quitar validación'),
      );
      expect(validateBtns.length).toBe(0);
    });

    it('hides validation buttons when community is in read-only mode', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: true,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const resolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        isTeacherValidated: false,
      };
      communityService.getPostThread.mockReturnValue(of(resolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.canValidatePost()).toBe(false);
      expect(component.canValidateOfficially()).toBe(false);

      const compiled = fixture.nativeElement as HTMLElement;
      const validateBtns = Array.from(
        compiled.querySelectorAll<HTMLButtonElement>('button'),
      ).filter(
        b => b.textContent?.includes('Validar') || b.textContent?.includes('Quitar validación'),
      );
      expect(validateBtns.length).toBe(0);
    });

    it('does not display validate action on question post type, only on answers', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const questionPost: PostDetail = {
        ...mockPost,
        postType: 'QUESTION',
        isTeacherValidated: false,
      };
      communityService.getPostThread.mockReturnValue(of(questionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.canValidatePost()).toBe(false);
      expect(component.canValidateOfficially()).toBe(true);

      const compiled = fixture.nativeElement as HTMLElement;
      const postActionBtn = compiled.querySelector<HTMLButtonElement>(
        '.thread-actions-bar .actions-right button',
      );
      expect(postActionBtn).toBeNull();

      const answerActionBtn = compiled.querySelector<HTMLButtonElement>(
        '.answer-actions-bar button',
      );
      expect(answerActionBtn).not.toBeNull();
    });

    it('shows error toast when validatePost fails with conflict (409)', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      const resolutionPost: PostDetail = {
        ...mockPost,
        postType: 'CHALLENGE_RESOLUTION',
        isTeacherValidated: false,
      };
      communityService.getPostThread.mockReturnValue(of(resolutionPost));

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const error409 = new ApiError(
        {
          type: 'https://example.com/errors/conflict',
          title: 'Conflict',
          status: 409,
          detail: 'Post is locked',
          instance: '/api/community/posts/post-1/validation',
          requestId: 'req-test-409',
        },
        null,
      );
      communityService.validatePost.mockReturnValue(throwError(() => error409));

      component.onToggleValidatePost();

      expect(toastService.error).toHaveBeenCalledWith('Esta publicación está cerrada.');
      expect(component.post()?.isTeacherValidated).toBe(false);
    });

    it('shows error toast when validateAnswer fails with read-only error', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      const readOnlyError = new ApiError(
        {
          type: 'https://example.com/errors/community-read-only',
          title: 'Read Only',
          status: 409,
          detail: 'Community is read only',
          instance: '/api/community/answers/answer-1/validation',
          requestId: 'req-test-readonly',
        },
        null,
      );
      communityService.validateAnswer.mockReturnValue(throwError(() => readOnlyError));

      component.onToggleValidateAnswer({ ...mockPost.answers[0], isTeacherValidated: false });

      expect(toastService.error).toHaveBeenCalledWith(
        'La comunidad se encuentra en modo solo lectura.',
      );
      expect(component.answers()[0].isTeacherValidated).toBe(true);
    });

    it('shows generic error toast when validateAnswer fails with network error', async () => {
      store.setMe({
        userId: 'user-teacher',
        cohortId: 'c-100',
        cohortRole: 'PROFESSOR',
        isCohortModerator: false,
        isReadOnly: false,
        permissions: {
          canCreatePosts: true,
          canReply: true,
          canVote: true,
          canEditTagsAndTitles: true,
          canCloseQuestions: true,
          canMarkDuplicates: true,
          canHideContent: true,
          canManageReports: true,
          canValidateOfficially: true,
          canLockPosts: true,
          canFeaturePosts: true,
          canAssignModerators: false,
          canViewAudit: true,
          canCreateForums: true,
        },
      });

      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();

      communityService.validateAnswer.mockReturnValue(throwError(() => new Error('Server 500')));

      component.onToggleValidateAnswer({ ...mockPost.answers[0], isTeacherValidated: false });

      expect(toastService.error).toHaveBeenCalledWith(
        'No se pudo actualizar la validación docente.',
      );
    });
  });

  describe('challenge of a resolution', () => {
    const resolution: PostDetail = {
      ...mockPost,
      postType: 'CHALLENGE_RESOLUTION',
      challengeId: 'ch-1',
    };

    const open = async (post: PostDetail = resolution): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    const block = (): ChallengeResolutionLinkComponent | undefined =>
      fixture.debugElement.query(By.directive(ChallengeResolutionLinkComponent))
        ?.componentInstance as ChallengeResolutionLinkComponent | undefined;

    it('shows the title of the challenge before the body of a resolution', async () => {
      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-1', title: 'Grafos: BFS' }]));
      const host = await open();

      expect(cohortChallenges.list).toHaveBeenCalledWith('c-100');
      expect(block()?.title()).toBe('Grafos: BFS');
      expect(block()?.challengeId()).toBe('ch-1');
      const children = Array.from(host.querySelector('.post-content-col')!.children);
      const blockIndex = children.findIndex(el => el.tagName === 'APP-CHALLENGE-RESOLUTION-LINK');
      const bodyIndex = children.findIndex(el => el.classList.contains('thread-body'));
      expect(blockIndex).toBeGreaterThan(-1);
      expect(blockIndex).toBeLessThan(bodyIndex);
    });

    it('links staff to the preview of the challenge', async () => {
      permissions.can.mockImplementation(
        (capability: string) => capability === 'previewChallenges',
      );
      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-1', title: 'Grafos: BFS' }]));
      const host = await open();

      expect(block()?.canLink()).toBe(true);
      expect(host.querySelector('app-challenge-resolution-link a')?.getAttribute('href')).toBe(
        '/challenges/ch-1/preview',
      );
    });

    it('shows a student the title without a link', async () => {
      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-1', title: 'Grafos: BFS' }]));
      const host = await open();

      expect(block()?.canLink()).toBe(false);
      expect(host.querySelector('app-challenge-resolution-link a')).toBeNull();
    });

    it('has no title when the challenge has none or is not in the list', async () => {
      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-1', title: null }]));
      await open();
      expect(block()?.title()).toBeNull();

      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'other', title: 'Otro' }]));
      await open();
      expect(block()?.title()).toBeNull();
    });

    it('keeps the thread readable when the lookup fails', async () => {
      cohortChallenges.list.mockReturnValue(throwError(() => new Error('503')));
      const host = await open();

      expect(host.querySelector('app-page generic-title')?.textContent?.trim()).toBe(
        '¿Cómo funciona la recursión?',
      );
      expect(block()).toBeDefined();
      expect(block()?.title()).toBeNull();
    });

    it('shows nothing for a question and does not look the challenges up', async () => {
      const host = await open(mockPost);

      expect(block()).toBeUndefined();
      expect(host.querySelector('app-challenge-resolution-link')).toBeNull();
      expect(cohortChallenges.list).not.toHaveBeenCalled();
    });

    it('does not overwrite the title when a previous cohort response arrives late', () => {
      const pendingOld = new Subject<{ challengeId: string; title: string | null }[]>();
      cohortChallenges.list.mockReturnValue(pendingOld);

      communityService.getPostThread.mockReturnValue(
        of({ ...resolution, id: 'post-1', cohortId: 'c-100', challengeId: 'ch-1' }),
      );
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();

      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-2', title: 'Árboles: AVL' }]));
      communityService.getPostThread.mockReturnValue(
        of({ ...resolution, id: 'post-2', cohortId: 'c-200', challengeId: 'ch-2' }),
      );
      component.loadThread('post-2');
      fixture.detectChanges();
      fixture.detectChanges();

      expect(block()?.title()).toBe('Árboles: AVL');

      pendingOld.next([{ challengeId: 'ch-1', title: 'Grafos: BFS' }]);
      pendingOld.complete();
      fixture.detectChanges();
      fixture.detectChanges();

      expect(block()?.title()).toBe('Árboles: AVL');
    });

    it('does not list the challenges again when moving between threads of one cohort', async () => {
      cohortChallenges.list.mockReturnValue(
        of([
          { challengeId: 'ch-1', title: 'Grafos: BFS' },
          { challengeId: 'ch-2', title: 'Árboles: AVL' },
        ]),
      );
      await open({ ...resolution, id: 'post-1', challengeId: 'ch-1' });
      expect(block()?.title()).toBe('Grafos: BFS');
      const listedOnOpen = cohortChallenges.list.mock.calls.length;

      communityService.getPostThread.mockReturnValue(
        of({ ...resolution, id: 'post-2', challengeId: 'ch-2' }),
      );
      component.loadThread('post-2');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(block()?.title()).toBe('Árboles: AVL');
      expect(cohortChallenges.list).toHaveBeenCalledTimes(listedOnOpen);
    });

    it('does not reset the title to null when reloading for the same challengeId', async () => {
      cohortChallenges.list.mockReturnValue(of([{ challengeId: 'ch-1', title: 'Grafos: BFS' }]));
      await open();
      expect(block()?.title()).toBe('Grafos: BFS');

      const pending = new Subject<{ challengeId: string; title: string | null }[]>();
      cohortChallenges.list.mockReturnValue(pending);
      component.loadThread();
      fixture.detectChanges();

      expect(block()?.title()).toBe('Grafos: BFS');
    });
  });

  describe('leaving after the person confirmed (the router may ask more than once)', () => {
    const router = (): Router => TestBed.inject(Router);
    const emit = (event: unknown): void => (router().events as Subject<unknown>).next(event);
    const modalOpen = (): boolean =>
      (fixture.nativeElement as HTMLElement).querySelector('[role=alertdialog]') !== null;
    const confirmLeaving = (): void => {
      const button = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('button'),
      ).find(
        b =>
          b.textContent?.includes('leaveConfirm.confirm') ||
          b.textContent?.includes('Salir sin guardar'),
      );
      button!.click();
    };

    beforeEach(async () => {
      fixture.detectChanges();
      await fixture.whenStable();
      component.answerText.set('Mi respuesta a medio escribir');
      fixture.detectChanges();
    });

    it('answers true again at once once the person confirmed leaving', async () => {
      const first = component.canLeave();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(first).toBeInstanceOf(Promise);
      confirmLeaving();
      await expect(first).resolves.toBe(true);

      expect(component.canLeave()).toBe(true);
    });

    it('asks again after the person decided to stay', async () => {
      const first = component.canLeave();
      component.resolveLeave(false);
      await expect(first).resolves.toBe(false);
      fixture.detectChanges();

      const again = component.canLeave();
      fixture.detectChanges();

      expect(again).toBeInstanceOf(Promise);
      expect(component.confirmLeave()).toBe(true);
      expect(modalOpen()).toBe(true);
    });

    it('keeps the approval across a redirect but forgets it when the navigation ends', async () => {
      const first = component.canLeave();
      component.resolveLeave(true);
      await first;

      emit(new NavigationCancel(1, '/x', '', NavigationCancellationCode.Redirect));
      expect(component.canLeave()).toBe(true);

      emit(new NavigationEnd(2, '/x', '/x'));
      expect(component.canLeave()).toBeInstanceOf(Promise);
    });

    it.each([
      [
        'a cancelled navigation',
        (): unknown => new NavigationCancel(1, '/x', '', NavigationCancellationCode.GuardRejected),
      ],
      ['a failed navigation', (): unknown => new NavigationError(1, '/x', new Error('boom'))],
    ])('forgets the approval after %s', async (_label, build) => {
      const first = component.canLeave();
      component.resolveLeave(true);
      await first;
      expect(component.canLeave()).toBe(true);

      emit(build());

      expect(component.canLeave()).toBeInstanceOf(Promise);
    });
  });

  describe('answer actions in the header', () => {
    const asProfessor = (): void =>
      store.setMe({ ...store.me()!, userId: 'user-viewer', cohortRole: 'PROFESSOR' });

    const create = (post: PostDetail = mockPost): void => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
    };

    const render = async (post: PostDetail = mockPost): Promise<HTMLElement> => {
      create(post);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    const answerOf = (host: HTMLElement): Element => host.querySelector('#answer-answer-1')!;

    it('puts the answer menu in the header and not in the footer', async () => {
      asProfessor();
      const answer = answerOf(await render());

      expect(
        answer.querySelector('.answer-header #answer-actions-dropdown-answer-1'),
      ).not.toBeNull();
      expect(answer.querySelector('.answer-actions-bar generic-dropdown')).toBeNull();
    });

    it('puts the report button next to the menu in the header group', async () => {
      asProfessor();
      const answer = answerOf(await render());
      const group = answer.querySelector('.answer-header .answer-header-actions');

      expect(group?.querySelector('app-community-report-button')).not.toBeNull();
      expect(group?.querySelector('generic-dropdown')).not.toBeNull();
      expect(answer.querySelector('.answer-actions-bar app-community-report-button')).toBeNull();
    });

    it('leaves only the comment button and the accept action in the footer of an accepted answer', async () => {
      const accepted: PostDetail = {
        ...mockPost,
        answers: [{ ...mockPost.answers[0], isAccepted: true }],
      };
      const answer = answerOf(await render(accepted));
      const footer = answer.querySelector('.answer-actions-bar')!;

      expect(footer.querySelector('app-comment-button')).not.toBeNull();
      expect(footer.querySelectorAll('.actions-right button')).toHaveLength(1);
      expect(footer.querySelector('generic-dropdown')).toBeNull();
      expect(footer.querySelector('app-community-report-button')).toBeNull();
    });

    it('renders no menu when the answer has no menu items', async () => {
      asProfessor();
      create();
      vi.spyOn(component, 'getAnswerMenuItems').mockReturnValue([]);
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const answer = answerOf(fixture.nativeElement as HTMLElement);
      expect(answer.querySelector('generic-dropdown')).toBeNull();
      expect(answer.querySelector('.answer-header app-community-report-button')).not.toBeNull();
    });

    it('moves nothing to the header of an answer hidden from the viewer', async () => {
      asProfessor();
      const answer = answerOf(
        await render({
          ...mockPost,
          answers: [{ ...mockPost.answers[0], isHidden: true, contentMarkdown: null }],
        }),
      );

      expect(answer.querySelector('.answer-header')).toBeNull();
      expect(answer.querySelector('generic-dropdown')).toBeNull();
      expect(answer.querySelector('app-community-report-button')).toBeNull();
    });

    it('renders no header actions for a deleted answer', async () => {
      asProfessor();
      const host = await render({
        ...mockPost,
        answers: [{ ...mockPost.answers[0], isDeleted: true }],
      });

      expect(host.querySelector('#answer-answer-1')).toBeNull();
      expect(host.querySelector('#answer-actions-dropdown-answer-1')).toBeNull();
      expect(host.querySelector('.answer-header-actions')).toBeNull();
    });

    it('hides the menu and the report button while the answer is being edited', async () => {
      asProfessor();
      const host = await render();
      expect(answerOf(host).querySelector('.answer-header generic-dropdown')).not.toBeNull();

      component.startEditAnswer(mockPost.answers[0]);
      fixture.detectChanges();

      const answer = answerOf(host);
      expect(answer.querySelector('generic-dropdown')).toBeNull();
      expect(answer.querySelector('app-community-report-button')).toBeNull();
    });

    it('keeps the group of the question header', async () => {
      asProfessor();
      const host = await render();
      const group = host.querySelector('.thread-header-actions');

      expect(group?.querySelector('app-community-report-button')).not.toBeNull();
      expect(group?.querySelector('#post-actions-dropdown')).not.toBeNull();
    });
  });

  describe('retry of a thread that failed to load', () => {
    const failWith = (status: number): ApiError =>
      new ApiError(
        {
          type: 'about:blank',
          title: '',
          status,
          detail: 'raw backend text',
          instance: '/api/community/posts/post-1',
          requestId: 'req-1',
        },
        null,
      );

    const openFailing = async (error: unknown): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(throwError(() => error));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };

    const retryButton = (root: HTMLElement): HTMLButtonElement | undefined =>
      [...root.querySelectorAll<HTMLButtonElement>('.thread-error-container button')].find(
        button => button.textContent.trim() === 'Reintentar',
      );

    it('offers no retry when the thread does not exist (404)', async () => {
      const root = await openFailing(failWith(404));

      expect(root.querySelector('.thread-error-container')?.textContent).toContain(
        'No encontramos este hilo',
      );
      expect(retryButton(root)).toBeUndefined();
    });

    it.each([500, 503, 403])('keeps the retry for a %i and reloads the thread', async status => {
      const root = await openFailing(failWith(status));
      const loads = communityService.getPostThread.mock.calls.length;

      expect(retryButton(root)).toBeDefined();
      retryButton(root)!.click();

      expect(communityService.getPostThread.mock.calls.length).toBe(loads + 1);
    });

    it('keeps the retry on a network error', async () => {
      const root = await openFailing(new Error('Network error'));

      expect(retryButton(root)).toBeDefined();
    });
  });

  describe('actions menu of the comments', () => {
    const comment = (id: string, authorUserId: string, answerId: string | null): PostComment => ({
      id,
      postId: 'post-1',
      answerId,
      authorUserId,
      author: { userId: authorUserId, displayName: authorUserId, avatarUrl: null },
      contentText: `Texto de ${id}`,
      isHidden: false,
      isDeleted: false,
      createdAt: '2026-10-22T10:00:00Z',
    });
    const thread: PostDetail = {
      ...mockPost,
      comments: [
        comment('post-mine', 'user-author', null),
        comment('post-theirs', 'user-other', null),
      ],
      answers: [
        {
          ...mockPost.answers[0],
          comments: [comment('answer-theirs', 'user-other', 'answer-1')],
        },
      ],
    };

    const load = async (detail: PostDetail = thread): Promise<HTMLElement> => {
      communityService.getPostThread.mockReturnValue(of(detail));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const threads = (): CommentThreadComponent[] =>
      fixture.debugElement
        .queryAll(By.directive(CommentThreadComponent))
        .map(el => el.componentInstance as CommentThreadComponent);
    const menuOf = (host: HTMLElement, commentId: string): HTMLButtonElement | null =>
      host.querySelector<HTMLButtonElement>(`#comment-${commentId} generic-dropdown button`);

    it('gives the comments of the question and of an answer their menu', async () => {
      const host = await load();

      expect(menuOf(host, 'post-mine')).not.toBeNull();
      expect(menuOf(host, 'post-theirs')).not.toBeNull();
      expect(menuOf(host, 'answer-theirs')).not.toBeNull();
      expect(menuOf(host, 'post-theirs')?.getAttribute('aria-label')).toBe(
        'community.thread.comments.actionsLabel',
      );
      expect(host.querySelector('.comment-delete')).toBeNull();
    });

    it('tells both comment blocks which cohort they report in', async () => {
      await load();

      expect(threads().map(block => block.cohortId())).toEqual(['c-100', 'c-100']);
    });

    it('keeps the report buttons of the question and the answers as they were', async () => {
      await load();

      const visible = fixture.debugElement
        .queryAll(By.directive(ReportButtonComponent))
        .map(el => el.componentInstance as ReportButtonComponent)
        .filter(button => !button.hideTrigger());

      expect(visible.map(button => [button.targetType(), button.targetId()])).toEqual([
        ['ANSWER', 'answer-1'],
      ]);
    });

    const chooseFromMenu = (host: HTMLElement, commentId: string, label: string): void => {
      menuOf(host, commentId)?.click();
      fixture.detectChanges();
      Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
        .find(item => item.textContent?.trim() === label)
        ?.click();
      fixture.detectChanges();
    };

    it('still opens the delete confirmation from the menu of an own comment', async () => {
      const host = await load();

      chooseFromMenu(host, 'post-mine', 'Eliminar');

      expect(component.confirmingCommentId()).toBe('post-mine');
      expect(communityService.deleteComment).not.toHaveBeenCalled();
    });

    describe('inline edit of an own comment', () => {
      const editedComment = (text: string): PostComment => ({
        ...comment('post-mine', 'user-author', null),
        contentText: text,
        contentFormat: 'MARKDOWN',
      });
      const commentText = (host: HTMLElement, commentId: string): string =>
        host.querySelector(`#comment-${commentId} .comment-text`)?.textContent?.trim() ?? '';

      it('opens the editor with the current text from the comment menu', async () => {
        const host = await load();

        chooseFromMenu(host, 'post-mine', 'Editar');

        expect(component.editingCommentId()).toBe('post-mine');
        expect(component.commentEditDraft()).toBe('Texto de post-mine');
        expect(host.querySelector<HTMLTextAreaElement>('#comment-post-mine textarea')?.value).toBe(
          'Texto de post-mine',
        );
      });

      it('saves the new text, shows it in the thread and confirms with a toast', async () => {
        communityService.updateComment = vi.fn().mockReturnValue(of(editedComment('Texto nuevo')));
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.submitEditComment();
        fixture.detectChanges();

        expect(communityService.updateComment).toHaveBeenCalledWith('post-mine', 'Texto nuevo');
        expect(component.editingCommentId()).toBe('');
        expect(commentText(host, 'post-mine')).toBe('Texto nuevo');
        expect(toastService.success).toHaveBeenCalledWith('Comentario actualizado correctamente.');
      });

      it('keeps the editor open and explains a refusal with a toast', async () => {
        communityService.updateComment = vi.fn().mockReturnValue(
          throwError(
            () =>
              new ApiError(
                {
                  type: 'https://api.example.com/errors/conflict',
                  title: 'Conflict',
                  status: 409,
                  detail: 'Locked',
                  instance: '/comments/post-mine',
                  requestId: 'req-conflict',
                },
                'conflict',
              ),
          ),
        );
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.submitEditComment();
        fixture.detectChanges();

        expect(component.editingCommentId()).toBe('post-mine');
        expect(component.isUpdatingComment()).toBe(false);
        expect(toastService.error).toHaveBeenCalledWith('Esta publicación está cerrada.');
        expect(commentText(host, 'post-mine')).toBe('');
      });

      it('closes the editor without a request when the person cancels', async () => {
        communityService.updateComment = vi.fn();
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.cancelEditComment();
        fixture.detectChanges();

        expect(component.editingCommentId()).toBe('');
        expect(communityService.updateComment).not.toHaveBeenCalled();
        expect(commentText(host, 'post-mine')).toBe('Texto de post-mine');
      });

      it('counts a changed comment draft as unsaved work', async () => {
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        expect(component.hasUnsavedWork()).toBe(false);

        component.commentEditDraft.set('Texto nuevo');

        expect(component.hasUnsavedWork()).toBe(true);
      });

      it('keeps the attachments of the comment when the saved comment comes back without them', async () => {
        const attachment = {
          id: 'att-1',
          fileName: 'captura.png',
          contentType: 'image/png',
          sizeBytes: 10,
        } as unknown as NonNullable<PostComment['attachments']>[number];
        const withAttachment: PostDetail = {
          ...thread,
          comments: [
            { ...comment('post-mine', 'user-author', null), attachments: [attachment] },
            comment('post-theirs', 'user-other', null),
          ],
        };
        communityService.updateComment = vi
          .fn()
          .mockReturnValue(of({ ...editedComment('Texto nuevo'), attachments: [] }));
        const host = await load(withAttachment);
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.submitEditComment();

        expect(component.post()?.comments?.[0].contentText).toBe('Texto nuevo');
        expect(component.post()?.comments?.[0].attachments).toEqual([attachment]);
      });

      it('edits an own comment inside an answer', async () => {
        const inAnswer: PostDetail = {
          ...thread,
          answers: [
            {
              ...mockPost.answers[0],
              comments: [comment('answer-mine', 'user-author', 'answer-1')],
            },
          ],
        };
        communityService.updateComment = vi.fn().mockReturnValue(
          of({
            ...comment('answer-mine', 'user-author', 'answer-1'),
            contentText: 'Respuesta editada',
          }),
        );
        const host = await load(inAnswer);
        chooseFromMenu(host, 'answer-mine', 'Editar');
        component.commentEditDraft.set('Respuesta editada');

        component.submitEditComment();
        fixture.detectChanges();

        expect(communityService.updateComment).toHaveBeenCalledWith(
          'answer-mine',
          'Respuesta editada',
        );
        expect(commentText(host, 'answer-mine')).toBe('Respuesta editada');
      });

      it.each([
        [403, 'access-denied', 'No tenés permisos para realizar esta acción.'],
        [404, 'not-found', 'community.thread.errors.unavailable'],
        [422, 'validation-failed', 'Revisá los datos ingresados en la edición.'],
      ])('explains a %s refusal and keeps the editor open', async (status, slug, message) => {
        communityService.updateComment = vi.fn().mockReturnValue(
          throwError(
            () =>
              new ApiError(
                {
                  type: `https://api.example.com/errors/${slug}`,
                  title: 'Refused',
                  status,
                  detail: 'Refused',
                  instance: '/comments/post-mine',
                  requestId: `req-${status}`,
                },
                slug as ConstructorParameters<typeof ApiError>[1],
              ),
          ),
        );
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.submitEditComment();

        expect(toastService.error).toHaveBeenCalledWith(message);
        expect(component.editingCommentId()).toBe('post-mine');
        expect(component.commentEditDraft()).toBe('Texto nuevo');
        expect(component.isUpdatingComment()).toBe(false);
      });

      it('explains a 409 for a comment hidden while it was being edited', async () => {
        communityService.updateComment = vi.fn().mockReturnValue(
          throwError(
            () =>
              new ApiError(
                {
                  type: 'https://api.example.com/errors/conflict',
                  title: 'Conflict',
                  status: 409,
                  detail: 'Hidden',
                  instance: '/comments/post-mine',
                  requestId: 'req-hidden',
                },
                'conflict',
              ),
          ),
        );
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');
        component.post.update(p =>
          p
            ? {
                ...p,
                comments: p.comments.map(c =>
                  c.id === 'post-mine' ? { ...c, isHidden: true } : c,
                ),
              }
            : p,
        );

        component.submitEditComment();

        expect(toastService.error).toHaveBeenCalledWith('community.thread.errors.hidden');
        expect(component.editingCommentId()).toBe('post-mine');
        expect(component.isUpdatingComment()).toBe(false);
      });

      it('removes a deleted attachment from a comment of the question', async () => {
        const attachment = {
          id: 'att-comment',
          fileName: 'captura.png',
          contentType: 'image/png',
          sizeBytes: 10,
        } as unknown as NonNullable<PostComment['attachments']>[number];
        await load({
          ...thread,
          comments: [
            { ...comment('post-mine', 'user-author', null), attachments: [attachment] },
            comment('post-theirs', 'user-other', null),
          ],
        });

        component.onDeleteAttachment(attachment);

        expect(communityService.deleteAttachment).toHaveBeenCalledWith('att-comment');
        expect(component.post()?.comments?.[0].attachments).toEqual([]);
      });

      it('explains a network failure with the generic edit error', async () => {
        communityService.updateComment = vi
          .fn()
          .mockReturnValue(throwError(() => new Error('offline')));
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.submitEditComment();

        expect(toastService.error).toHaveBeenCalledWith(
          'No se pudieron guardar los cambios. Intenta de nuevo más tarde.',
        );
        expect(component.editingCommentId()).toBe('post-mine');
      });

      it('does not open a comment edit over an answer edit with unsaved changes', async () => {
        const host = await load();
        component.startEditAnswer(component.answers()[0]);
        component.editAnswerContent.set('Cambio sin guardar');

        chooseFromMenu(host, 'post-mine', 'Editar');

        expect(component.editingCommentId()).toBe('');
        expect(component.editingAnswerId()).toBe('answer-1');
        expect(toastService.info).toHaveBeenCalledWith(
          'Tenés cambios sin guardar en la edición actual. Guardá o cancelá antes de editar otro contenido.',
        );
      });

      it('does not open an answer edit over a comment edit with unsaved changes', async () => {
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');

        component.startEditAnswer(component.answers()[0]);

        expect(component.editingAnswerId()).toBeNull();
        expect(component.editingCommentId()).toBe('post-mine');
      });

      it('does not open a comment edit while an answer is being saved', async () => {
        const host = await load();
        component.startEditAnswer(component.answers()[0]);
        component.isUpdatingAnswer.set(true);

        chooseFromMenu(host, 'post-mine', 'Editar');

        expect(component.editingCommentId()).toBe('');
        expect(component.editingAnswerId()).toBe('answer-1');
        expect(toastService.info).toHaveBeenCalledWith(
          'Esperá a que termine de guardarse la edición actual.',
        );
      });

      it('does not open an answer edit while a comment is being saved', async () => {
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.isUpdatingComment.set(true);

        component.startEditAnswer(component.answers()[0]);

        expect(component.editingAnswerId()).toBeNull();
        expect(component.editingCommentId()).toBe('post-mine');
        expect(toastService.info).toHaveBeenCalledWith(
          'Esperá a que termine de guardarse la edición actual.',
        );
      });

      it('drops the edit when the comment is gone after the thread reloads', async () => {
        const host = await load();
        chooseFromMenu(host, 'post-mine', 'Editar');
        component.commentEditDraft.set('Texto nuevo');
        communityService.getPostThread.mockReturnValue(
          of({ ...thread, comments: [comment('post-theirs', 'user-other', null)] }),
        );

        component.loadThread();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.editingCommentId()).toBe('');
        expect(component.hasUnsavedWork()).toBe(false);
      });
    });
  });

  describe('resolution badge in the header', () => {
    const load = async (post: PostDetail): Promise<void> => {
      communityService.getPostThread.mockReturnValue(of(post));
      fixture = TestBed.createComponent(ThreadPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    const badgeTexts = (): string[] =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.badges-row generic-badge'),
      ).map(badge => badge.textContent?.replace(/\s+/g, ' ').trim() ?? '');
    const resolution = (overrides: Partial<PostDetail> = {}): PostDetail => ({
      ...mockPost,
      postType: 'CHALLENGE_RESOLUTION',
      isFeatured: false,
      ...overrides,
    });

    it.each(['OPEN', 'ANSWERED', 'SOLVED'] as const)(
      'shows «Resolución» and no status badge for a %s resolution',
      async status => {
        await load(resolution({ status }));

        expect(badgeTexts()).toEqual(['community.feed.card.resolution']);
      },
    );

    it.each([
      ['CLOSED', 'community.thread.status.CLOSED'],
      ['LOCKED', 'Cerrada'],
      ['DUPLICATE', 'Duplicada'],
      ['HIDDEN', 'community.thread.status.HIDDEN'],
    ] as const)('keeps the moderation status %s next to «Resolución»', async (status, label) => {
      await load(resolution({ status }));

      expect(badgeTexts()).toEqual(['community.feed.card.resolution', label]);
    });

    it('keeps the validated badge of a validated resolution', async () => {
      await load(resolution({ isTeacherValidated: true }));

      expect(badgeTexts()).toEqual(['community.feed.card.resolution', 'Validada por el docente']);
    });

    it('leaves the header of a question as it was', async () => {
      await load({ ...mockPost, isFeatured: true, isTeacherValidated: true, status: 'OPEN' });

      expect(badgeTexts()).toEqual(['Abierta', 'Destacada', 'Validada por el docente']);
    });
  });
});
