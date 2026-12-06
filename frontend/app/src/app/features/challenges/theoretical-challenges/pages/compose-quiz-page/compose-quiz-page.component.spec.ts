import { Location } from '@angular/common';
import {
  HttpErrorResponse,
  HttpHeaders,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Component, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By, Title } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  provideRouter,
  Router,
  RouterStateSnapshot,
} from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../../core/auth/auth.service';
import { unsavedChangesGuard } from '../../../../../core/guards/unsaved-changes.guard';
import { providePermissionsFromAuthRole } from '../../testing-permissions';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import {
  EditableContent,
  EditContentRequest,
  TeacherContent,
} from '../../data-access/content-catalog.models';
import { ContentCatalogService } from '../../data-access/content-catalog.service';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { ChallengesService } from '../../../data-access/challenges.service';
import { ItemCategory } from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import {
  EditImpactPreview,
  TheoryItem,
  TheoryItemImpact,
  TheoryItemRequest,
  TheoryItemSummary,
} from '../../data-access/theory-bank.models';
import { TheoryBankService } from '../../data-access/theory-bank.service';
import {
  NOT_AUTHORED_TYPES,
  QUIZ_QUESTION_TYPES,
} from '../../ui/quiz-composer/quiz-composer.models';
import { QuizScoreFooterComponent } from '../../ui/quiz-composer/quiz-score-footer.component';
import { AiQuizDialogComponent } from '../../ui/ai-quiz-dialog/ai-quiz-dialog.component';
import { TheoryItemFormComponent } from '../../ui/theory-item-form/theory-item-form.component';
import { provideOpenAnswerRubricStub } from '../../ui/open-answer-criterion/open-answer-criterion.testing';
import { AiQuizDraft, AiQuizResult } from '../../data-access/ai-quiz.rules';
import { ChallengeAudiencePickerComponent } from '../../ui/challenge-audience-picker/challenge-audience-picker.component';
import { BANK_SEARCH_DEBOUNCE_MS, ComposeQuizPageComponent } from './compose-quiz-page.component';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';

const challengeId = '11111111-1111-4111-8111-111111111111';
/** HU111: the course the challenge is opened from, where new questions of the bank land. */
const courseCohortId = '22222222-2222-4222-8222-222222222222';
/** The categories of the course the stub of the category service answers with. */
const courseCategories = signal<ItemCategory[]>([]);
const otherChallengeId = '22222222-2222-4222-8222-222222222222';
const bankEndpoint = '/api/theoretical-challenge/items';
const firstQuestion: TheoryItemSummary = {
  itemId: 1,
  itemVersionId: 10,
  versionNumber: 2,
  statement: '¿Cuál es la complejidad de la búsqueda binaria?',
  type: 'MULTIPLE_CHOICE',
  authorId: 'teacher-1',
  totalVersions: 2,
  usedInContents: 0,
  createdAt: '2026-10-01T10:00:00',
};
const secondQuestion: TheoryItemSummary = {
  ...firstQuestion,
  itemId: 2,
  itemVersionId: 20,
  statement: 'TCP es orientado a conexión.',
  type: 'TRUE_FALSE',
};
const thirdQuestion: TheoryItemSummary = {
  ...firstQuestion,
  itemId: 4,
  itemVersionId: 40,
  statement: 'UDP garantiza el orden.',
  type: 'TRUE_FALSE',
};
const firstDetail: TheoryItem = {
  ...firstQuestion,
  payload: { options: ['O(log n)', 'O(n)'], multipleAnswers: false },
  criterion: { correctIndex: 0 },
};
const savedDetail: TheoryItem = {
  ...firstDetail,
  itemId: 7,
  itemVersionId: 70,
  type: 'TRUE_FALSE',
  statement: 'HTTP no guarda estado.',
  payload: {},
  criterion: { correctValue: true },
};

@Component({ template: '' })
class QuizListStubComponent {}

/** A page that embeds the composer and puts its own control at the start of the questions head. */
@Component({
  imports: [ComposeQuizPageComponent],
  template: `
    <app-compose-quiz-page [embedded]="true">
      <span quizHeadStart class="head-probe">Armar ahora</span>
    </app-compose-quiz-page>
  `,
})
class EmbeddingHostComponent {}

describe('ComposeQuizPageComponent', () => {
  let fixture: ComponentFixture<ComposeQuizPageComponent>;
  let page: ComposeQuizPageComponent;
  let element: HTMLElement;
  let http: HttpTestingController;
  let router: Router;
  let conflictsResource: ReturnType<typeof vi.fn>;
  let compose: ReturnType<typeof vi.fn>;
  let reload: ReturnType<typeof vi.fn>;
  let loadForEdit: ReturnType<typeof vi.fn>;
  let update: ReturnType<typeof vi.fn>;
  let getItem: ReturnType<typeof vi.fn>;
  let createItem: ReturnType<typeof vi.fn>;
  let getCohortById: ReturnType<typeof vi.fn>;
  let findOrCreateByName: ReturnType<typeof vi.fn>;
  let updateItem: ReturnType<typeof vi.fn>;
  let previewImpact: ReturnType<typeof vi.fn>;
  let previewEditsImpact: ReturnType<typeof vi.fn>;
  /** HU51: the authoring link of the page; a test swaps its snapshot to reuse the page elsewhere. */
  const route = {
    snapshot: { queryParamMap: convertToParamMap({}) },
    // The page reads the query params reactively: they follow the snapshot each spec sets up.
    get queryParamMap() {
      return of(this.snapshot.queryParamMap);
    },
    // The criterion field of an open question reads the course from the route (it has none here).
    pathFromRoot: [{ paramMap: of(convertToParamMap({})) }],
  };
  /** HU51: what the backend answers for an edit that changes no grade. */
  const erratum: TheoryItemImpact = {
    editClassification: 'ERRATUM',
    estimatedSubmissions: 0,
    requeuedAnswers: 0,
    affectedContents: [],
  };
  /** Fase 5.3.6: what the backend answers for the deliveries a recalculating edit changes; none here. */
  const noStudents: EditImpactPreview = {
    increased: 0,
    decreased: 0,
    unchanged: 0,
    passedToFailed: null,
    failedToPassed: null,
    incompatibleCount: 0,
    manualTotalCount: 0,
    students: [],
  };
  let fetchAll: ReturnType<typeof vi.fn>;
  /** HU123: whether the course the composer writes for has AI; off unless a test says otherwise. */
  let courseAiEnabled: boolean;
  /** The challenges of the professor, which the composer looks its own up in. */
  let authoredCatalog: Record<string, unknown>[];

  beforeEach(async () => {
    conflictsResource = vi.fn(() => ({ value: () => [], hasValue: () => true, reload: vi.fn() }));
    compose = vi
      .fn()
      .mockReturnValue(of({ contentId: 'content-1', totalPoints: 100, correction: 'IMMEDIATE' }));
    reload = vi.fn();
    loadForEdit = vi.fn();
    update = vi
      .fn()
      .mockReturnValue(of({ contentId: 'content-2', totalPoints: 100, correction: 'IMMEDIATE' }));
    getItem = vi.fn().mockReturnValue(of(firstDetail));
    createItem = vi.fn().mockReturnValue(of(savedDetail));
    getCohortById = vi.fn((id: string) =>
      of({ id, name: 'Programación IV', courseBaseName: 'Programación IV', code: '101' }),
    );
    // The category named after the course: the stub answers with one that already exists.
    findOrCreateByName = vi.fn().mockReturnValue(of(77));
    updateItem = vi.fn().mockReturnValue(of({ ...firstDetail, itemVersionId: 11 }));
    previewImpact = vi.fn().mockReturnValue(of(erratum));
    previewEditsImpact = vi.fn().mockReturnValue(of(noStudents));
    fetchAll = vi.fn().mockReturnValue(of([firstQuestion, secondQuestion]));
    courseAiEnabled = false;
    authoredCatalog = [];
    await TestBed.configureTestingModule({
      imports: [ComposeQuizPageComponent],
      providers: [
        provideRouter([
          { path: 'challenges/theoretical/quizzes', component: QuizListStubComponent },
        ]),
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        {
          provide: CoursesService,
          useValue: { getCohortById },
        },
        ...provideOpenAnswerRubricStub(),
        {
          provide: ContentCatalogService,
          useValue: {
            compose,
            reload,
            loadForEdit,
            update,
            pointsImpact: vi.fn(() => of({ affectedCount: 0 })),
            updatePoints: vi.fn(() => of({ contentId: 'content-1' })),
            conflictsResource,
            deactivationCheck: vi.fn(() => of({ allowed: true })),
          },
        },
        { provide: ManualCorrectionService, useValue: { settle: vi.fn(() => of({})) } },
        {
          provide: AuthService,
          useValue: { currentUser: signal({ id: 'teacher-1', role: 'PROFESSOR' }) },
        },
        providePermissionsFromAuthRole(),
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal({ id: courseCohortId }),
            canWrite: signal(true),
            membership: signal(null),
            isLoading: signal(false),
            error: signal(null),
            loadCohort: vi.fn(),
          },
        },
        {
          provide: ChallengesService,
          useValue: {
            getChallengeResource: () => ({
              value: () => ({ status: 'PUBLISHED' }),
              hasValue: () => true,
              reload: vi.fn(),
            }),
            getCatalogResource: () => ({
              value: () => ({ content: authoredCatalog }),
              hasValue: () => true,
            }),
            updateChallengeStatus: vi.fn(() => of({})),
          },
        },
        {
          provide: TheoryBankService,
          useValue: {
            getItem,
            createItem,
            updateItem,
            fetchAll,
            previewImpact,
            previewEditsImpact,
          },
        },
        { provide: ActivatedRoute, useValue: route },
        {
          provide: ItemCategoryService,
          useValue: {
            categories: {
              value: () => courseCategories(),
              hasValue: (): boolean => true,
              isLoading: (): boolean => false,
              error: (): undefined => undefined,
            },
            useCourse: vi.fn(),
            findOrCreateByName,
          },
        },
      ],
    }).compileComponents();
    // The roadmap of a course opens the composer with the course in the query (HU111).
    route.snapshot = { queryParamMap: convertToParamMap({ courseCohortId }) };
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    // The roadmap of a course opens the composer with the course in the query (HU111).
    await router.navigateByUrl(`/challenges/theoretical/quizzes?courseCohortId=${courseCohortId}`);
    fixture = TestBed.createComponent(ComposeQuizPageComponent);
    page = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    vi.useRealTimers();
    try {
      // HU123: every opening of the editor reads its course. The specs about that read answer it
      // with answerCourse() and check when it happens; the rest open the editor for other reasons,
      // so their pending read is answered here instead of in each one of them.
      for (const request of courseRequests()) {
        request.flush({ id: courseCohortId, ai_enabled: courseAiEnabled });
      }
      // The audience picker of a new challenge reads the groups and the students of its cohort.
      for (const request of http.match(req =>
        /\/course-cohorts\/[^/]+\/(groups|participants)/.test(req.url),
      )) {
        // A request of a picker already left the review is cancelled: nothing to answer.
        if (!request.cancelled) {
          request.flush(request.request.url.includes('/groups') ? [] : { content: [] });
        }
      }
      // The stored audience of a saved quiz is read when it opens: everyone, unless a spec answers it.
      for (const request of http.match(
        req =>
          req.method === 'GET' &&
          req.url.endsWith('/audience') &&
          req.url.includes('/by-challenge/'),
      )) {
        request.flush({ mode: 'ALL', groups: [], students: [], updatedBy: null, updatedAt: null });
      }
      http.verify();
    } finally {
      fixture?.destroy();
      TestBed.resetTestingModule();
    }
  });

  /** HU123: the reads of the course the editor makes each time it opens. */
  function courseRequests(): TestRequest[] {
    return http.match(candidate =>
      candidate.url.endsWith(`/course/course-cohorts/${courseCohortId}`),
    );
  }

  /**
   * HU123: answers the pending reads of the course.
   * @returns the requests it answered
   */
  async function answerCourse(aiEnabled = courseAiEnabled): Promise<TestRequest[]> {
    TestBed.tick();
    const requests = courseRequests();
    for (const request of requests) {
      request.flush({ id: courseCohortId, ai_enabled: aiEnabled });
    }
    // The resource settles after the response, on the next turn.
    await fixture.whenStable();
    TestBed.tick();
    fixture.detectChanges();
    return requests;
  }

  it('names the page with the challenge title handed over, or the screen name without one', async () => {
    fixture.componentRef.setInput('challengeId', 'handover-1');
    // The page reads its course when it opens (HU123): unanswered, the app never settles.
    await answerCourse();

    // No hand-over (direct visit or refresh): the screen keeps its own name.
    expect(page.headingTitle()).toBe('Mi cuestionario');

    const location = TestBed.inject(Location);
    const getState = vi.spyOn(location, 'getState').mockReturnValue({
      challenge: {
        id: 'handover-2',
        title: 'Paradigmas de programación',
        type: 'THEORETICAL',
        difficulty: 'MEDIUM',
        retries: 3,
        approvalThreshold: 70,
        currentVersion: 1,
      },
    });
    try {
      fixture.componentRef.setInput('challengeId', 'handover-2');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(page.headingTitle()).toBe('Paradigmas de programación');
      expect(element.textContent).toContain('Paradigmas de programación');
      expect(TestBed.inject(Title).getTitle()).toBe('Paradigmas de programación');
    } finally {
      getState.mockRestore();
    }
  });

  it('reads the hand-over again when a new one reaches the same challenge id', async () => {
    fixture.componentRef.setInput('challengeId', 'handover-1');
    await answerCourse();
    expect(page.headingTitle()).toBe('Mi cuestionario');

    // The same challenge, handed over again with a different title: the navigation replaces the
    // router state, and the heading must follow it instead of keeping the previous reading.
    await router.navigate(['/challenges/theoretical/quizzes'], {
      state: {
        challenge: {
          id: 'handover-1',
          title: 'Paradigmas de programación',
          type: 'THEORETICAL',
          difficulty: 'MEDIUM',
          retries: 3,
          approvalThreshold: 70,
          currentVersion: 1,
        },
      },
    });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(page.headingTitle()).toBe('Paradigmas de programación');
  });

  it('leaves the composer through the bar when the professor asks to exit', () => {
    fixture.detectChanges();
    const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    element.querySelector<HTMLButtonElement>('.exit-button button')!.click();

    // Without a challenge to go back to, the way out is the course that opened the composer.
    expect(navigateByUrl).toHaveBeenCalledWith(`/courses/${courseCohortId}/general`);
  });

  /** The page reads the course it composes for once, to offer the AI quiz only where the course allows AI. */
  function answerPageCourse(): void {
    for (const request of courseRequests()) {
      request.flush({ id: courseCohortId, ai_enabled: courseAiEnabled });
    }
  }

  function flushBank(items: TheoryItemSummary[], page = 0, total = items.length): void {
    const request = http.expectOne(candidate => candidate.url === bankEndpoint);
    expect(request.request.params.get('page')).toBe(String(page));
    request.flush({
      content: items,
      page,
      size: 10,
      total_elements: total,
      total_pages: Math.ceil(total / 10),
    });
    TestBed.tick();
  }

  async function start(
    items: TheoryItemSummary[] = [firstQuestion, secondQuestion],
  ): Promise<void> {
    fixture.componentRef.setInput('challengeId', challengeId);
    // The bank is fetched only while its drawer is open; most specs work with it at hand.
    page.bankOpen.set(true);
    fixture.detectChanges();
    TestBed.tick();
    flushBank(items);
    answerPageCourse();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** The form of the type being written; the forms of the other types stay, hidden. */
  function editorForm(): TheoryItemFormComponent {
    fixture.detectChanges();
    return fixture.debugElement
      .queryAll(By.directive(TheoryItemFormComponent))
      .map(debug => debug.componentInstance as TheoryItemFormComponent)
      .find(form => form.type() === page.editor()?.type)!;
  }

  /** Writes a new open answer question through the editor drawer. */
  async function createOpenAnswer(statement: string): Promise<void> {
    page.openNewQuestion();
    page.chooseNewType('OPEN_ANSWER');
    await answerCourse();
    const form = editorForm();
    form.statement.set(statement);
    form.openInstructions.set('Justificá tu respuesta.');
    page.confirmEditor();
    fixture.detectChanges();
  }

  const points = (): string[] => page.selected().map(selection => selection.pointsInput);

  describe('creating from the bank drawer', () => {
    it('keeps the question that the bank refused and puts it back in the editor', async () => {
      createItem.mockReturnValueOnce(throwError(() => new Error('400')));
      await start();
      page.bankOpen.set(true);
      page.createFromBank();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      const form = editorForm();
      form.statement.set('Se pierde si falla.');
      form.openInstructions.set('Justificá tu respuesta.');
      page.confirmEditor();
      fixture.detectChanges();

      expect(page.selected()).toEqual([]);
      expect(page.bankCreateError()).toContain('Se pierde si falla.');
      expect(page.bankFailed()?.request.statement).toBe('Se pierde si falla.');

      page.recoverFailedQuestion();
      await answerCourse();

      expect(page.bankCreateError()).toBe('');
      expect(page.bankFailed()).toBeNull();
      expect(page.editor()).toMatchObject({ key: null, intoBank: true, type: 'OPEN_ANSWER' });
      expect(editorForm().statement()).toBe('Se pierde si falla.');
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
    });

    it('reopens the editor with the question when the bank refuses it after it was closed, with no success toast', async () => {
      createItem.mockReturnValueOnce(throwError(() => new Error('400')));
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      const failure = vi.spyOn(TestBed.inject(ToastService), 'error');
      await start();
      page.bankOpen.set(true);
      page.createFromBank();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      const form = editorForm();
      form.statement.set('Se pierde si falla.');
      form.openInstructions.set('Justificá tu respuesta.');
      page.confirmEditor();
      fixture.detectChanges();

      expect(page.selected()).toEqual([]);
      expect(page.editor()).toMatchObject({ key: null, intoBank: true, type: 'OPEN_ANSWER' });
      expect(editorForm().statement()).toBe('Se pierde si falla.');
      expect(page.bankCreateError()).toContain('Se pierde si falla.');
      expect(element.querySelector('generic-callout[tone="danger"]')).not.toBeNull();
      expect(failure).toHaveBeenCalledWith(page.bankCreateError());
      expect(success).not.toHaveBeenCalled();
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
    });

    it('HU110 - drops the filter of a deleted category, or of one of its subcategories, and reloads the bank', async () => {
      await start();
      page.bankOpen.set(true);
      page.onCategoryChange('8');
      TestBed.tick();
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );

      page.onCategoryDeleted([7, 8]);
      TestBed.tick();

      expect(page.bankCategory()).toBeUndefined();
      expect(page.bankPage()).toBe(0);
      const reads = http.match(candidate => candidate.url === bankEndpoint);
      expect(reads.length).toBeGreaterThan(0);
      expect(reads.every(read => !read.request.params.has('categoryId'))).toBe(true);
      reads.forEach(read =>
        read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
      );
    });

    it('HU110 - keeps the filter when the category deleted is another one', async () => {
      await start();
      page.bankOpen.set(true);
      page.onCategoryChange('9');
      TestBed.tick();
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );

      page.onCategoryDeleted([7, 8]);
      TestBed.tick();

      expect(page.bankCategory()).toBe('9');
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
    });

    it('opens the panel of the categories from the bank drawer', () => {
      page.bankOpen.set(true);
      fixture.detectChanges();

      expect(page.categoriesOpen()).toBe(false);
      page.categoriesOpen.set(true);
      fixture.detectChanges();

      expect(page.categoriesOpen()).toBe(true);
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
    });

    /** Writes one question into the bank from the drawer with the categories given, and returns its request. */
    async function createInBankWith(categoryIds: number[]): Promise<{ categoryIds?: number[] }> {
      await start();
      page.bankOpen.set(true);
      page.createFromBank();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set('Con categorías.');
      editorForm().openInstructions.set('Justificá.');
      page.bankCategoryIds.set(categoryIds);
      page.confirmEditor();
      fixture.detectChanges();
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
      return createItem.mock.calls[0][0] as { categoryIds?: number[] };
    }

    it('leaves the category picker out of a new bank question when the course has no categories', async () => {
      courseCategories.set([]);
      await start();
      page.bankOpen.set(true);
      page.createFromBank();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      fixture.detectChanges();

      expect(page.editor()?.intoBank).toBe(true);
      expect(element.querySelector('app-item-category-picker')).toBeNull();
    });

    it('HU110 - creates the question in the categories chosen and empties the choice for the next', async () => {
      const request = await createInBankWith([7, 8]);

      expect(request.categoryIds).toEqual([7, 8]);
      expect(page.bankCategoryIds()).toEqual([]);
    });

    it('HU110 - creates the question without a category when none is chosen', async () => {
      const request = await createInBankWith([]);

      expect(request.categoryIds).toBeUndefined();
    });

    it('creates the question in the bank at once, adds it to the quiz and closes the editor', async () => {
      await start();
      page.bankOpen.set(true);

      page.createFromBank();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      const form = editorForm();
      form.statement.set('Pregunta del banco.');
      form.openInstructions.set('Justificá tu respuesta.');
      page.confirmEditor();
      fixture.detectChanges();

      expect(createItem).toHaveBeenCalledTimes(1);
      const [request, cohort] = createItem.mock.calls[0] as [{ inBank?: boolean }, string];
      expect(cohort).toBe(courseCohortId);
      expect(request.inBank).toBeUndefined();
      // "Agregar al cuestionario" closes the editor; the success is a toast, not a line in the editor.
      expect(page.editor()).toBeNull();
      expect(page.bankOpen()).toBe(true);
      expect(page.bankCreating()).toBe(0);
      expect(page.bankAdded()).toBe('');
      expect(page.selected().map(selection => selection.kind)).toEqual(['bank']);
      // The drawer reads the bank while it is open, and again once the question is saved.
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );
    });
  });

  describe('workspace', () => {
    it('starts on the questions, with no game mode step before them', async () => {
      fixture.componentRef.setInput('challengeId', challengeId);
      fixture.detectChanges();
      TestBed.tick();
      answerPageCourse();
      await fixture.whenStable();
      fixture.detectChanges();

      // The bank is not asked for until its drawer opens.
      http.expectNone(request => request.url === bankEndpoint);
      expect(page.step()).toBe('compose');
      expect(page.stepIndex()).toBe(0);
      expect(page.stepperSteps().map(item => item.id)).toEqual(['compose', 'review']);
      expect(element.querySelector('.quiz-panel')).not.toBeNull();
      expect(element.querySelector('app-quiz-mode-step')).toBeNull();
      expect(element.textContent).not.toContain('Modo de juego');
      expect(element.querySelector('.page-title .back-button')).toBeNull();
    });

    it('opens the review only when the quiz can be saved, and saves from there', async () => {
      await start();
      page.goToStep(1);
      expect(page.step()).toBe('compose');

      page.addItem(firstQuestion);
      page.goToStep(1);
      fixture.detectChanges();

      expect(page.step()).toBe('review');
      expect(element.querySelector('.review-list')?.textContent).toContain(firstQuestion.statement);
      expect(element.querySelector('.review-facts')?.textContent).toContain('100,00 / 100,00');
      [...element.querySelectorAll<HTMLElement>('.review-actions generic-button')]
        .find(button => button.textContent?.includes('Guardar cuestionario'))
        ?.querySelector('button')
        ?.click();
      expect(compose).toHaveBeenCalled();
    });

    it('offers the audience picker on the review of a new challenge of a cohort', async () => {
      await start();
      page.addItem(firstQuestion);
      page.goToStep(1);
      fixture.detectChanges();

      expect(element.querySelector('app-challenge-audience-picker')).not.toBeNull();
    });

    it('shows the audience already picked when the review step is opened again', async () => {
      await start();
      page.addItem(firstQuestion);
      page.goToStep(1);
      fixture.detectChanges();
      page.onAudienceChange({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
      page.goToStep(0);
      fixture.detectChanges();
      page.goToStep(1);
      fixture.detectChanges();

      const picker = fixture.debugElement.query(By.directive(ChallengeAudiencePickerComponent))
        .componentInstance as ChallengeAudiencePickerComponent;
      expect(picker.mode()).toBe('RESTRICTED');
      expect(picker.groupIds()).toEqual(['g-1']);
    });

    it('writes the audience of the quiz just saved, and leaves once it is written', async () => {
      await start();
      page.addItem(firstQuestion);
      page.goToStep(1);
      page.onAudienceChange({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
      page.save();

      const put = http.expectOne(
        req => req.method === 'PUT' && req.url.endsWith(`/by-challenge/${challengeId}/audience`),
      );
      expect(put.request.body).toEqual({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
      put.flush({ mode: 'RESTRICTED', groups: [], students: [], updatedBy: null, updatedAt: null });

      expect(page.audienceSaveFailed()).toBe(false);
      expect(compose).toHaveBeenCalledTimes(1);
    });

    it('keeps the page without saving the quiz again when the audience write fails', async () => {
      await start();
      page.addItem(firstQuestion);
      page.goToStep(1);
      page.onAudienceChange({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
      page.save();

      http
        .expectOne(
          req => req.method === 'PUT' && req.url.endsWith(`/by-challenge/${challengeId}/audience`),
        )
        .flush('boom', { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      expect(page.audienceSaveFailed()).toBe(true);
      expect(compose).toHaveBeenCalledTimes(1);
    });

    it('always composes in the classic view: the student picks the view (HU97)', async () => {
      await start();
      page.addItem(firstQuestion);
      page.save();

      expect(element.querySelector('app-presentation-mode-picker')).toBeNull();
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [{ itemVersionId: 10, order: 1, points: 100 }],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    it('shuffles the questions keeping their points, and shows them as cards or lines', async () => {
      await start([firstQuestion, secondQuestion]);
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      const random = vi.spyOn(Math, 'random').mockReturnValue(0);

      page.shuffleQuestions();
      random.mockRestore();

      expect(page.selected().map(selection => [selection.key, selection.pointsInput])).toEqual([
        ['bank-20', '50,00'],
        ['bank-10', '50,00'],
      ]);
      page.listView.set('cards');
      fixture.detectChanges();
      expect(element.querySelector('.question-list.is-grid')).not.toBeNull();
      expect(element.querySelectorAll('li.is-compact').length).toBe(2);
    });

    it('shows the empty quiz and the bank in its drawer, on step 2 of the stepper', async () => {
      await start();

      expect(element.querySelector('generic-drawer app-quiz-bank-panel')).not.toBeNull();
      expect(element.querySelector('.quiz-panel')).not.toBeNull();
      expect(page.stepIndex()).toBe(0);
      expect(page.stepperSteps().map(item => [item.id, item.locked])).toEqual([
        ['compose', false],
        ['review', true],
      ]);
      expect(element.textContent).toContain('Banco de preguntas');
      expect(element.textContent).toContain(firstQuestion.statement);
      expect(element.textContent).toContain('Tu cuestionario está vacío');
      expect(element.textContent).not.toContain('Cohorte');
    });

    it('filters the bank by each of the fifteen question types', async () => {
      await start();

      expect(page.typeOptions().map(option => option.value)).toEqual([
        'ALL',
        ...QUIZ_QUESTION_TYPES,
      ]);
      expect(QUIZ_QUESTION_TYPES.length).toBe(15);

      page.onTypeChange('UNKNOWN');
      expect(page.bankType()).toBeUndefined();
    });

    it('offers the types written by hand and leaves out the ones coming soon, not disabled', async () => {
      await start();

      const choices = page.questionTypeChoices();
      expect(choices.map(choice => choice.type)).toEqual(
        QUIZ_QUESTION_TYPES.filter(type => !NOT_AUTHORED_TYPES.has(type)),
      );

      page.openNewQuestion();
      fixture.detectChanges();
      const picker = element.querySelector('app-question-type-picker')?.textContent ?? '';
      for (const type of NOT_AUTHORED_TYPES) {
        expect(picker).not.toContain(page.typeLabel(type));
      }
      expect(picker).not.toContain('Próximamente');

      page.chooseNewType('DRAG_AND_DROP_IMAGE');
      expect(page.editor()?.type).toBeNull();
      page.chooseNewType('TRUE_FALSE');
      expect(page.editor()?.type).toBe('TRUE_FALSE');
    });

    it('searches the bank once the professor stops typing, without a search button', async () => {
      await start();
      vi.useFakeTimers();

      page.onBankSearchInput('bin');
      page.onBankSearchInput('binaria');
      TestBed.tick();
      http.expectNone(request => request.url === bankEndpoint);

      vi.advanceTimersByTime(BANK_SEARCH_DEBOUNCE_MS);
      TestBed.tick();
      const request = http.expectOne(candidate => candidate.url === bankEndpoint);
      expect(request.request.params.get('q')).toBe('binaria');
      request.flush({ content: [firstQuestion], page: 0, size: 10, total_elements: 1 });
    });

    it('filters by type from the first page and clears every filter at once', async () => {
      await start();
      page.goToBankPage(1);
      TestBed.tick();
      flushBank([], 1, 12);

      page.onTypeChange('SHORT_ANSWER');
      TestBed.tick();
      const filtered = http.expectOne(candidate => candidate.url === bankEndpoint);
      expect(filtered.request.params.get('type')).toBe('SHORT_ANSWER');
      expect(filtered.request.params.get('page')).toBe('0');
      filtered.flush({ content: [secondQuestion], page: 0, size: 10, total_elements: 1 });
      expect(page.bankHasFilters()).toBe(true);

      page.clearBankFilters();
      TestBed.tick();
      flushBank([firstQuestion, secondQuestion]);
      expect(page.bankHasFilters()).toBe(false);
    });

    it('keeps the bank readable while its request is in error', async () => {
      fixture.componentRef.setInput('challengeId', challengeId);
      page.bankOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      http
        .expectOne(request => request.url === bankEndpoint)
        .flush('unavailable', { status: 500, statusText: 'Server Error' });
      answerPageCourse();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(page.pageItems()).toEqual([]);
      expect(page.bankIsEmpty()).toBe(false);
      expect(element.textContent).toContain('No pudimos cargar el banco de preguntas.');
    });
  });

  describe('bank paging', () => {
    it('keeps the first question on screen when the list fits another number of rows', async () => {
      fixture.componentRef.setInput('challengeId', challengeId);
      page.bankOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      flushBank([firstQuestion], 0, 100);
      answerPageCourse();
      await fixture.whenStable();
      // The panel has measured its list already: the rows it fits are the starting size.
      const rows = page.bankPageSize();
      page.goToBankPage(3);
      TestBed.tick();
      flushBank([secondQuestion], 3, 100);
      await fixture.whenStable();

      // The first question of page 3 is the item 3 * rows; at twice the rows it opens page 1.
      page.onBankFit(2 * rows);
      TestBed.tick();
      const request = http.expectOne(candidate => candidate.url === bankEndpoint);
      expect(request.request.params.get('page')).toBe('1');
      expect(request.request.params.get('size')).toBe(String(2 * rows));
      request.flush({ content: [thirdQuestion], page: 1, size: 2 * rows, total_elements: 100 });
      TestBed.tick();
    });
  });

  describe('adding questions', () => {
    it('adds a bank question once and marks it as added', async () => {
      await start();

      page.addItem(firstQuestion);
      page.addItem(firstQuestion);

      expect(page.selected().length).toBe(1);
      expect(page.bankRows()[0].added).toBe(true);
      expect(page.bankRows()[1].added).toBe(false);
    });

    it('adds the marked bank questions together, in the order they were marked', async () => {
      await start();

      page.onBankCheck(secondQuestion, true);
      page.onBankCheck(firstQuestion, true);
      page.addChecked();

      expect(page.selected().map(selection => selection.key)).toEqual(['bank-20', 'bank-10']);
      expect(page.bankChecked().size).toBe(0);
    });

    it('closes the bank once a single question is added', async () => {
      await start();
      page.bankOpen.set(true);

      page.addItem(firstQuestion);

      expect(page.selected().length).toBe(1);
      expect(page.bankOpen()).toBe(false);
    });

    it('keeps the bank open while other questions are marked, and closes it on confirming them', async () => {
      await start();
      page.bankOpen.set(true);
      page.onBankCheck(secondQuestion, true);

      page.addItem(firstQuestion);
      expect(page.bankOpen()).toBe(true);

      page.addChecked();
      expect(page.selected().map(selection => selection.key)).toEqual(['bank-10', 'bank-20']);
      expect(page.bankOpen()).toBe(false);
    });

    it('loads the detail of a bank question only when its preview opens', async () => {
      await start();
      expect(getItem).not.toHaveBeenCalled();

      page.onPreviewChange(firstQuestion, true);

      expect(getItem).toHaveBeenCalledWith(1);
      expect(page.bankRows()[0].preview).toEqual(firstDetail);
    });

    it('shows a preview error without touching the quiz', async () => {
      await start();
      getItem.mockReturnValue(throwError(() => new Error('offline')));
      page.addItem(firstQuestion);

      page.onPreviewChange(firstQuestion, true);

      expect(page.bankRows()[0].previewError).toBe(true);
      expect(page.selected().length).toBe(1);
    });

    it('lets the review and the editor try again when a bank question fails to load', async () => {
      await start();
      getItem.mockReturnValue(throwError(() => new Error('offline')));
      page.addItem(firstQuestion);

      page.toggleDetail('bank-10');
      expect(page.reviewDetails().get('bank-10')).toMatchObject({ loading: false, error: true });

      page.editQuestion('bank-10');
      expect(page.editorLoadFailed()).toBe(true);
      expect(page.editorReady()).toBe(false);

      getItem.mockReturnValue(of(firstDetail));
      page.retryPreview('bank-10');
      expect(page.reviewDetails().get('bank-10')).toMatchObject({ loading: false, error: false });
      expect(page.editorLoadFailed()).toBe(false);
      expect(page.editorReady()).toBe(true);
    });

    it('summarizes a chosen question with code by its text alone', async () => {
      await start([{ ...firstQuestion, statement: '¿Qué imprime?\n```js\nconsole.log(1)\n```' }]);

      page.addItem(page.pageItems()[0]);

      expect(page.questionRows()[0].statement).toBe('¿Qué imprime?');
    });

    it('reorders questions by keyboard and drag', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      fixture.detectChanges();

      page.moveWithKeyboard(new KeyboardEvent('keydown'), 0, 1);
      expect(page.selected().map(selection => selection.key)).toEqual(['bank-20', 'bank-10']);

      page.dropQuestion({ previousIndex: 1, currentIndex: 0 } as never);
      expect(page.selected().map(selection => selection.key)).toEqual(['bank-10', 'bank-20']);
    });
  });

  describe('points', () => {
    it('shares the full score out evenly as questions come and go', async () => {
      await start([firstQuestion, secondQuestion, thirdQuestion]);

      page.addItem(firstQuestion);
      expect(points()).toEqual(['100,00']);

      page.addItem(secondQuestion);
      page.addItem(thirdQuestion);
      expect(points()).toEqual(['33,33', '33,33', '33,33']);
      expect(page.totalLabel()).toBe('100,00');
      expect(page.canSave()).toBe(true);

      page.removeSelection('bank-20');
      expect(points()).toEqual(['50,00', '50,00']);
    });

    it('gives a quiz of one question its full score', async () => {
      await start([firstQuestion]);
      page.addItem(firstQuestion);

      expect(points()).toEqual(['100,00']);
    });

    it('has no points to type: the row only shows the share, with no lock nor custom value', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      fixture.detectChanges();

      expect(page.questionRows().map(row => row.pointsInput)).toEqual(['50,00', '50,00']);
      expect(element.querySelector('.lock-toggle')).toBeNull();
      expect(element.querySelector('.points-custom')).toBeNull();
      expect(element.querySelector('.split-tool')).toBeNull();
    });
  });

  describe('in the new challenge wizard (Figma 2.8a–f)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('wizard', true);
    });

    it('starts as the empty frame with «Agregar preguntas», red once a question is needed', async () => {
      await start();
      fixture.detectChanges();

      const empty = element.querySelector('.wizard-empty');
      expect(empty?.textContent).toContain('Todavía no agregaste preguntas');
      expect(empty?.querySelector('generic-button')?.textContent).toContain('Agregar preguntas');
      expect(element.querySelector('.head-buttons')).toBeNull();

      fixture.componentRef.setInput('contentMissing', true);
      fixture.detectChanges();
      expect(empty?.classList).toContain('is-missing');
      expect(empty?.textContent).toContain('Agregá al menos una pregunta para poder seguir.');
    });

    /** Writes an open answer in the «Escribir» tab of the panel and adds it to the quiz. */
    async function writeInPanel(statement: string): Promise<void> {
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set(statement);
      editorForm().openInstructions.set('Justificá.');
      page.confirmEditor();
      fixture.detectChanges();
    }

    it('opens the panel on «Escribir» with nothing picked yet (2.11a, 2.11g)', async () => {
      await start();

      page.openAddPanel();
      fixture.detectChanges();

      expect(page.addOpen()).toBe(true);
      expect(page.addTab()).toBe('write');
      expect(page.editor()?.staged).toBe(true);
      expect(page.workspaceEditor()).toBeNull();
      expect(page.pickedLines()).toEqual([]);
    });

    it('swaps the questions for the panel in place, and gives them back on closing', async () => {
      await start();
      const workspace = element.querySelector<HTMLElement>('.workspace')!;

      page.openAddPanel();
      fixture.detectChanges();

      expect(workspace.hidden).toBe(true);
      expect(element.querySelector('generic-drawer app-quiz-add-panel')).toBeNull();
      expect(element.querySelector('app-quiz-add-panel .add-back')).not.toBeNull();

      element.querySelector<HTMLButtonElement>('app-quiz-add-panel .add-back')!.click();
      fixture.detectChanges();

      expect(page.addOpen()).toBe(false);
      expect(workspace.hidden).toBe(false);
      expect(element.querySelector('app-quiz-add-panel')).toBeNull();
    });

    it('adds a written question to the quiz at once, and leaves «Elegidas» to the bank and AI picks', async () => {
      await start();
      page.openAddPanel();

      await writeInPanel('Escrita en el panel.');

      expect(page.selected().map(selection => selection.kind)).toEqual(['draft']);
      expect(page.pickedLines()).toEqual([]);
      // The panel stays open on a blank form, and says the last one went in.
      expect(page.addOpen()).toBe(true);
      expect(page.editor()?.staged).toBe(true);
      expect(page.addedAndNextCount()).toBe(1);

      page.onBankCheck(firstQuestion, true);
      expect(page.pickedLines().map(line => [line.statement, line.origin])).toEqual([
        [firstQuestion.statement, 'bank'],
      ]);

      page.confirmPicked();

      expect(page.selected().map(selection => selection.kind)).toEqual(['draft', 'bank']);
      expect(page.addOpen()).toBe(false);
      expect(page.editor()).toBeNull();
      // A written question is still a unique one: it reaches the backend when the challenge is saved.
      expect(createItem).not.toHaveBeenCalled();
    });

    it('shows the written question in the list when the panel is left', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Visible en la lista.');

      element.querySelector<HTMLButtonElement>('app-quiz-add-panel .add-back')!.click();
      fixture.detectChanges();

      expect(page.addDiscardPending()).toBe(false);
      expect(page.addOpen()).toBe(false);
      expect(page.selected()).toHaveLength(1);
      const rows = element.querySelectorAll('[data-question-position]');
      expect(rows).toHaveLength(1);
      expect(rows[0].textContent).toContain('Visible en la lista.');
    });

    it('adds two written questions in a row, in the order they were written', async () => {
      await start();
      page.openAddPanel();

      await writeInPanel('Primera.');
      await writeInPanel('Segunda.');

      const statements = page
        .selected()
        .map(selection => (selection as { request: { statement: string } }).request.statement);
      expect(statements).toEqual(['Primera.', 'Segunda.']);
      expect(page.pickedLines()).toEqual([]);
    });

    it('counts a written question already added, and enables «Añadir al desafío» with it', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Escrita en el panel.');
      fixture.detectChanges();

      const confirm = element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );
      expect(confirm?.textContent).toContain('Añadir al desafío (1)');
      expect(confirm?.disabled).toBe(false);
    });

    it('counts a written question added first and a bank pick after: 2', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Primero escrita.');
      page.onBankCheck(firstQuestion, true);
      fixture.detectChanges();

      const confirm = element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );
      expect(confirm?.textContent).toContain('Añadir al desafío (2)');
    });

    it('counts a bank pick first and a written question added after: 2', async () => {
      await start();
      page.openAddPanel();
      page.onBankCheck(firstQuestion, true);
      await writeInPanel('Después escrita.');
      fixture.detectChanges();

      const confirm = element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );
      expect(confirm?.textContent).toContain('Añadir al desafío (2)');
    });

    it('counts two written questions added: 2, enabled', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Primera.');
      await writeInPanel('Segunda.');
      fixture.detectChanges();

      const confirm = element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );
      expect(confirm?.textContent).toContain('Añadir al desafío (2)');
      expect(confirm?.disabled).toBe(false);
    });

    it('closes the panel with only added written questions: nothing new, no discard question', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Ya agregada.');
      fixture.detectChanges();

      element
        .querySelector<HTMLButtonElement>(
          'app-quiz-add-panel .add-foot generic-button:last-child button',
        )!
        .click();
      fixture.detectChanges();

      expect(page.addDiscardPending()).toBe(false);
      expect(page.addOpen()).toBe(false);
      expect(page.selected()).toHaveLength(1);
    });

    it('starts from 0 and disabled when the panel is opened again', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Ya agregada.');
      page.closeAdd();
      page.openAddPanel();
      await answerCourse();
      fixture.detectChanges();

      const confirm = element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );
      expect(confirm?.textContent).toContain('Añadir al desafío (0)');
      expect(confirm?.disabled).toBe(true);
    });

    /** Fills the open answer of the «Escribir» tab without adding it: «Añadir al desafío» takes it. */
    async function fillInPanel(statement: string, instructions = 'Justificá.'): Promise<void> {
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set(statement);
      editorForm().openInstructions.set(instructions);
      fixture.detectChanges();
    }

    const footerConfirm = (): HTMLButtonElement | null =>
      element.querySelector<HTMLButtonElement>(
        'app-quiz-add-panel .add-foot generic-button:last-child button',
      );

    it('keeps «Añadir al desafío» off with a blank form and nothing picked', async () => {
      await start();
      page.openAddPanel();
      await answerCourse();
      fixture.detectChanges();

      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (0)');
      expect(footerConfirm()?.disabled).toBe(true);
    });

    it('turns «Añadir al desafío» on, counting 1, when the form holds a complete question', async () => {
      await start();
      page.openAddPanel();
      await fillInPanel('Completa.');

      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (1)');
      expect(footerConfirm()?.disabled).toBe(false);
    });

    it('keeps «Añadir al desafío» off for an open question the AI corrects until its last step', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse(true);
      const form = editorForm();
      form.aiCorrection.set(true);
      form.statement.set('Explicá la inversión de dependencias.');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(form.stepCount()).toBe(4);
      expect(page.writtenBeforeLastStep()).toBe(true);
      expect(footerConfirm()?.disabled).toBe(true);

      form.goToStep(3);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(page.writtenBeforeLastStep()).toBe(false);
      expect(footerConfirm()?.disabled).toBe(false);

      form.goToStep(1);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(page.writtenBeforeLastStep()).toBe(true);
      expect(footerConfirm()?.disabled).toBe(true);
    });

    it('waits for the last step the moment the AI turns on, without the steps announced yet', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse(true);
      const form = editorForm();
      form.statement.set('Explicá la inversión de dependencias.');
      fixture.detectChanges();
      await fixture.whenStable();
      expect(page.writtenBeforeLastStep()).toBe(false);

      // No change detection in between: the form's effect has not told the page the four steps.
      form.aiCorrection.set(true);
      expect(page.writtenBeforeLastStep()).toBe(true);
    });

    it('does not add an open question before its last step, even if «Añadir al desafío» is reached', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse(true);
      const form = editorForm();
      form.aiCorrection.set(true);
      form.statement.set('Explicá la inversión de dependencias.');
      form.goToStep(1);
      fixture.detectChanges();
      await fixture.whenStable();

      page.confirmPicked();
      fixture.detectChanges();

      expect(page.selected()).toEqual([]);
      expect(page.addOpen()).toBe(true);
      expect(page.addTab()).toBe('write');
    });

    it('lets «Banco» add its picks while the open question waits for its steps, keeping it in «Escribir»', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse(true);
      const form = editorForm();
      form.aiCorrection.set(true);
      form.statement.set('Explicá la inversión de dependencias.');
      form.goToStep(1);
      page.onAddTab('bank');
      page.onBankCheck(firstQuestion, true);
      fixture.detectChanges();
      await fixture.whenStable();

      // Only the bank pick counts here, and nothing waits for the steps on this tab.
      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (1)');
      expect(footerConfirm()?.disabled).toBe(false);
      expect(element.querySelector('app-quiz-add-panel .add-foot-hint')).toBeNull();

      page.confirmPicked();
      fixture.detectChanges();

      expect(page.selected().map(selection => selection.kind)).toEqual(['bank']);
      // The open question is not thrown away: the panel stays in «Escribir», on the same step.
      expect(page.addOpen()).toBe(true);
      expect(page.addTab()).toBe('write');
      expect(editorForm().statement()).toBe('Explicá la inversión de dependencias.');
      expect(editorForm().stepIndex()).toBe(1);
    });

    /** Types into a real control of the open form, the way a person does. */
    function typeInto(control: HTMLInputElement | HTMLTextAreaElement, value: string): void {
      control.value = value;
      control.dispatchEvent(new Event('input', { bubbles: true }));
    }

    it('turns «Añadir al desafío» on when a person fills the default (multiple choice) form', async () => {
      await start();
      page.openAddPanel();
      await answerCourse();
      fixture.detectChanges();
      const slot = element.querySelector<HTMLElement>(
        'app-quiz-add-panel .editor-slot:not([hidden])',
      )!;
      typeInto(slot.querySelector('textarea')!, '¿Qué es un signal?');
      const options = slot.querySelectorAll<HTMLInputElement>('input[type="text"]');
      typeInto(options[0], 'Un valor reactivo');
      typeInto(options[1], 'Un decorador');
      // Zoneless: no manual detectChanges, only what the scheduler flushes by itself.
      await fixture.whenStable();
      // The footer first: editorForm() runs detectChanges and would hide a missed refresh.
      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (1)');
      expect(footerConfirm()?.disabled).toBe(false);
      expect(page.pendingWritten()).toBe(1);
    });

    it('turns «Añadir al desafío» on when a person fills a true/false form picked from the select', async () => {
      await start();
      page.openAddPanel();
      await answerCourse();
      fixture.detectChanges();
      page.chooseNewType('TRUE_FALSE');
      fixture.detectChanges();
      await fixture.whenStable();
      const slot = element.querySelector<HTMLElement>(
        'app-quiz-add-panel .editor-slot:not([hidden])',
      )!;
      typeInto(slot.querySelector('textarea')!, 'Un signal es reactivo.');
      await fixture.whenStable();
      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (1)');
      expect(footerConfirm()?.disabled).toBe(false);
    });

    it('adds the written question with «Añadir al desafío» and closes the panel', async () => {
      await start();
      page.openAddPanel();
      await fillInPanel('Sin pasar por «Agregar esta pregunta».');

      footerConfirm()!.click();
      fixture.detectChanges();

      expect(page.selected().map(selection => selection.kind)).toEqual(['draft']);
      expect(page.addOpen()).toBe(false);
      expect(page.editor()).toBeNull();
    });

    it('does not close or add anything while the form is half written, and says what is missing', async () => {
      await start();
      page.openAddPanel();
      await fillInPanel('');
      page.addTab.set('bank');
      page.onBankCheck(firstQuestion, true);

      page.confirmPicked();

      expect(page.selected()).toEqual([]);
      expect(page.addOpen()).toBe(true);
      expect(page.editorProblems().length).toBeGreaterThan(0);
      // The problems are told in «Escribir», so that is where the panel goes back to.
      expect(page.addTab()).toBe('write');
    });

    it('adds the written question and the ticked bank one together, counting both', async () => {
      await start();
      page.openAddPanel();
      await fillInPanel('Escrita.');
      page.onBankCheck(firstQuestion, true);
      fixture.detectChanges();
      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (2)');

      page.confirmPicked();

      expect(page.selected().map(selection => selection.kind)).toEqual(['draft', 'bank']);
      expect(page.addOpen()).toBe(false);
    });

    it('counts the added written question and the pending form: 2, and adds only the pending one', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Ya agregada.');
      await fillInPanel('Pendiente.');
      expect(footerConfirm()?.textContent).toContain('Añadir al desafío (2)');

      page.confirmPicked();

      const statements = page
        .selected()
        .map(selection => (selection as { request: { statement: string } }).request.statement);
      expect(statements).toEqual(['Ya agregada.', 'Pendiente.']);
    });

    it('adds only the second question with «Añadir al desafío» after the first was added', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Primera.');
      await fillInPanel('Segunda.');

      page.confirmPicked();

      const statements = page
        .selected()
        .map(selection => (selection as { request: { statement: string } }).request.statement);
      expect(statements).toEqual(['Primera.', 'Segunda.']);
    });

    it('closes without asking about the written questions already added, and keeps them', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Ya agregada.');

      page.requestCloseAdd();

      expect(page.addDiscardPending()).toBe(false);
      expect(page.addOpen()).toBe(false);
      expect(page.selected()).toHaveLength(1);
    });

    it('still asks before closing with a question half written in the blank form', async () => {
      await start();
      page.openAddPanel();
      await writeInPanel('Ya agregada.');
      editorForm().statement.set('A medio escribir.');

      page.requestCloseAdd();

      expect(page.addDiscardPending()).toBe(true);
      expect(page.addOpen()).toBe(true);
      expect(page.selected()).toHaveLength(1);
    });

    it('gives the question written in the panel the category picked there, and clears it for the next', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set('Con categoría.');
      editorForm().openInstructions.set('Justificá.');
      page.setStagedCategory('7');
      expect(page.stagedCategory()).toBe('7');

      page.confirmEditor();
      fixture.detectChanges();

      const draft = page.selected()[0] as { kind: string; request: { categoryIds?: number[] } };
      expect(draft.kind).toBe('draft');
      expect(draft.request.categoryIds).toEqual([7]);
      expect(page.stagedCategory()).toBe('');
    });

    it('keeps the category picked in the panel and gives the course one to the rest on saving', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set('Con categoría.');
      editorForm().openInstructions.set('Justificá.');
      page.setStagedCategory('7');
      page.confirmEditor();
      fixture.detectChanges();
      await writeInPanel('Sin categoría.');
      page.closeAdd();
      createItem
        .mockReturnValueOnce(of(savedDetail))
        .mockReturnValueOnce(of({ ...savedDetail, itemId: 8, itemVersionId: 80 }));

      page.save();

      expect(findOrCreateByName).toHaveBeenCalledTimes(1);
      expect(
        createItem.mock.calls.map(call => (call[0] as { categoryIds?: number[] }).categoryIds),
      ).toEqual([[7], [77]]);
    });

    it('does not look for the course category when every written question has its own', async () => {
      await start();
      page.openAddPanel();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm().statement.set('Con categoría.');
      editorForm().openInstructions.set('Justificá.');
      page.setStagedCategory('7');
      page.confirmEditor();
      fixture.detectChanges();
      page.closeAdd();

      page.save();

      expect(findOrCreateByName).not.toHaveBeenCalled();
      expect((createItem.mock.calls[0][0] as { categoryIds?: number[] }).categoryIds).toEqual([7]);
    });

    it('takes a question out of «Elegidas» with its ✕', async () => {
      await start();
      page.openAddPanel();
      page.onBankCheck(firstQuestion, true);
      page.onBankCheck(secondQuestion, true);

      page.removePicked(`bank-${firstQuestion.itemVersionId}`);

      expect(page.pickedLines().map(line => line.key)).toEqual([
        `bank-${secondQuestion.itemVersionId}`,
      ]);
    });

    it('asks before closing the panel with questions picked, and then drops them', async () => {
      await start();
      page.openAddPanel();
      page.onBankCheck(firstQuestion, true);

      page.requestCloseAdd();
      expect(page.addDiscardPending()).toBe(true);
      expect(page.addOpen()).toBe(true);

      page.closeAdd();
      expect(page.addOpen()).toBe(false);
      expect(page.bankChecked().size).toBe(0);
      expect(page.selected()).toEqual([]);
    });

    it("creates a question from the panel's bank at once, and it waits in «Elegidas»", async () => {
      await start();
      page.openAddPanel();
      page.addTab.set('bank');

      page.createFromBank();
      expect(page.workspaceEditor()?.intoBank).toBe(true);
      await writeInPanel('Al banco desde el panel.');
      http
        .match(candidate => candidate.url === bankEndpoint)
        .forEach(read =>
          read.flush({ content: [], page: 0, size: 5, total_elements: 0, total_pages: 0 }),
        );

      expect(createItem).toHaveBeenCalledTimes(1);
      expect((createItem.mock.calls[0][0] as { inBank?: boolean }).inBank).toBeUndefined();
      expect(page.selected()).toEqual([]);
      expect(page.pickedLines().map(line => line.origin)).toEqual(['bank']);
      // The bank's editor closed: «Escribir» is blank again behind it.
      expect(page.editor()?.staged).toBe(true);
    });

    it('moves a question from its menu and says what is missing under the score', async () => {
      await start([firstQuestion, secondQuestion]);
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);

      expect(page.moveQuestion(0, 1)).toBe(true);
      expect(page.questionRows().map(row => row.key)).toEqual(['bank-20', 'bank-10']);
      expect(page.moveQuestion(1, 1)).toBe(false);

      fixture.detectChanges();

      expect(page.questionRows().map(row => row.pointsInput)).toEqual(['50,00', '50,00']);
      expect(page.contentProblem()).toBeNull();
    });
  });

  describe('editor drawer', () => {
    describe('"Agregar y crear otra"', () => {
      /** Writes an open answer and leaves it ready to be added, without adding it. */
      async function writeOpenAnswer(statement: string): Promise<void> {
        page.openNewQuestion();
        page.chooseNewType('OPEN_ANSWER');
        await answerCourse();
        const form = editorForm();
        form.statement.set(statement);
        form.openInstructions.set('Justificá tu respuesta.');
        fixture.detectChanges();
      }
      const button = (label: string): HTMLButtonElement | undefined =>
        Array.from(
          element.querySelectorAll<HTMLButtonElement>('app-question-workspace button'),
        ).find(each => each.textContent?.trim() === label);
      const status = (): string =>
        element.querySelector('app-question-workspace .editor-status')?.textContent?.trim() ?? '';
      const pressCtrlEnter = (target: Element): void => {
        target.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true }),
        );
        fixture.detectChanges();
      };

      it('keeps one live region while the editor is open, empty until a question is added', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');

        const region = element.querySelector('app-question-workspace .editor-status');
        expect(region?.getAttribute('role')).toBe('status');
        expect(status()).toBe('');

        button('Agregar y crear otra')!.click();
        fixture.detectChanges();
        await answerCourse();

        expect(element.querySelector('app-question-workspace .editor-status')).toBe(region);
        expect(status()).toBe('Pregunta agregada · 1 en el cuestionario');
      });

      it('empties the message once the professor edits the next question', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');
        button('Agregar y crear otra')!.click();
        fixture.detectChanges();
        await answerCourse();
        expect(status()).toBe('Pregunta agregada · 1 en el cuestionario');

        editorForm().statement.set('Otra pregunta');
        fixture.detectChanges();

        expect(status()).toBe('');
      });

      it('ignores Ctrl+Enter pressed outside the form card', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');
        const confirm = vi.spyOn(page, 'confirmEditor');

        pressCtrlEnter(button('Cancelar')!);
        pressCtrlEnter(element.querySelector('app-question-workspace .types-toggle')!);

        expect(confirm).not.toHaveBeenCalled();
        expect(page.selected()).toEqual([]);
      });

      it('ignores Ctrl+Enter while the editor course is still loading', async () => {
        await start();
        page.bankOpen.set(false);
        page.openNewQuestion();
        page.chooseNewType('OPEN_ANSWER');
        fixture.detectChanges();
        const confirm = vi.spyOn(page, 'confirmEditor');

        pressCtrlEnter(element.querySelector('app-question-workspace .editor-body')!);

        expect(page.editorCourseLoading()).toBe(true);
        expect(confirm).not.toHaveBeenCalled();
      });

      it('adds the question and keeps the editor open, blank, with the same type', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');

        button('Agregar y crear otra')!.click();
        fixture.detectChanges();

        expect(page.selected().map(selection => selection.kind)).toEqual(['draft']);
        expect(page.editor()?.key).toBeNull();
        expect(page.editor()?.type).toBe('OPEN_ANSWER');
        expect(editorForm().statement()).toBe('');
        expect(status()).toBe('Pregunta agregada · 1 en el cuestionario');
      });

      it('does the same with Ctrl+Enter', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');

        pressCtrlEnter(element.querySelector('app-question-workspace .editor-card textarea')!);

        expect(page.selected()).toHaveLength(1);
        expect(page.editor()?.type).toBe('OPEN_ANSWER');
      });

      it('puts the focus on the first field of the blank form, ready to type the next one', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');

        button('Agregar y crear otra')!.click();
        fixture.detectChanges();
        // HU123: the reopened editor reads its course again; unanswered, the page never settles.
        await answerCourse();
        await fixture.whenStable();
        fixture.detectChanges();

        const focused = document.activeElement;
        expect(focused?.matches('textarea, input')).toBe(true);
        expect(element.querySelector('app-question-workspace')?.contains(focused)).toBe(true);
      });

      it('ignores Ctrl+Enter held down, and Ctrl+Enter inside a menu or a dialog of the editor', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');
        const workspace = element.querySelector('app-question-workspace')!;
        const press = (target: Element, init: KeyboardEventInit = {}): void => {
          target.dispatchEvent(
            new KeyboardEvent('keydown', { key: 'Enter', ctrlKey: true, bubbles: true, ...init }),
          );
          fixture.detectChanges();
        };

        press(workspace, { repeat: true });
        const listbox = document.createElement('div');
        listbox.setAttribute('role', 'listbox');
        workspace.querySelector('.editor-body')!.appendChild(listbox);
        press(listbox);

        expect(page.selected()).toEqual([]);
      });

      it('keeps the editor and adds nothing while the question is incomplete', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('');

        page.confirmEditor(true);
        fixture.detectChanges();

        expect(page.selected()).toEqual([]);
        expect(page.editorProblems().length).toBeGreaterThan(0);
      });

      it('is offered only for a new question, not when editing one already in the quiz', async () => {
        await start();
        page.bankOpen.set(false);
        await writeOpenAnswer('HTTP no guarda estado.');
        expect(button('Agregar y crear otra')).toBeDefined();
        expect(button('Agregar y crear otra')?.getAttribute('aria-keyshortcuts')).toBe(
          'Control+Enter Meta+Enter',
        );

        page.confirmEditor();
        page.editQuestion(page.selected()[0].key);
        fixture.detectChanges();

        expect(button('Agregar y crear otra')).toBeUndefined();
      });
    });

    it('creates a new question in the drawer and keeps it in the quiz until saving', async () => {
      await start();

      await createOpenAnswer('HTTP no guarda estado.');

      expect(page.editor()).toBeNull();
      expect(page.selected().map(selection => selection.kind)).toEqual(['draft']);
      expect(page.questionRows()[0].statement).toBe('HTTP no guarda estado.');
      // A unique question never says it goes to the bank: it does not.
      expect(page.questionRows()[0].pendingBankWrite).toBe(false);
      expect(createItem).not.toHaveBeenCalled();
    });

    it('edits the question in a right drawer, not in a modal over the quiz', async () => {
      await start();
      page.bankOpen.set(false);

      page.openNewQuestion();
      fixture.detectChanges();

      expect(element.querySelector('app-question-workspace [role="dialog"]')).not.toBeNull();
      expect(element.querySelector('generic-modal')).toBeNull();
    });

    it('HU122: gives the focus back to "Nueva pregunta" when the editor closes', async () => {
      await start();
      page.bankOpen.set(false);
      fixture.detectChanges();
      const trigger = Array.from(element.querySelectorAll('generic-button'))
        .find(button => button.textContent?.includes('Nueva pregunta'))
        ?.querySelector('button');
      expect(trigger).toBeTruthy();
      const settle = async (): Promise<void> => {
        fixture.detectChanges();
        // HU123: the editor reads its course; a pending read would keep the page from settling.
        TestBed.tick();
        for (const request of courseRequests()) {
          request.flush({ id: courseCohortId, ai_enabled: false });
        }
        await fixture.whenStable();
        await new Promise<void>(resolve => setTimeout(resolve));
        fixture.detectChanges();
      };

      trigger!.focus();
      trigger!.click();
      await settle();
      expect(
        element
          .querySelector('app-question-workspace [role="dialog"]')
          ?.contains(document.activeElement),
      ).toBe(true);

      page.closeEditor();
      await settle();

      expect(element.querySelector('app-question-workspace')).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });

    it('closes an untouched editor at once', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm();

      page.requestCloseEditor();
      fixture.detectChanges();

      expect(page.editor()).toBeNull();
      expect(element.querySelector('[role="alertdialog"]')).toBeNull();
    });

    it('asks before dropping unsaved edits, and keeps them when the professor stays', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm().statement.set('¿Qué palabra clave declara una constante?');

      page.requestCloseEditor();
      fixture.detectChanges();

      expect(page.editorOpen()).toBe(false);
      expect(element.querySelector('[role="alertdialog"]')?.textContent).toContain(
        '¿Descartar los cambios de la pregunta?',
      );

      page.keepEditing();
      fixture.detectChanges();

      expect(page.editorOpen()).toBe(true);
      expect(editorForm().statement()).toBe('¿Qué palabra clave declara una constante?');
    });

    it('drops the edits once the professor confirms the discard', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm().statement.set('Borrador');
      page.requestCloseEditor();
      fixture.detectChanges();

      page.discardEditor();
      fixture.detectChanges();

      expect(page.editor()).toBeNull();
      expect(page.editorDiscardPending()).toBe(false);
      expect(page.selected()).toEqual([]);
    });

    it('HU122: asks for the type of a new question before showing its fields', async () => {
      await start();

      page.openNewQuestion();
      fixture.detectChanges();

      expect(element.querySelector('app-question-type-picker')).not.toBeNull();
      expect(page.editor()?.type).toBeNull();
      expect(fixture.debugElement.query(By.directive(TheoryItemFormComponent))).toBeNull();
    });

    it('HU122: marks the chosen type in the list and shows its form beside it', async () => {
      await start();
      page.openNewQuestion();

      page.chooseNewType('SHORT_ANSWER');
      fixture.detectChanges();

      const chosen = element.querySelector('app-question-type-picker [aria-checked="true"]');
      expect(chosen?.getAttribute('aria-label')).toBe('Respuesta corta');
      expect(editorForm().type()).toBe('SHORT_ANSWER');
    });

    it('HU122: keeps what was written in each type when the professor switches between them', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('TRUE_FALSE');
      editorForm().statement.set('Java compila a bytecode.');

      page.chooseNewType('SHORT_ANSWER');
      expect(editorForm().statement()).toBe('');

      page.chooseNewType('TRUE_FALSE');
      expect(editorForm().statement()).toBe('Java compila a bytecode.');
    });

    it('HU122: hides the wrapper of the type left out of sight, and shows the one being written', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('TRUE_FALSE');
      page.chooseNewType('SHORT_ANSWER');

      // Each form sits in its own wrapper: the [hidden] lives there, not on the form (its
      // :host display rules would win over the attribute).
      const wrapperOf = (type: string): HTMLElement => {
        fixture.detectChanges();
        const form = fixture.debugElement
          .queryAll(By.directive(TheoryItemFormComponent))
          .find(debug => (debug.componentInstance as TheoryItemFormComponent).type() === type)!;
        return (form.nativeElement as HTMLElement).parentElement!;
      };

      expect(wrapperOf('TRUE_FALSE').hasAttribute('hidden')).toBe(true);
      expect(wrapperOf('SHORT_ANSWER').hasAttribute('hidden')).toBe(false);
    });

    it('HU122: starts every new question without a type and without the drafts of the last one', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm().statement.set('Borrador');
      page.closeEditor();

      page.openNewQuestion();
      fixture.detectChanges();

      expect(page.editor()?.type).toBeNull();
      expect(page.editor()?.visited).toEqual([]);
    });

    it('offers the AI correction of a new open question in a course with AI, off by default (HU123)', async () => {
      courseAiEnabled = true;
      await start();

      await createOpenAnswer('HTTP no guarda estado.');

      const [draft] = page.selected();
      expect(draft.kind === 'draft' && draft.request?.aiCorrection).toBe(false);
    });

    it('reads the course once per opening, in one silent request (HU123)', async () => {
      await start();
      page.openNewQuestion();
      fixture.detectChanges();

      const [first] = await answerCourse();
      expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      page.closeEditor();

      page.openNewQuestion();
      fixture.detectChanges();

      expect(await answerCourse(true)).toHaveLength(1);
      expect(page.courseHasAi()).toBe(true);
    });

    it('closes the editor after adding a question to the quiz, with a toast', async () => {
      await start();
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      page.openNewQuestion();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse(true);
      const form = editorForm();
      form.statement.set('HTTP no guarda estado.');
      form.openInstructions.set('Justificá tu respuesta.');

      page.confirmEditor();

      expect(page.editor()).toBeNull();
      expect(page.selected().map(selection => selection.kind)).toEqual(['draft']);
      expect(success).toHaveBeenCalledWith('Pregunta agregada al cuestionario');
    });

    it('holds an open question while the course is read (HU123)', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('OPEN_ANSWER');
      const form = editorForm();
      form.statement.set('HTTP no guarda estado.');
      form.openInstructions.set('Justificá tu respuesta.');

      page.confirmEditor();

      expect(page.editorCourseLoading()).toBe(true);
      expect(page.selected()).toEqual([]);

      await answerCourse(true);
      page.confirmEditor();

      const [draft] = page.selected();
      expect(draft.kind === 'draft' && draft.request?.aiCorrection).toBe(false);
    });

    it('offers no AI correction in a course without AI and sends nothing about it (HU123)', async () => {
      await start();

      await createOpenAnswer('HTTP no guarda estado.');

      const [draft] = page.selected();
      expect(draft.kind === 'draft' && draft.request).toBeTruthy();
      expect(draft.kind === 'draft' && 'aiCorrection' in draft.request).toBe(false);
    });

    describe('a course whose AI cannot be confirmed', () => {
      /** Answers the course without telling whether it has AI, as the fallback read does. */
      async function answerCourseWithoutAi(): Promise<void> {
        TestBed.tick();
        for (const request of courseRequests()) {
          request.flush({ id: courseCohortId });
        }
        await fixture.whenStable();
        TestBed.tick();
        fixture.detectChanges();
      }

      const notice = (): HTMLElement | null =>
        (fixture.nativeElement as HTMLElement).querySelector('[data-course-ai-unconfirmed]');

      it('says so where "Correct with AI" goes and still adds the question, by key terms only', async () => {
        await start();
        page.openNewQuestion();
        page.chooseNewType('OPEN_ANSWER');
        await answerCourseWithoutAi();
        const form = editorForm();
        form.statement.set('HTTP no guarda estado.');
        form.openInstructions.set('Justificá tu respuesta.');

        expect(page.editorCourseAiUnconfirmed()).toBe(true);
        expect(form.courseAiUnconfirmed()).toBe(true);
        expect(notice()).not.toBeNull();

        page.confirmEditor();

        const [draft] = page.selected();
        expect(draft.kind === 'draft' && draft.request).toBeTruthy();
        expect(draft.kind === 'draft' && draft.request?.aiCorrection).toBeFalsy();
      });

      it('reads the course again on retry and offers the AI correction once it is confirmed', async () => {
        await start();
        page.openNewQuestion();
        page.chooseNewType('OPEN_ANSWER');
        await answerCourseWithoutAi();

        editorForm().courseAiRetry.emit();

        expect(await answerCourse(true)).toHaveLength(1);
        expect(page.editorCourseAiUnconfirmed()).toBe(false);
        expect(page.courseHasAi()).toBe(true);
        expect(notice()).toBeNull();
      });
    });

    it('lists what is missing instead of adding an incomplete question', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('OPEN_ANSWER');
      await answerCourse();
      editorForm();

      page.confirmEditor();

      expect(page.selected()).toEqual([]);
      expect(page.editorProblems().length).toBeGreaterThan(0);
      expect(page.editor()).not.toBeNull();
    });

    describe('an open question the AI corrects, in steps', () => {
      const footerLabels = (): string[] =>
        [...(fixture.nativeElement as HTMLElement).querySelectorAll('.editor-foot button')]
          .map(each => each.textContent?.trim() ?? '')
          .filter(label =>
            ['Anterior', 'Siguiente', 'Agregar y crear otra', 'Agregar al cuestionario'].includes(
              label,
            ),
          );

      async function steppedQuestion(): Promise<TheoryItemFormComponent> {
        await start();
        page.openNewQuestion();
        page.chooseNewType('OPEN_ANSWER');
        await answerCourse(true);
        const form = editorForm();
        form.statement.set('HTTP no guarda estado.');
        form.aiCorrection.set(true);
        fixture.detectChanges();
        return form;
      }

      it('offers "Siguiente" instead of adding, until the last step', async () => {
        const form = await steppedQuestion();

        expect(footerLabels()).toEqual(['Siguiente']);
        page.confirmEditor();
        expect(page.selected()).toEqual([]);

        form.nextStep();
        fixture.detectChanges();
        expect(footerLabels()).toEqual(['Anterior', 'Siguiente']);

        form.nextStep();
        fixture.detectChanges();
        expect(footerLabels()).toEqual(['Anterior', 'Siguiente']);

        form.nextStep();
        fixture.detectChanges();
        expect(footerLabels()).toEqual([
          'Anterior',
          'Agregar y crear otra',
          'Agregar al cuestionario',
        ]);
      });

      it('adds it from the last step, without the criterion left blank', async () => {
        const form = await steppedQuestion();
        form.nextStep();
        form.nextStep();
        form.nextStep();
        fixture.detectChanges();

        page.confirmEditor();

        const [draft] = page.selected();
        expect(draft.kind === 'draft' && draft.request?.aiCorrection).toBe(true);
        expect(
          draft.kind === 'draft' &&
            (draft.request?.criterion as { criteria?: unknown } | undefined)?.criteria,
        ).toBeUndefined();
      });

      it('does not add it while the weights do not add up to 100, and says so', async () => {
        const form = await steppedQuestion();
        form.nextStep();
        form.nextStep();
        form.nextStep();
        form.openCriteria.set([
          { key: 'a', name: 'A', description: 'a', weight: 70 },
          { key: 'b', name: 'B', description: 'b', weight: 40 },
        ]);
        fixture.detectChanges();

        page.confirmEditor(true);

        expect(page.selected()).toEqual([]);
        expect(page.editorProblems()).toContain(
          'Los pesos de los criterios suman 110 y tienen que sumar 100. Corregilos para guardar la pregunta.',
        );
        fixture.detectChanges();
        const list = (fixture.nativeElement as HTMLElement).querySelector('.editor-problems');
        expect(list?.textContent).toContain('suman 110');
      });

      it('updates editorProblems live when fixing AI criteria without clicking Save again (R2-M3)', async () => {
        const form = await steppedQuestion();
        form.nextStep();
        form.nextStep();
        form.nextStep();
        form.openCriteria.set([
          { key: 'a', name: 'A', description: 'a', weight: 70 },
          { key: 'b', name: 'B', description: 'b', weight: 40 },
        ]);
        fixture.detectChanges();

        page.confirmEditor();
        fixture.detectChanges();
        expect(page.editorProblems()).toContain(
          'Los pesos de los criterios suman 110 y tienen que sumar 100. Corregilos para guardar la pregunta.',
        );

        form.openCriteria.set([
          { key: 'a', name: 'A', description: 'a', weight: 70 },
          { key: 'b', name: 'B', description: 'b', weight: 30 },
        ]);
        fixture.detectChanges();

        expect(page.editorProblems()).toEqual([]);
        expect((fixture.nativeElement as HTMLElement).querySelector('.editor-problems')).toBeNull();
      });

      it('dismisses editorProblems with the close button until the professor confirms again (R2-M3)', async () => {
        const form = await steppedQuestion();
        form.nextStep();
        form.nextStep();
        form.nextStep();
        form.openCriteria.set([
          { key: 'a', name: 'A', description: 'a', weight: 70 },
          { key: 'b', name: 'B', description: 'b', weight: 40 },
        ]);
        fixture.detectChanges();

        page.confirmEditor();
        fixture.detectChanges();
        expect(page.editorProblems().length).toBeGreaterThan(0);

        const closeBtn = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
          'button[aria-label="Cerrar este aviso"]',
        );
        expect(closeBtn).not.toBeNull();
        closeBtn?.click();
        fixture.detectChanges();
        expect(page.editorProblems()).toEqual([]);

        page.confirmEditor();
        expect(page.editorProblems().length).toBeGreaterThan(0);
      });
    });

    it('leaves the grading to each multiple choice question, with no quiz-wide rule', async () => {
      await start();

      // With the arcade off the only quiz-wide setting is the navigation, in the footer.
      expect(element.querySelector('.settings')).toBeNull();
      expect(element.querySelector('.page-footer .navigation-field')).not.toBeNull();

      page.openNewQuestion();
      page.chooseNewType('MULTIPLE_CHOICE');
      fixture.detectChanges();

      expect(
        element.querySelector('app-question-workspace app-theory-choice-editor generic-segmented'),
      ).not.toBeNull();
    });

    it('grades a new question as one correct or several, at 0 unless the penalty is on', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('MULTIPLE_CHOICE');
      const form = editorForm();

      expect(form.mcModeOptions().map(option => option.value)).toEqual(['SINGLE', 'WEIGHTED']);
      expect(form.penalty()).toBe(false);
      // The professor no longer turns the penalty on from the editor.
      expect(element.textContent).not.toContain('Descontar puntos si responde mal');

      form.setMcKind('WEIGHTED');
      expect(form.mcMode()).toBe('WEIGHTED');
      expect(
        (form.buildRequest().criterion as { scoring?: { floor: number } }).scoring?.floor,
      ).toBe(0);
    });

    it('still sends the floor of a penalty that is on, though the editor has no checkbox for it', async () => {
      await start();
      page.openNewQuestion();
      page.chooseNewType('MULTIPLE_CHOICE');
      const form = editorForm();
      form.setMcKind('MULTIPLE');
      fixture.detectChanges();

      expect(element.textContent).not.toContain('Descontar puntos si responde mal');
      form.penalty.set(true);

      expect((form.buildRequest().criterion as { scoring?: unknown }).scoring).toEqual({
        mode: 'PARTIAL_WRONG_CANCELS',
        floor: -100,
      });
    });

    it('keeps the penalty of a bank question saved with one, with no checkbox to change it', async () => {
      getItem.mockReturnValue(
        of({
          ...firstDetail,
          criterion: { correctIndex: 0, scoring: { mode: 'SINGLE', floor: -100 } },
        }),
      );
      await start();
      page.addItem(firstQuestion);

      page.editQuestion('bank-10');
      const form = editorForm();

      expect(form.penalty()).toBe(true);
      expect(element.textContent).not.toContain('Descontar puntos si responde mal');
      expect(form.buildRequest().criterion).toEqual({
        correctIndex: 0,
        scoring: { mode: 'SINGLE', floor: -100 },
      });
    });

    it('starts a new multiple choice question blank, with one correct answer', async () => {
      await start();

      page.openNewQuestion();
      page.chooseNewType('MULTIPLE_CHOICE');

      expect(page.editorItem()).toBeNull();
      expect(editorForm().mcMode()).toBe('SINGLE');
    });

    it('edits a bank question in the drawer and saves it as a new version', async () => {
      await start();
      page.addItem(firstQuestion);

      page.editQuestion('bank-10');
      expect(getItem).toHaveBeenCalledWith(1);
      editorForm().statement.set('¿Complejidad de la búsqueda binaria?');
      page.confirmEditor();
      expect(page.questionRows()[0].pendingBankWrite).toBe(true);

      page.save();

      expect(updateItem).toHaveBeenCalledWith(
        1,
        expect.objectContaining({ statement: '¿Complejidad de la búsqueda binaria?' }),
      );
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [{ itemVersionId: 11, order: 1, points: 100 }],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    it('creates no version when a bank question is opened but not changed', async () => {
      await start();
      page.addItem(firstQuestion);

      page.editQuestion('bank-10');
      editorForm();
      page.confirmEditor();
      expect(page.questionRows()[0].pendingBankWrite).toBe(false);
      page.save();

      expect(updateItem).not.toHaveBeenCalled();
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [{ itemVersionId: 10, order: 1, points: 100 }],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    it('persists an even split of three questions as exact points, the last one taking the cent', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      page.addItem(thirdQuestion);

      expect(page.contentProblem()).toBeNull();
      page.save();

      expect(compose.mock.calls[0][1]).toEqual([
        { itemVersionId: 10, order: 1, points: 33.33 },
        { itemVersionId: 20, order: 2, points: 33.33 },
        { itemVersionId: 40, order: 3, points: 33.34 },
      ]);
    });

    it('reopens a new question with what the professor wrote', async () => {
      await start();
      await createOpenAnswer('HTTP no guarda estado.');

      page.editQuestion(page.selected()[0].key);

      expect(editorForm().statement()).toBe('HTTP no guarda estado.');
    });
  });

  describe('confirming the impact of bank edits (HU51)', () => {
    const recalculationImpact = (): TheoryItemImpact => ({
      editClassification: 'RECALCULATION',
      estimatedSubmissions: 3,
      requeuedAnswers: 0,
      affectedContents: [{ contentId: 'c-1', courseCohortId: null, submissions: 3 }],
    });

    function editBank(question: TheoryItemSummary, statement: string): void {
      page.addItem(question);
      page.editQuestion(`bank-${question.itemVersionId}`);
      editorForm().statement.set(statement);
      page.confirmEditor();
    }

    it('leaving with the confirmation open closes it, so only the leave dialog is active', async () => {
      previewImpact.mockReturnValue(of(recalculationImpact()));
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.save();
      expect(page.isConfirmOpen()).toBe(true);

      expect(page.canLeave('/dashboard')).toBe(false);

      expect(page.isConfirmOpen()).toBe(false);
      expect(page.pendingNavigation()).not.toBeNull();
      expect(page.submitting()).toBe(false);
      page.cancelNavigation();
      page.save();
      expect(page.isConfirmOpen()).toBe(true);
      expect(updateItem).not.toHaveBeenCalled();
    });

    it('shows the deliveries a recalculation changes before it saves (fase 5.3.6)', async () => {
      const students: EditImpactPreview = {
        ...noStudents,
        increased: 1,
        decreased: 1,
        students: [
          {
            deliveryId: 'delivery-aaaa-1111',
            previousGrade: 60,
            newGrade: 70,
            status: 'INCREASED',
          },
          {
            deliveryId: 'delivery-bbbb-2222',
            previousGrade: 80,
            newGrade: 50,
            status: 'DECREASED',
          },
        ],
      };
      previewImpact.mockReturnValue(of(recalculationImpact()));
      previewEditsImpact.mockReturnValue(of(students));
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();
      fixture.detectChanges();

      expect(previewEditsImpact).toHaveBeenCalledTimes(1);
      const [previewed] = previewEditsImpact.mock.calls[0] as [
        { questionEdits: { itemId: number; question: TheoryItemRequest }[] },
      ];
      expect(previewed.questionEdits).toHaveLength(1);
      expect(previewed.questionEdits[0].itemId).toBe(1);
      expect(previewed.questionEdits[0].question.statement).toBe(
        '¿Complejidad de la búsqueda binaria?',
      );
      expect(page.studentImpact()).toEqual(students);
      expect(page.isConfirmOpen()).toBe(true);
      expect(updateItem).not.toHaveBeenCalled();
      const dialog = element.querySelector('app-recalculation-confirm [role="dialog"]');
      expect(dialog?.textContent).toContain('Entregas que cambian de nota');
      expect(dialog?.textContent).toContain('Confirmar y recalcular');
      // Only the totals: no delivery is listed, not even by a short id.
      expect(dialog?.querySelector('table')).toBeNull();
      expect(dialog?.textContent).not.toContain('delivery');
    });

    it('asks for the deliveries only when the edit recalculates', async () => {
      await start();
      editBank(firstQuestion, 'Nuevo enunciado sin cambio de nota');

      page.save();

      expect(previewEditsImpact).not.toHaveBeenCalled();
      expect(page.studentImpact()).toBeNull();
    });

    it('writes nothing when the deliveries of a recalculation cannot be read', async () => {
      previewImpact.mockReturnValue(of(recalculationImpact()));
      previewEditsImpact.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();

      expect(page.isConfirmOpen()).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    });

    it('a late impact while the question editor is open opens no dialog and writes nothing', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.save();

      page.editQuestion(`bank-${firstQuestion.itemVersionId}`);
      pending.next(recalculationImpact());
      pending.complete();

      expect(page.isConfirmOpen()).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    });

    it('a late impact after the professor edited and closed a question writes nothing old (FE-05)', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.save();

      page.editQuestion(`bank-${firstQuestion.itemVersionId}`);
      editorForm().statement.set('¿Cuál es el costo de la búsqueda binaria?');
      page.confirmEditor();
      expect(page.editor()).toBeNull();
      pending.next(recalculationImpact());
      pending.complete();

      expect(page.isConfirmOpen()).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
      expect(page.selected()[0].request?.statement).toBe(
        '¿Cuál es el costo de la búsqueda binaria?',
      );
    });

    it('names the only recalculating question among several edits (FE-09)', async () => {
      previewImpact.mockImplementation((itemId: number) =>
        of(itemId === 1 ? recalculationImpact() : erratum),
      );
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      editBank(secondQuestion, 'TCP es orientado a la conexión.');

      page.save();
      fixture.detectChanges();

      const questions = Array.from(element.querySelectorAll('.impact-question')).map(item =>
        item.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(questions).toEqual(['Pregunta 1: ¿Complejidad de la búsqueda binaria? 3 entregas']);
      expect(
        element.querySelector('app-recalculation-confirm [role="dialog"]')?.textContent,
      ).toContain('Esto recalcula 3 entregas; algunas notas pueden cambiar.');
    });

    it('a late impact after the professor opened the bank opens no dialog over it (FE-07)', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.bankOpen.set(false);
      page.save();

      page.bankOpen.set(true);
      TestBed.tick();
      flushBank([firstQuestion, secondQuestion]);
      pending.next(recalculationImpact());
      pending.complete();

      expect(page.isConfirmOpen()).toBe(false);
      expect(updateItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    });

    it('a late impact failure while another question is being edited keeps that editor (FE-08)', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.addItem(secondQuestion);
      page.save();

      page.editQuestion(`bank-${secondQuestion.itemVersionId}`);
      editorForm().statement.set('TCP, ¿orientado a conexión?');
      const session = page.editor()?.session;
      pending.error(
        new HttpErrorResponse({
          status: 409,
          error: { status: 409, message: 'payload.option_ids: item.edit.option_id_reused' },
        }),
      );

      expect(page.editor()?.session).toBe(session);
      expect(editorForm().statement()).toBe('TCP, ¿orientado a conexión?');
      expect(page.submitError()).toBeNull();
      expect(page.submitting()).toBe(false);
    });

    it('leaving while the impact is loading drops it: a late answer opens no dialog', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBank(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      page.save();

      expect(page.canLeave('/dashboard')).toBe(false);
      pending.next(recalculationImpact());

      expect(pending.observed).toBe(false);
      expect(page.isConfirmOpen()).toBe(false);
      expect(page.submitting()).toBe(false);
    });

    const recalculation: TheoryItemImpact = {
      editClassification: 'RECALCULATION',
      estimatedSubmissions: 3,
      requeuedAnswers: 0,
      affectedContents: [{ contentId: 'c-1', courseCohortId: null, submissions: 3 }],
    };

    /** The open confirmation dialog, or null. */
    const dialog = (): HTMLElement | null =>
      element.querySelector('app-recalculation-confirm [role="dialog"]');

    /** Adds a bank question and changes its statement in the drawer, so saving updates it. */
    function editBankQuestion(question: TheoryItemSummary, statement: string): void {
      page.addItem(question);
      page.editQuestion(`bank-${question.itemVersionId}`);
      editorForm().statement.set(statement);
      page.confirmEditor();
    }

    it('composes with the options chosen when saving, not with one toggled while the impact loads', async () => {
      const pending = new Subject<TheoryItemImpact>();
      previewImpact.mockReturnValue(pending);
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();
      page.onRandomOrderChange(true);
      pending.next(erratum);
      pending.complete();

      expect(compose).toHaveBeenCalledTimes(1);
      expect(compose.mock.calls[0][5]).toBe(false);
    });

    it('asks for the impact of every bank edit before writing anything', async () => {
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();

      expect(previewImpact).toHaveBeenCalledWith(
        1,
        expect.objectContaining({ statement: '¿Complejidad de la búsqueda binaria?' }),
      );
      expect(updateItem).toHaveBeenCalled();
      expect(
        (updateItem.mock.calls[0][1] as TheoryItemRequest).recalculationConfirmed,
      ).toBeUndefined();
    });

    it('a recalculating edit opens the confirmation and writes nothing until it is confirmed', async () => {
      previewImpact.mockReturnValue(of(recalculation));
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();
      fixture.detectChanges();

      expect(dialog()?.textContent).toContain(
        'Esto recalcula 3 entregas; algunas notas pueden cambiar.',
      );
      expect(updateItem).not.toHaveBeenCalled();
      expect(createItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
    });

    it('cancelling writes neither the edits nor the composition and frees the save', async () => {
      previewImpact.mockReturnValue(of(recalculation));
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      await createOpenAnswer('HTTP no guarda estado.');

      page.save();
      fixture.detectChanges();
      page.cancelRecalculation();
      fixture.detectChanges();

      expect(updateItem).not.toHaveBeenCalled();
      expect(createItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    });

    it('a recalculation that touches no delivery saves at once: no panel, confirmed with no reason', async () => {
      previewImpact.mockReturnValue(
        of({ ...recalculationImpact(), estimatedSubmissions: 0, affectedContents: [] }),
      );
      await start();
      editBank(firstQuestion, 'Nuevo enunciado sin entregas afectadas');

      page.save();
      fixture.detectChanges();

      expect(page.isConfirmOpen()).toBe(false);
      expect(element.querySelector('app-recalculation-confirm [role="dialog"]')).toBeNull();
      expect(updateItem).toHaveBeenCalledTimes(1);
      const sent = updateItem.mock.calls[0][1] as TheoryItemRequest;
      expect(sent.recalculationConfirmed).toBe(true);
      expect(sent.reason).toBeUndefined();
      expect(compose).toHaveBeenCalled();
    });

    it('confirming flags only the edits that recalculate, with the reason, and composes', async () => {
      previewImpact.mockImplementation((itemId: number) =>
        of(itemId === 1 ? recalculation : erratum),
      );
      updateItem.mockImplementation((itemId: number) =>
        of({ ...firstDetail, itemId, itemVersionId: itemId * 10 + 1 }),
      );
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      editBankQuestion(secondQuestion, 'TCP es orientado a la conexión.');

      page.save();
      fixture.detectChanges();
      page.reason.set('la correcta era O(log n)');
      page.confirmRecalculation();

      const requestFor = (itemId: number): TheoryItemRequest =>
        updateItem.mock.calls.find(([id]) => id === itemId)![1] as TheoryItemRequest;
      expect(requestFor(1)).toMatchObject({
        recalculationConfirmed: true,
        reason: 'la correcta era O(log n)',
      });
      expect(requestFor(2).recalculationConfirmed).toBeUndefined();
      expect(compose).toHaveBeenCalled();
    });

    it('with no bank edit there is nothing to preview and the composition is saved as before', async () => {
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('HTTP no guarda estado.');

      page.save();

      expect(previewImpact).not.toHaveBeenCalled();
      expect(createItem).toHaveBeenCalled();
      expect(compose).toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    });

    it('embedded, it saves the quiz of the challenge it is given and reports it instead of leaving', async () => {
      // No course in the URL: the embedding page gives it.
      route.snapshot = { queryParamMap: convertToParamMap({}) };
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('hostCourseCohortId', courseCohortId);
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const saved = vi.fn();
      page.saved.subscribe(saved);
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('HTTP no guarda estado.');
      const created = '33333333-3333-4333-8333-333333333333';

      page.save(created);

      expect(createItem.mock.calls[0][1]).toBe(courseCohortId);
      expect(compose.mock.calls[0][0]).toBe(created);
      expect(compose.mock.calls[0][6]).toBe(courseCohortId);
      expect(saved).toHaveBeenCalledWith(created);
      expect(navigate).not.toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('embedded, the history comes back to «Contenido» of the steps, by link and by browser back', async () => {
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('hostCourseCohortId', courseCohortId);
      await start();
      const replaceState = vi.spyOn(TestBed.inject(Location), 'replaceState');
      const ui = page as unknown as {
        historyQuery(): { returnUrl?: string; returnTo?: string };
        leaveForHistory(): void;
      };

      expect(ui.historyQuery().returnTo).toBe('content');
      expect(ui.historyQuery().returnUrl).toContain('resume=content');
      ui.leaveForHistory();
      expect(replaceState.mock.calls[0]?.[0]).toContain('resume=content');
    });

    it('on its own page, the history goes back to the quiz as before', async () => {
      await start();
      const ui = page as unknown as { historyQuery(): { returnTo?: string } };

      expect(ui.historyQuery().returnTo).toBeUndefined();
    });

    it('embedded, it does not ask for the recalculation conflicts of the course', async () => {
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('hostCourseCohortId', courseCohortId);
      await start();

      const cohortOf = conflictsResource.mock.calls.at(-1)?.[0] as () => string | undefined;
      expect(cohortOf()).toBeUndefined();
    });

    it('embedded, it shows what the page that holds it puts at the start of the questions head', () => {
      const host = TestBed.createComponent(EmbeddingHostComponent);
      host.detectChanges();

      const head = (host.nativeElement as HTMLElement).querySelector('.quiz-head');
      expect(head?.querySelector('.head-probe')?.textContent).toContain('Armar ahora');
    });

    it('takes the draw switch out of the questions head and hands it to the score bar', async () => {
      await start();

      expect(element.querySelector('.quiz-head generic-switch')).toBeNull();
      const footer = fixture.debugElement.query(By.directive(QuizScoreFooterComponent))
        .componentInstance as QuizScoreFooterComponent;
      expect(footer.drawAvailable()).toBe(true);
      expect(footer.drawDisabled()).toBe(false);
      expect(footer.drawHelp()).not.toBe('');

      footer.drawModeChange.emit(true);

      expect(page.randomDraw()).toBe(true);
    });

    it('standalone, it asks for the recalculation conflicts of its course', async () => {
      await start();

      const cohortOf = conflictsResource.mock.calls.at(-1)?.[0] as () => string | undefined;
      expect(cohortOf()).toBe(courseCohortId);
    });

    it('embedded, a quiz without questions is not saved, whatever the challenge', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);

      expect(page.contentProblem()).not.toBeNull();
      page.save('33333333-3333-4333-8333-333333333333');

      expect(compose).not.toHaveBeenCalled();
      expect(saveFailed).toHaveBeenCalledOnce();
      expect(page.submitError()).toContain('pregunta');
    });

    it('without a course in the authoring context the composition carries no course', async () => {
      route.snapshot = { queryParamMap: convertToParamMap({}) };
      await start();
      page.addItem(firstQuestion);

      page.save();

      expect(compose.mock.calls[0][6]).toBeUndefined();
    });

    it('an archived course stops the save before any write and names the question', async () => {
      previewImpact.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, message: 'course_cohort_id: item.edit.course_archived' },
            }),
        ),
      );
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();

      expect(updateItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
      expect(page.submitError()).toBe(
        'La pregunta está en un curso archivado: ya no se puede editar',
      );
    });

    it('shows the 428 of an edit that lost its confirmation, not a generic review-the-fields', async () => {
      updateItem.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 428,
              error: {
                status: 428,
                message: 'recalculation_confirmed: item.edit.recalculation_confirmation_required',
              },
            }),
        ),
      );
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

      page.save();

      expect(page.submitError()).toContain('Este cambio recalcula notas y hay que confirmarlo');
    });

    for (const [message, text] of [
      ['payload.option_ids: item.edit.option_id_reused', 'Una opción cambió a la vez su texto'],
      [
        'quiz_mode: content.wizard.attempts_in_progress',
        'Hay alumnos que ya respondieron esta pregunta en un cuestionario del mago',
      ],
    ] as const) {
      it(`shows the 409 ${message} of an edit with its reason, also wrapped by the auth interceptor`, async () => {
        await start();
        editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');

        previewImpact.mockReturnValueOnce(
          throwError(() => new HttpErrorResponse({ status: 409, error: { status: 409, message } })),
        );
        page.save();
        expect(page.submitError()).toContain(text);
        // The failure opens the question; the professor closes it and saves again.
        page.closeEditor();

        updateItem.mockReturnValueOnce(
          throwError(
            () =>
              new ApiError(
                {
                  type: 'about:blank',
                  title: 'Conflict',
                  status: 409,
                  detail: message,
                  instance: '/api/theoretical-challenge/items/1',
                  requestId: 'r-1',
                },
                null,
              ),
          ),
        );
        page.save();
        expect(page.submitError()).toContain(text);
      });
    }

    it('shows why Cursos refused the course of the composition', async () => {
      compose.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: { status: 403, message: 'course_cohort_id: content.course_cohort.not_member' },
            }),
        ),
      );
      await start();
      page.addItem(firstQuestion);

      page.save();

      expect(page.submitError()).toBe(
        'No sos docente con permiso de edición en el curso de este desafío',
      );
    });

    it('sends the course of the current authoring link, also when the page is reused (R2)', async () => {
      route.snapshot = {
        queryParamMap: convertToParamMap({
          courseCohortId: '786b5411-3abe-42a7-a49d-f42f64d6d001',
        }),
      };
      await start();
      page.addItem(firstQuestion);
      page.save();
      expect(compose.mock.calls[0][6]).toBe('786b5411-3abe-42a7-a49d-f42f64d6d001');

      route.snapshot = {
        queryParamMap: convertToParamMap({
          courseCohortId: '99999999-3abe-42a7-a49d-f42f64d6d001',
        }),
      };
      fixture.componentRef.setInput('challengeId', otherChallengeId);
      fixture.detectChanges();
      page.addItem(secondQuestion);
      page.save();
      expect(compose.mock.calls[1][6]).toBe('99999999-3abe-42a7-a49d-f42f64d6d001');

      route.snapshot = { queryParamMap: convertToParamMap({}) };
      fixture.componentRef.setInput('challengeId', challengeId);
      fixture.detectChanges();
      page.addItem(thirdQuestion);
      page.save();
      expect(compose.mock.calls[2][6]).toBeUndefined();
    });

    it('takes the course and the way back from the same authoring link, read when saving', async () => {
      await start();
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      // The page was opened without a link and is now reused from a roadmap node of a course.
      route.snapshot = {
        queryParamMap: convertToParamMap({
          origin: 'course',
          courseCohortId: '786b5411-3abe-42a7-a49d-f42f64d6d001',
          nodeUnitId: 'unit-1',
          returnUrl: '/courses/786b5411-3abe-42a7-a49d-f42f64d6d001/roadmap',
        }),
      };
      page.addItem(firstQuestion);

      page.save();

      expect(compose.mock.calls[0][6]).toBe('786b5411-3abe-42a7-a49d-f42f64d6d001');
      expect(navigateByUrl).toHaveBeenCalledWith(
        '/courses/786b5411-3abe-42a7-a49d-f42f64d6d001/roadmap',
        { state: { createdChallengeForNode: { nodeUnitId: 'unit-1', challengeId } } },
      );
      expect(navigate).not.toHaveBeenCalled();
    });

    it('with several recalculating questions shows each one with its own count (F2b)', async () => {
      previewImpact.mockReturnValue(of(recalculation));
      updateItem.mockImplementation((itemId: number) =>
        of({ ...firstDetail, itemId, itemVersionId: itemId * 10 + 1 }),
      );
      await start();
      editBankQuestion(firstQuestion, '¿Complejidad de la búsqueda binaria?');
      editBankQuestion(secondQuestion, 'TCP es orientado a la conexión.');

      page.save();
      fixture.detectChanges();

      expect(dialog()?.textContent).toContain(
        'Estos cambios recalculan entregas de 2 preguntas; algunas notas pueden cambiar.',
      );
      const questions = Array.from(dialog()!.querySelectorAll('.impact-question')).map(item =>
        item.textContent?.replace(/\s+/g, ' ').trim(),
      );
      expect(questions).toEqual([
        'Pregunta 1: ¿Complejidad de la búsqueda binaria? 3 entregas',
        'Pregunta 2: TCP es orientado a la conexión. 3 entregas',
      ]);
      expect(dialog()?.textContent).toContain('6 recálculos');
    });
  });

  describe('saving', () => {
    it('composes through the existing contract and goes to the quiz list', async () => {
      await start();
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);

      page.save();

      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          { itemVersionId: 10, order: 1, points: 50 },
          { itemVersionId: 20, order: 2, points: 50 },
        ],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
      expect(navigateByUrl).toHaveBeenCalledWith(`/courses/${courseCohortId}/general`);
      expect(page.canLeave('/courses')).toBe(true);
    });

    it('creates a new question in the bank before composing the quiz', async () => {
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('HTTP no guarda estado.');

      page.save();

      expect(createItem).toHaveBeenCalledWith(
        expect.objectContaining({
          type: 'OPEN_ANSWER',
          statement: 'HTTP no guarda estado.',
          categoryIds: [77],
        }),
        courseCohortId,
      );
      // A written question is a question of the bank too: nothing asks for a unique one.
      expect((createItem.mock.calls[0][0] as { inBank?: boolean }).inBank).toBeUndefined();
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          { itemVersionId: 10, order: 1, points: 50 },
          { itemVersionId: 70, order: 2, points: 50 },
        ],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    describe('the category named after the course', () => {
      const writtenRequests = (): { categoryIds?: number[]; inBank?: boolean }[] =>
        createItem.mock.calls.map(call => call[0] as { categoryIds?: number[]; inBank?: boolean });

      it('goes once per save, before any question is created, to every question without a category', async () => {
        await start();
        await createOpenAnswer('HTTP no guarda estado.');
        await createOpenAnswer('TCP no tiene conexión.');
        createItem
          .mockReturnValueOnce(of(savedDetail))
          .mockReturnValueOnce(of({ ...savedDetail, itemId: 8, itemVersionId: 80 }));

        page.save();

        expect(findOrCreateByName).toHaveBeenCalledTimes(1);
        expect(findOrCreateByName).toHaveBeenCalledWith(courseCohortId, 'Programación IV');
        expect(writtenRequests().map(request => request.categoryIds)).toEqual([[77], [77]]);
        expect(writtenRequests().map(request => request.inBank)).toEqual([undefined, undefined]);
        expect(findOrCreateByName.mock.invocationCallOrder[0]).toBeLessThan(
          createItem.mock.invocationCallOrder[0],
        );
        expect(compose).toHaveBeenCalledTimes(1);
      });

      it('is named with the display name of the course when it has one', async () => {
        getCohortById.mockImplementation((id: string) =>
          of({ id, courseBaseName: 'Programación IV', settings: { displayName: 'PIV 2026' } }),
        );
        await start();
        await createOpenAnswer('HTTP no guarda estado.');

        page.save();

        expect(findOrCreateByName).toHaveBeenCalledWith(courseCohortId, 'PIV 2026');
      });

      it('saves the question with no category, and no error, when the category cannot be had (403)', async () => {
        findOrCreateByName.mockReturnValue(throwError(() => ({ status: 403 })));
        await start();
        await createOpenAnswer('HTTP no guarda estado.');

        page.save();

        expect(writtenRequests()[0].categoryIds).toBeUndefined();
        expect(compose).toHaveBeenCalledTimes(1);
        expect(page.submitError()).toBeNull();
      });

      it('saves the question with no category, and no error, when the course cannot be read', async () => {
        await start();
        await createOpenAnswer('HTTP no guarda estado.');
        getCohortById.mockReturnValue(throwError(() => new Error('network')));

        page.save();

        expect(findOrCreateByName).not.toHaveBeenCalled();
        expect(writtenRequests()[0].categoryIds).toBeUndefined();
        expect(compose).toHaveBeenCalledTimes(1);
        expect(page.submitError()).toBeNull();
      });

      it('is not looked for when only bank questions are composed', async () => {
        await start();
        page.addItem(firstQuestion);

        page.save();

        expect(findOrCreateByName).not.toHaveBeenCalled();
        expect(createItem).not.toHaveBeenCalled();
      });
    });

    it('HU111 - opened without a course, it creates no question and says why', async () => {
      await router.navigateByUrl('/challenges/theoretical/quizzes');
      route.snapshot = { queryParamMap: convertToParamMap({}) };
      fixture = TestBed.createComponent(ComposeQuizPageComponent);
      page = fixture.componentInstance;
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('HTTP no guarda estado.');

      page.save();

      expect(createItem).not.toHaveBeenCalled();
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitError()).toContain('abrí el desafío desde su curso');
    });

    it('keeps a question the bank rejected, opens it, and never creates the saved ones twice', async () => {
      createItem
        .mockReturnValueOnce(of(savedDetail))
        .mockReturnValueOnce(
          throwError(() => ({ error: { message: 'statement: El enunciado ya existe' } })),
        );
      await start();
      await createOpenAnswer('HTTP no guarda estado.');
      await createOpenAnswer('TCP no tiene conexión.');
      const rejectedKey = page.selected()[1].key;

      page.save();

      expect(createItem).toHaveBeenCalledTimes(2);
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
      expect(page.submitError()).toContain('No se pudo guardar la pregunta');
      // UUID-013: the raw server sentence is replaced by generic localized copy.
      expect(page.draftErrors()).toEqual({
        [rejectedKey]: { statement: 'Revisá este campo.' },
      });
      expect(page.editor()?.key).toBe(rejectedKey);
      expect(page.selected().map(selection => selection.kind)).toEqual(['bank', 'draft']);

      page.closeEditor();
      createItem.mockReturnValueOnce(of({ ...savedDetail, itemId: 8, itemVersionId: 80 }));
      page.save();

      expect(createItem).toHaveBeenCalledTimes(3);
      expect(
        createItem.mock.calls.map(call => (call[0] as { statement: string }).statement),
      ).toEqual(['HTTP no guarda estado.', 'TCP no tiene conexión.', 'TCP no tiene conexión.']);
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          { itemVersionId: 70, order: 1, points: 50 },
          { itemVersionId: 80, order: 2, points: 50 },
        ],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    it('keeps sending remaining questions when multiple 400s fail in a batch, marks all failed drafts, emits validation, and avoids duplicating the saved one (R2-3)', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);
      await createOpenAnswer('Primera pregunta inválida.');
      await createOpenAnswer('Segunda pregunta válida.');
      await createOpenAnswer('Tercera pregunta inválida.');
      const [firstKey, , thirdKey] = page.selected().map(selection => selection.key);
      const badStatement = new HttpErrorResponse({
        status: 400,
        error: { status: 400, message: 'statement: item.statement.required' },
      });
      const badFormula = new HttpErrorResponse({
        status: 400,
        error: {
          status: 400,
          message: 'criterion.formula: item.criterion.calculated.formula_invalid',
        },
      });
      createItem
        .mockReturnValueOnce(throwError(() => badStatement))
        .mockReturnValueOnce(of(savedDetail))
        .mockReturnValueOnce(throwError(() => badFormula));

      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(3);
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
      expect(saveFailed).toHaveBeenCalledWith('validation');
      expect(page.selected().map(selection => selection.kind)).toEqual(['draft', 'bank', 'draft']);
      expect(page.draftErrors()).toEqual({
        [firstKey]: { statement: 'El enunciado no puede estar vacío' },
        [thirdKey]: {
          'criterion.formula': 'La fórmula no es válida: revisá los operadores y los paréntesis',
        },
      });
      expect(page.submitError()).toBe(
        'No se pudieron guardar 2 preguntas (1, 3). Revisá los errores marcados y volvé a intentar.',
      );
      expect(page.editor()?.key).toBe(firstKey);

      page.closeEditor();
      createItem
        .mockReturnValueOnce(of({ ...savedDetail, itemId: 8, itemVersionId: 80 }))
        .mockReturnValueOnce(of({ ...savedDetail, itemId: 9, itemVersionId: 90 }));
      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(5);
      expect(compose).toHaveBeenCalledTimes(1);
    });

    it('on 503 with Retry-After, aborts remaining bank writes, shows wait seconds, does not mark draftErrors or open the editor, and emits saveFailed("unavailable") (R2-4)', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);
      await createOpenAnswer('Primera pregunta.');
      await createOpenAnswer('Segunda pregunta.');
      createItem.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 503,
              headers: new HttpHeaders({ 'Retry-After': '30' }),
            }),
        ),
      );

      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(compose).not.toHaveBeenCalled();
      expect(page.draftErrors()).toEqual({});
      expect(page.editor()).toBeNull();
      expect(page.submitError()).toBe(
        'El servicio no está disponible; probá de nuevo en 30 segundos.',
      );
      expect(saveFailed).toHaveBeenCalledWith('unavailable');
    });

    it('on 503 without Retry-After or 502 on compose, shows serviceUnavailable without seconds and emits saveFailed("unavailable") (R2-4)', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);
      await createOpenAnswer('Primera pregunta.');
      createItem.mockReturnValueOnce(
        throwError(
          () =>
            new ApiError(
              {
                type: 'about:blank',
                title: 'Unavailable',
                status: 503,
                detail: '',
                instance: '/api/theoretical-challenge/items',
                requestId: 'r-503',
              },
              'service-unavailable',
            ),
        ),
      );

      page.save(challengeId);

      expect(page.draftErrors()).toEqual({});
      expect(page.editor()).toBeNull();
      expect(page.submitError()).toBe(
        'El servicio de preguntas no está disponible en este momento. Probá de nuevo en unos minutos.',
      );
      expect(saveFailed).toHaveBeenLastCalledWith('unavailable');

      createItem.mockReturnValueOnce(of(savedDetail));
      compose.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 502 })));

      page.save(challengeId);

      expect(page.submitError()).toBe(
        'El servicio de preguntas no está disponible en este momento. Probá de nuevo en unos minutos.',
      );
      expect(saveFailed).toHaveBeenLastCalledWith('unavailable');
    });

    it('aborts remaining bank writes immediately on 403 without opening the question editor', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);
      await createOpenAnswer('Primera pregunta.');
      await createOpenAnswer('Segunda pregunta.');
      createItem.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })));

      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(1);
      expect(compose).not.toHaveBeenCalled();
      expect(page.draftErrors()).toEqual({});
      expect(page.editor()).toBeNull();
      expect(saveFailed).toHaveBeenCalledWith('other');
    });

    it('sets submitError before saveFailed("validation") fires for both single and multiple failed questions', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const observedErrors: { reason: string; submitError: string | null }[] = [];
      page.saveFailed.subscribe(reason => {
        observedErrors.push({ reason, submitError: page.submitError() });
      });
      await createOpenAnswer('Primera pregunta inválida.');
      const badStatement = new HttpErrorResponse({
        status: 400,
        error: { status: 400, message: 'statement: item.statement.required' },
      });
      createItem.mockReturnValueOnce(throwError(() => badStatement));

      page.save(challengeId);

      expect(observedErrors).toEqual([
        {
          reason: 'validation',
          submitError:
            'No se pudo guardar la pregunta 1 en tu banco: El enunciado no puede estar vacío',
        },
      ]);

      page.closeEditor();
      await createOpenAnswer('Segunda pregunta inválida.');
      const badFormula = new HttpErrorResponse({
        status: 400,
        error: {
          status: 400,
          message: 'criterion.formula: item.criterion.calculated.formula_invalid',
        },
      });
      createItem
        .mockReturnValueOnce(throwError(() => badStatement))
        .mockReturnValueOnce(throwError(() => badFormula));

      page.save(challengeId);

      expect(observedErrors).toHaveLength(2);
      expect(observedErrors[1]).toEqual({
        reason: 'validation',
        submitError:
          'No se pudieron guardar 2 preguntas (1, 2). Revisá los errores marcados y volvé a intentar.',
      });
    });

    it('preserves earlier 422 draft field errors when a later bank write aborts the batch with 503', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const saveFailed = vi.fn();
      page.saveFailed.subscribe(saveFailed);
      await createOpenAnswer('Primera pregunta inválida.');
      await createOpenAnswer('Segunda pregunta con servicio caído.');
      await createOpenAnswer('Tercera pregunta no enviada.');
      const [firstKey] = page.selected().map(selection => selection.key);
      const badStatement = new HttpErrorResponse({
        status: 422,
        error: { status: 422, message: 'statement: item.statement.required' },
      });
      createItem
        .mockReturnValueOnce(throwError(() => badStatement))
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));

      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(2);
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitError()).toBe(
        'El servicio de preguntas no está disponible en este momento. Probá de nuevo en unos minutos.',
      );
      expect(saveFailed).toHaveBeenCalledWith('unavailable');
      expect(page.editor()).toBeNull();
      expect(page.draftErrors()).toEqual({
        [firstKey]: { statement: 'El enunciado no puede estar vacío' },
      });
    });

    it('surfaces an HU51 impactRejection even when a batch has multiple failures', async () => {
      fixture.componentRef.setInput('embedded', true);
      await start();
      const observedErrors: { reason: string; submitError: string | null }[] = [];
      page.saveFailed.subscribe(reason => {
        observedErrors.push({ reason, submitError: page.submitError() });
      });
      await createOpenAnswer('Primera pregunta inválida.');
      await createOpenAnswer('Segunda pregunta de curso archivado.');
      const [firstKey] = page.selected().map(selection => selection.key);
      const badStatement = new HttpErrorResponse({
        status: 400,
        error: { status: 400, message: 'statement: item.statement.required' },
      });
      const archivedCourse = new HttpErrorResponse({
        status: 409,
        error: { status: 409, message: 'course_cohort_id: item.edit.course_archived' },
      });
      createItem
        .mockReturnValueOnce(throwError(() => badStatement))
        .mockReturnValueOnce(throwError(() => archivedCourse));

      page.save(challengeId);

      expect(createItem).toHaveBeenCalledTimes(2);
      expect(compose).not.toHaveBeenCalled();
      expect(page.submitError()).toBe(
        'La pregunta está en un curso archivado: ya no se puede editar',
      );
      expect(observedErrors).toEqual([
        {
          reason: 'other',
          submitError: 'La pregunta está en un curso archivado: ya no se puede editar',
        },
      ]);
      expect(page.draftErrors()[firstKey]).toEqual({
        statement: 'El enunciado no puede estar vacío',
      });
    });

    it('shows a safe generic message when saving fails with an unknown error', async () => {
      await start();
      page.addItem(firstQuestion);
      compose.mockReturnValue(throwError(() => null));

      page.save();

      expect(page.submitError()).toBe('No pudimos guardar el cuestionario. Volvé a intentar.');
    });

    it('explains a backend total mismatch', async () => {
      await start();
      page.addItem(firstQuestion);
      compose.mockReturnValue(
        throwError(() => ({
          error: { message: 'points: content.points.total_mismatch;sum: 90.00' },
        })),
      );

      page.save();

      expect(page.submitError()).toContain('faltan');
    });

    it('translates the 422 of a wizard quiz composed in the arcade mode (HU74)', async () => {
      await start();
      page.addItem(firstQuestion);
      compose.mockReturnValue(
        throwError(() => ({
          error: { message: 'presentation_mode: content.wizard.arcade_not_allowed' },
        })),
      );

      page.save();

      expect(page.submitError()).toContain('mago requiere el modo clásico');
    });

    it('blocks save for invalid route ids and empty quizzes', async () => {
      await start();
      expect(page.problem()?.text).toContain('Agregá al menos una pregunta');

      page.addItem(firstQuestion);
      fixture.componentRef.setInput('challengeId', 'invalid');
      fixture.detectChanges();
      expect(page.problem()?.text).toContain('identificar el desafío');

      page.save();
      expect(compose).not.toHaveBeenCalled();
    });

    it('cancels a save in flight when the page is reused for another challenge', async () => {
      const pendingCompose = new Subject<unknown>();
      compose.mockReturnValue(pendingCompose);
      await start();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      page.addItem(firstQuestion);
      page.save();
      expect(pendingCompose.observed).toBe(true);

      fixture.componentRef.setInput('challengeId', otherChallengeId);
      fixture.detectChanges();
      TestBed.tick();

      expect(pendingCompose.observed).toBe(false);
      expect(page.submitting()).toBe(false);
      expect(page.selected()).toEqual([]);
      pendingCompose.next({ contentId: 'content-1', totalPoints: 100, correction: 'IMMEDIATE' });
      expect(navigate).not.toHaveBeenCalled();
    });

    it('cancels a save in flight when the page is left', async () => {
      const pendingCompose = new Subject<unknown>();
      compose.mockReturnValue(pendingCompose);
      await start();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      page.addItem(firstQuestion);
      page.save();

      fixture.destroy();

      expect(pendingCompose.observed).toBe(false);
      pendingCompose.next({ contentId: 'content-1', totalPoints: 100, correction: 'IMMEDIATE' });
      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('leaving', () => {
    it('holds back an outside navigation until the unsaved composition is confirmed', async () => {
      await start();
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      const leaveTo = (url: string): unknown =>
        TestBed.runInInjectionContext(() =>
          unsavedChangesGuard(page, null as never, null as never, { url } as RouterStateSnapshot),
        );

      expect(leaveTo('/dashboard')).toBe(true);

      page.addItem(firstQuestion);
      expect(leaveTo('/dashboard')).toBe(false);
      expect(page.pendingNavigation()).toEqual({ kind: 'route', url: '/dashboard' });

      page.cancelNavigation();
      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(leaveTo('/dashboard')).toBe(false);

      page.confirmNavigation();
      expect(navigateByUrl).toHaveBeenCalledWith('/dashboard');
      expect(leaveTo('/dashboard')).toBe(true);
    });

    it('keeps the question being written when the professor stays instead of leaving', async () => {
      await start();
      page.addItem(firstQuestion);
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm().statement.set('¿Qué palabra clave declara una constante?');

      expect(page.canLeave('/dashboard')).toBe(false);
      fixture.detectChanges();
      expect(page.editorOpen()).toBe(false);
      expect(page.editor()).not.toBeNull();

      page.cancelNavigation();
      fixture.detectChanges();

      expect(page.editorOpen()).toBe(true);
      expect(editorForm().statement()).toBe('¿Qué palabra clave declara una constante?');
    });

    it('asks before leaving with only a question being written, and closes it when leaving', async () => {
      await start();
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      page.openNewQuestion();
      page.chooseNewType('SHORT_ANSWER');
      editorForm().statement.set('¿Qué palabra clave declara una constante?');

      expect(page.canLeave('/dashboard')).toBe(false);

      page.confirmNavigation();

      expect(page.editor()).toBeNull();
      expect(navigateByUrl).toHaveBeenCalledWith('/dashboard');
    });

    it('goes back to the questions with the back button, which the first step has not', async () => {
      await start();
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      page.addItem(firstQuestion);
      page.goToStep(1);
      fixture.detectChanges();
      expect(page.step()).toBe('review');

      element.querySelector<HTMLElement>('.page-title .back-button button')?.click();
      fixture.detectChanges();

      expect(page.step()).toBe('compose');
      expect(element.querySelector('.page-title .back-button')).toBeNull();
      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('HU110 - category filter of the bank', () => {
    const java: ItemCategory = { id: 7, name: 'Java', itemCount: 3, parentId: null };
    const theory: ItemCategory = { id: 8, name: 'Teoría', itemCount: 2, parentId: 7 };
    const sql: ItemCategory = { id: 9, name: 'SQL', itemCount: 0, parentId: null };

    beforeEach(() => courseCategories.set([sql, theory, java]));
    afterEach(() => courseCategories.set([]));

    it('offers the subcategories of the category picked in the panel and keeps the parent shown', async () => {
      await start();

      page.setStagedCategory('9');
      expect(page.stagedSubcategoryOptions()).toEqual([]);

      page.setStagedCategory('7');
      expect(page.stagedSubcategoryOptions().map(option => option.label)).toEqual([
        'Sin subcategoría',
        'Teoría',
      ]);

      page.setStagedSubcategory('8');
      expect(page.bankCategoryIds()).toEqual([8]);
      expect(page.stagedCategory()).toBe('7');
      expect(page.stagedSubcategory()).toBe('8');

      page.setStagedSubcategory('');
      expect(page.bankCategoryIds()).toEqual([7]);
      expect(page.stagedSubcategory()).toBe('');
    });

    it("asks the bank for the course with the category: the categories are the course's", async () => {
      await start();

      page.onCategoryChange('7');
      TestBed.tick();

      const request = http.expectOne(candidate => candidate.url === bankEndpoint);
      expect(request.request.params.get('categoryId')).toBe('7');
      expect(request.request.params.get('cohortId')).toBe(courseCohortId);
      request.flush({ content: [], page: 0, size: 10, total_elements: 0, total_pages: 0 });
    });

    it('lists the first-level categories only and, once one is chosen, its subcategories', async () => {
      await start();

      expect(page.categoryOptions().map(option => option.label)).toEqual([
        'Todas',
        'Sin categoría',
        'Java',
        'SQL',
      ]);
      expect(page.subcategoryOptions()).toEqual([]);

      page.onCategoryChange('7');

      expect(page.selectedCategoryValue()).toBe('7');
      expect(page.subcategoryOptions().map(option => option.label)).toEqual([
        'Todas las subcategorías',
        'Teoría',
      ]);
      expect(page.selectedSubcategoryValue()).toBe('ALL');
    });

    it('filters by a subcategory and goes back to the whole category with «Todas»', async () => {
      await start();
      page.onCategoryChange('7');

      page.onSubcategoryChange('8');

      expect(page.bankCategory()).toBe('8');
      expect(page.selectedCategoryValue()).toBe('7');
      expect(page.selectedSubcategoryValue()).toBe('8');

      page.onSubcategoryChange('ALL');

      expect(page.bankCategory()).toBe('7');
      expect(page.selectedSubcategoryValue()).toBe('ALL');
    });

    it('offers no subcategory filter for a category without subcategories', async () => {
      await start();

      page.onCategoryChange('9');

      expect(page.subcategoryOptions()).toEqual([]);
    });
  });

  describe('changing the challenge', () => {
    it('starts the next challenge from a clean composition', async () => {
      await start();
      page.addItem(firstQuestion);
      page.onNavigationChange('FORWARD_ONLY');
      page.openDetails.set(new Set(['bank-10']));
      page.bankOpen.set(false);

      fixture.componentRef.setInput('challengeId', '22222222-2222-4222-8222-222222222222');
      fixture.detectChanges();
      TestBed.tick();

      expect(page.selected()).toEqual([]);
      expect(page.navigation()).toBe('FREE');
      expect(page.openDetails().size).toBe(0);
      expect(page.bankOpen()).toBe(false);
    });

    it('HU110 - cancels a bulk category fetch in flight so its questions never land on the next challenge', async () => {
      const pendingFetchAll = new Subject<TheoryItemSummary[]>();
      fetchAll.mockReturnValue(pendingFetchAll);
      await start();
      page.onCategoryChange('7');
      TestBed.tick();
      flushBank([firstQuestion]);

      page.addAllOfFilter();
      expect(page.addingAll()).toBe(true);
      expect(pendingFetchAll.observed).toBe(true);

      fixture.componentRef.setInput('challengeId', otherChallengeId);
      fixture.detectChanges();
      TestBed.tick();

      expect(pendingFetchAll.observed).toBe(false);
      expect(page.addingAll()).toBe(false);
      pendingFetchAll.next([firstQuestion]);
      expect(page.selected()).toEqual([]);
    });
  });

  describe('navigation (HU74)', () => {
    it('composes forward only when the professor picks it', async () => {
      await start();
      page.addItem(firstQuestion);

      page.onNavigationChange('FORWARD_ONLY');
      page.save();

      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [{ itemVersionId: 10, order: 1, points: 100 }],

        'CLASSIC',
        'FORWARD_ONLY',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });
  });

  describe('random question order (HU100)', () => {
    it('composes with the random order when the professor turns it on (CA1)', async () => {
      await start();
      page.addItem(firstQuestion);

      page.onRandomOrderChange(true);
      page.save();

      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [{ itemVersionId: 10, order: 1, points: 100 }],

        'CLASSIC',
        'FREE',
        'WALKWAY',
        true,
        courseCohortId,
        undefined,
      );
    });

    it('turns the random order on from the switch in the footer', async () => {
      await start();
      page.addItem(firstQuestion);
      fixture.detectChanges();

      const toggle = element.querySelector<HTMLInputElement>(
        'app-quiz-score-footer .random-order-field input[role="switch"]',
      );
      expect(toggle?.checked).toBe(false);
      toggle?.click();
      fixture.detectChanges();

      expect(page.randomOrder()).toBe(true);
      const field = element.querySelector('app-quiz-score-footer .random-order-field');
      expect(field?.querySelector('#random-order-hint')?.textContent).toContain(
        'Cada intento ve su propio orden',
      );
      expect(field?.querySelector('generic-badge')).toBeNull();
    });

    it('has no correction switch: the challenge settings decide when the correction shows', async () => {
      await start();
      page.addItem(firstQuestion);
      fixture.detectChanges();

      expect(element.querySelector('app-quiz-score-footer .show-correction-field')).toBeNull();
    });
  });

  describe('question pool: draw for each student', () => {
    const manyQuestions = (count: number): TheoryItemSummary[] =>
      Array.from({ length: count }, (_, index) => ({
        ...firstQuestion,
        itemId: 100 + index,
        itemVersionId: 100 + index,
        statement: `Pregunta ${index + 1}`,
      }));

    it('shows the draw note inline, not as a modal, while K is every question', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(3);
      fixture.detectChanges();

      expect(page.drawsAll()).toBe(true);
      expect(element.querySelector('.draw-all-notice')?.textContent).toContain(
        'solo cambia el orden',
      );

      page.onDrawCountChange(2);
      fixture.detectChanges();

      expect(element.querySelector('.draw-all-notice')).toBeNull();
    });

    it('turns on with the same points for every question and 3 each student by default', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));

      page.onRandomDrawChange(true);

      expect(page.randomDraw()).toBe(true);
      expect(page.drawAmount()).toBe(3);
      expect(points()).toEqual(['33,33', '33,33', '33,33']);
      // What one student can score: 3 x 33,33, within the tolerance of the full score.
      expect(page.totalCents()).toBe(9999);
      expect(page.canSave()).toBe(true);
    });

    it('composes one rule over every question, with the same points and the random order', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));

      page.onRandomDrawChange(true);
      page.onDrawCountChange(2);
      page.save();

      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          { itemVersionId: 10, order: 1, points: 50, drawRule: 1 },
          { itemVersionId: 20, order: 2, points: 50, drawRule: 1 },
          { itemVersionId: 40, order: 3, points: 50, drawRule: 1 },
        ],
        'CLASSIC',
        'FREE',
        'WALKWAY',
        true,
        courseCohortId,
        [{ rule: 1, drawCount: 2 }],
      );
    });

    it('keeps the amount between 1 and the questions of the quiz', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);

      page.onDrawCountChange(9);
      expect(page.drawAmount()).toBe(3);
      page.onDrawCountChange(0);
      expect(page.drawAmount()).toBe(1);
      expect(points()).toEqual(['100,00', '100,00', '100,00']);
    });

    it('splits again when a question is added or removed while the draw is on', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      page.onRandomDrawChange(true);
      page.onDrawCountChange(2);
      expect(points()).toEqual(['50,00', '50,00']);

      page.addItem(thirdQuestion);

      // Still 2 each: three questions are worth 50 each, one student gets two of them.
      expect(page.drawAmount()).toBe(2);
      expect(points()).toEqual(['50,00', '50,00', '50,00']);
    });

    it('asks first when the draw gives every student all the questions, and saves nothing yet', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(3);

      page.save();
      fixture.detectChanges();

      expect(page.drawAllHeld()).not.toBeNull();
      expect(compose).not.toHaveBeenCalled();
      expect(element.textContent).toContain('El sorteo no cambia nada');
      expect(element.textContent).toContain(
        'Con esta configuración todos los alumnos van a ver todas las preguntas: solo cambia el orden. ¿Querés continuar?',
      );
    });

    it('tells the host that the save is waiting for an answer, when embedded', async () => {
      await start();
      fixture.componentRef.setInput('embedded', true);
      const held = vi.fn();
      page.saveHeld.subscribe(held);
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(3);

      page.save();

      expect(page.drawAllHeld()).not.toBeNull();
      expect(held).toHaveBeenCalledTimes(1);
    });

    it('continuing saves without any draw rule and keeps the random order as configured', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(3);
      page.save();

      page.saveWithoutDraw();

      expect(page.drawAllHeld()).toBeNull();
      expect(compose).toHaveBeenCalledTimes(1);
      const [, items, , , , shuffled, , drawRules] = compose.mock.calls[0] as [
        string,
        { drawRule?: number }[],
        string,
        string,
        string,
        boolean,
        string,
        unknown,
      ];
      expect(items.every(item => item.drawRule === undefined)).toBe(true);
      expect(drawRules).toBeUndefined();
      expect(shuffled).toBe(page.randomOrder());
      expect(page.submitError()).toBeNull();
    });

    it('going back saves nothing and leaves the composition as it was', async () => {
      await start();
      [firstQuestion, secondQuestion, thirdQuestion].forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(3);
      page.save();

      page.cancelDrawAll();
      fixture.detectChanges();

      expect(page.drawAllHeld()).toBeNull();
      expect(compose).not.toHaveBeenCalled();
      expect(page.randomDraw()).toBe(true);
      expect(page.drawAmount()).toBe(3);
    });

    it('a draw below the total with an open question names the reason the teacher gets', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      await createOpenAnswer('Explicá con un ejemplo.');
      page.onRandomDrawChange(true);
      page.onDrawCountChange(1);
      compose.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: {
                code: 'THEORY_CONTENT_DRAW_RULE_INVALID',
                message: 'draw_rules: content.draw_rule.teacher_review_not_allowed',
              },
            }),
        ),
      );

      page.save();

      expect(page.submitError()).toBe(
        'Las preguntas de respuesta abierta no pueden entrar en el sorteo: las corrige el profesor. Dejalas fuera del sorteo o quitá el sorteo.',
      );
    });

    it('reads the draw reason from the structured field errors too', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      await createOpenAnswer('Explicá con un ejemplo.');
      page.onRandomDrawChange(true);
      page.onDrawCountChange(1);
      compose.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: {
                code: 'THEORY_CONTENT_DRAW_RULE_INVALID',
                errors: [
                  {
                    field: 'items',
                    code: 'THEORY_CONTENT_DRAW_RULE_INVALID',
                    params: { rule: 'teacher_review_not_allowed' },
                  },
                ],
              },
            }),
        ),
      );

      page.save();

      expect(page.submitError()).toBe(
        'Las preguntas de respuesta abierta no pueden entrar en el sorteo: las corrige el profesor. Dejalas fuera del sorteo o quitá el sorteo.',
      );
    });

    it('lets an open question into the draw, with the same rule and points as the rest', async () => {
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('Explicá con un ejemplo.');

      page.onRandomDrawChange(true);
      fixture.detectChanges();

      expect(points()).toEqual(['50,00', '50,00']);
      expect(page.contentProblem()).toBeNull();
      expect(page.canSave()).toBe(true);
      page.save();

      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          expect.objectContaining({ itemVersionId: 10, order: 1, points: 50, drawRule: 1 }),
          expect.objectContaining({ order: 2, points: 50, drawRule: 1 }),
        ],
        'CLASSIC',
        'FREE',
        'WALKWAY',
        true,
        courseCohortId,
        [{ rule: 1, drawCount: 2 }],
        true,
      );
    });

    it('accepts an open question while the draw is off', async () => {
      await start();
      page.addItem(firstQuestion);
      await createOpenAnswer('Explicá con un ejemplo.');

      expect(page.canSave()).toBe(true);
    });

    it('refuses an amount whose even split does not add up to the full score', async () => {
      await start(manyQuestions(18));
      manyQuestions(18).forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);

      page.onDrawCountChange(18);

      expect(page.canSave()).toBe(false);
      expect(page.contentProblem()?.text).toContain('18');
      page.onDrawCountChange(17);
      expect(page.canSave()).toBe(true);
    });

    it('keeps asking 3 each student when the draw is turned on before the questions are added', async () => {
      await start();
      page.onRandomDrawChange(true);

      manyQuestions(10).forEach(question => page.addItem(question));

      expect(page.drawAmount()).toBe(3);
      expect(points()[0]).toBe('33,33');
    });

    it('steps over the amounts whose split does not close and stops at the last one that does', async () => {
      await start();
      manyQuestions(19).forEach(question => page.addItem(question));
      page.onRandomDrawChange(true);
      page.onDrawCountChange(17);

      expect(page.drawMore()).toBeNull();
      page.onDrawStep(1);
      expect(page.drawAmount()).toBe(17);
      page.onDrawStep(-1);
      expect(page.drawAmount()).toBe(16);
      expect(page.drawMore()).toBe(17);
    });

    it('shares the points out evenly again when the draw is turned off', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      page.onRandomDrawChange(true);
      page.onDrawCountChange(1);
      expect(points()).toEqual(['100,00', '100,00']);

      page.onRandomDrawChange(false);
      page.save();

      expect(points()).toEqual(['50,00', '50,00']);
      expect(compose).toHaveBeenCalledWith(
        challengeId,
        [
          { itemVersionId: 10, order: 1, points: 50 },
          { itemVersionId: 20, order: 2, points: 50 },
        ],
        'CLASSIC',
        'FREE',
        'WALKWAY',
        false,
        courseCohortId,
        undefined,
      );
    });

    it('drops the points, the lock and the random order switch from the screen', async () => {
      await start();
      page.addItem(firstQuestion);
      page.addItem(secondQuestion);
      fixture.detectChanges();
      expect(element.querySelector('li[app-quiz-question-row] .points')).not.toBeNull();
      expect(element.querySelector('app-quiz-score-footer .random-order-field')).not.toBeNull();

      page.onRandomDrawChange(true);
      fixture.detectChanges();

      expect(element.querySelector('li[app-quiz-question-row] .points')).toBeNull();
      expect(element.querySelector('app-quiz-score-footer .random-order-field')).toBeNull();
      expect(element.textContent).toContain('Cada alumno recibe');
    });

    describe('editing a saved pool', () => {
      const poolQuiz = (overrides: Partial<TeacherContent> = {}): TeacherContent => ({
        contentId: 'content-9',
        questions: [71, 72, 73].map((itemVersionId, index) => ({
          itemVersionId,
          itemId: itemVersionId - 60,
          statement: `Pregunta ${index + 1}`,
          type: 'TRUE_FALSE' as const,
          points: 50,
          payload: {},
          criterion: { correctValue: true },
          drawRule: 1,
        })),
        navigation: 'FREE',
        shuffleQuestions: true,
        presentationMode: 'CLASSIC',
        levelKind: 'WALKWAY',
        drawRules: [{ rule: 1, drawCount: 2 }],
        ...overrides,
      });

      async function startEditing(content: TeacherContent): Promise<void> {
        loadForEdit.mockReturnValue(
          of({ challengeId, openAttempts: 0, submittedAttempts: 0, content }),
        );
        route.snapshot = { queryParamMap: convertToParamMap({ courseCohortId }) };
        fixture.componentRef.setInput('challengeId', challengeId);
        fixture.componentRef.setInput('edit', '1');
        fixture.detectChanges();
        TestBed.tick();
        await fixture.whenStable();
        fixture.detectChanges();
      }

      it('opens a pool of one rule over every question with the draw on', async () => {
        await startEditing(poolQuiz());

        expect(page.randomDraw()).toBe(true);
        expect(page.drawAmount()).toBe(2);
        expect(page.drawBlocked()).toBeNull();
      });

      it('stays unchanged when the draw switch says what it already is, keeping its amount', async () => {
        await startEditing(poolQuiz());

        page.onRandomDrawChange(true);

        expect(page.drawAmount()).toBe(2);
        expect(page.hasUnsavedComposition()).toBe(false);
        expect(page.canLeave('/challenges')).toBe(true);
      });

      it('sends the pool back from the switch, not as it was read', async () => {
        await startEditing(poolQuiz());
        page.onDrawCountChange(2);

        page.save();

        const [, body] = update.mock.calls[0] as [string, { content: Record<string, unknown> }];
        expect(body.content['drawRules']).toEqual([{ rule: 1, drawCount: 2 }]);
        expect(body.content['shuffleQuestions']).toBe(true);
        expect(body.content['items']).toEqual([
          { itemVersionId: 71, order: 1, points: 50, drawRule: 1 },
          { itemVersionId: 72, order: 2, points: 50, drawRule: 1 },
          { itemVersionId: 73, order: 3, points: 50, drawRule: 1 },
        ]);
      });

      it('turns the pool off into questions of the quiz, shared out evenly, when the professor switches it off', async () => {
        await startEditing(poolQuiz());
        page.onRandomDrawChange(false);

        page.save();

        const [, body] = update.mock.calls[0] as [string, { content: Record<string, unknown> }];
        expect(body.content['drawRules']).toBeUndefined();
        expect(body.content['items']).toEqual([
          { itemVersionId: 71, order: 1, points: 33.33 },
          { itemVersionId: 72, order: 2, points: 33.33 },
          { itemVersionId: 73, order: 3, points: 33.34 },
        ]);
      });

      it('shows a pool with fixed questions next to drawn ones as read only', async () => {
        const mixed = poolQuiz();
        mixed.questions[0] = { ...mixed.questions[0], drawRule: undefined };
        await startEditing(mixed);

        expect(page.randomDraw()).toBe(false);
        expect(page.drawBlocked()).toBe('unsupported');
        page.onRandomDrawChange(true);
        expect(page.randomDraw()).toBe(false);
      });

      it('has no draw switch for a wizard quiz', async () => {
        await startEditing(poolQuiz({ quizMode: 'WIZARD', drawRules: undefined }));

        expect(page.drawBlocked()).toBe('wizard');
        expect(element.querySelector('.draw-field')).toBeNull();
      });

      it('never sends a draw rule for a wizard quiz, even one read with rules', async () => {
        await startEditing(poolQuiz({ quizMode: 'WIZARD' }));

        page.save();

        const [, body] = update.mock.calls[0] as [string, { content: Record<string, unknown> }];
        expect(body.content['drawRules']).toBeUndefined();
      });

      it('names the draw rule the backend refused, not the generic draw text', async () => {
        await startEditing(poolQuiz());
        page.onDrawCountChange(2);
        update.mockReturnValueOnce(
          throwError(
            () =>
              new HttpErrorResponse({
                status: 422,
                error: {
                  code: 'THEORY_CONTENT_DRAW_RULE_INVALID',
                  message: 'draw_rules: content.draw_rule.not_enough_questions',
                },
              }),
          ),
        );

        page.save();

        expect(page.submitError()).toBe('Pediste sortear más preguntas de las que hay.');
      });
    });
  });

  describe('editing a saved quiz', () => {
    const savedQuiz: TeacherContent = {
      contentId: 'content-1',
      questions: [
        {
          itemVersionId: 71,
          itemId: 7,
          statement: '¿Qué es un puerto?',
          type: 'MULTIPLE_CHOICE',
          points: 60,
          payload: { options: ['a', 'b'] },
          criterion: { correctIndex: 0 },
        },
        {
          itemVersionId: 82,
          itemId: 8,
          statement: 'Un socket es un extremo de comunicación.',
          type: 'TRUE_FALSE',
          points: 40,
          payload: {},
          criterion: { correctValue: true },
        },
      ],
      navigation: 'FORWARD_ONLY',
      shuffleQuestions: true,
      presentationMode: 'ARCADE',
      levelKind: 'TOWER',
      gradeScale: 10,
      quizMode: 'WIZARD',
    };
    const loaded = (open = 0, submitted = 0): Observable<EditableContent> =>
      of({ challengeId, openAttempts: open, submittedAttempts: submitted, content: savedQuiz });

    async function startEditing(): Promise<void> {
      fixture.componentRef.setInput('challengeId', challengeId);
      fixture.componentRef.setInput('edit', '1');
      fixture.detectChanges();
      TestBed.tick();
      await fixture.whenStable();
      fixture.detectChanges();
    }

    it('does not ask for a saved quiz when it is composing a new one', async () => {
      await start();

      expect(loadForEdit).not.toHaveBeenCalled();
      expect(page.editLoad()).toBe('idle');
    });

    it('opens the saved questions with their points in the quiz scale, navigation and random order', async () => {
      loadForEdit.mockReturnValue(loaded());

      await startEditing();

      expect(loadForEdit).toHaveBeenCalledWith(challengeId);
      expect(page.editLoad()).toBe('ready');
      expect(page.selected().map(selection => selection.key)).toEqual(['bank-71', 'bank-82']);
      // The quiz is graded on 10: 60 and 40 on 100 read as 6 and 4, out of 10.
      expect(page.gradeScale()).toBe(10);
      expect(points()).toEqual(['6,00', '4,00']);
      expect(page.navigation()).toBe('FORWARD_ONLY');
      expect(page.randomOrder()).toBe(true);
      expect(element.textContent).toContain('Editar cuestionario');
      expect(element.textContent).toContain('¿Qué es un puerto?');
    });

    it('counts a question edited in the drawer as an unsaved change of the quiz', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      expect(page.hasUnsavedComposition()).toBe(false);

      getItem.mockReturnValue(
        of({ ...firstDetail, itemId: 7, itemVersionId: 71, statement: '¿Qué es un puerto?' }),
      );
      page.editQuestion('bank-71');
      editorForm().statement.set('¿Qué es un puerto de red?');
      page.confirmEditor();

      expect(page.questionRows()[0].pendingBankWrite).toBe(true);
      expect(page.hasUnsavedComposition()).toBe(true);
    });

    it('opens a quiz that already has attempts and says they keep their version', async () => {
      loadForEdit.mockReturnValue(loaded(1, 2));

      await startEditing();

      expect(page.editLoad()).toBe('ready');
      expect(page.selected().length).toBe(2);
      expect(page.editAttempts()).toEqual({ open: 1, submitted: 2 });
      expect(element.textContent).toContain('Este cuestionario tiene 2 entregas.');
      expect(element.textContent).toContain(
        '1 intento abierto conserva las preguntas y puntajes con los que empezó.',
      );
      expect(element.textContent).toContain('Agregar preguntas no cambia las notas ya dadas');
      expect(element.textContent).toContain('pueden subir o bajar');
    });

    it('offers to try again when the quiz cannot be loaded', async () => {
      loadForEdit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

      await startEditing();
      expect(page.editLoad()).toBe('failed');
      expect(element.querySelector('.workspace')).toBeNull();

      loadForEdit.mockReturnValue(loaded());
      page.retryEdit();
      expect(page.editLoad()).toBe('ready');
      expect(page.selected().length).toBe(2);
    });

    it('composes a new quiz when the challenge has none yet', async () => {
      loadForEdit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));

      await startEditing();

      expect(page.editLoad()).toBe('ready');
      expect(page.selected()).toEqual([]);
    });

    it('refuses to edit a quiz the teacher may not touch instead of offering a retry', async () => {
      loadForEdit.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));

      await startEditing();

      expect(page.editLoad()).toBe('forbidden');
      expect(element.textContent).toContain('No podés editar este desafío');
      expect(element.querySelector('.workspace')).toBeNull();
    });

    it('saves by replacing the quiz, sending back what the composer cannot change', async () => {
      loadForEdit.mockReturnValue(loaded());
      route.snapshot = {
        queryParamMap: convertToParamMap({ courseCohortId, returnUrl: '/courses' }),
      };
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      await startEditing();

      page.save();

      // It replaces the version it loaded, without asking for the current one again.
      expect(loadForEdit).toHaveBeenCalledTimes(1);
      expect(compose).not.toHaveBeenCalled();
      expect(update).toHaveBeenCalledWith('content-1', {
        content: {
          challengeId,
          items: [
            { itemVersionId: 71, order: 1, points: 60 },
            { itemVersionId: 82, order: 2, points: 40 },
          ],
          presentationMode: 'ARCADE',
          navigation: 'FORWARD_ONLY',
          levelKind: 'TOWER',
          shuffleQuestions: true,
          gradeScale: 10,
          quizMode: 'WIZARD',
          courseCohortId,
        },
        questionEdits: [],
      });
      expect(navigateByUrl).toHaveBeenCalledWith('/courses');
    });

    it('sends back the question pool of the quiz, so replacing it keeps the draw', async () => {
      const [first, second] = savedQuiz.questions;
      loadForEdit.mockReturnValue(
        of({
          challengeId,
          openAttempts: 0,
          submittedAttempts: 0,
          content: {
            ...savedQuiz,
            quizMode: 'STANDARD',
            questions: [
              { ...first, drawRule: 1 },
              { ...second, drawRule: 1 },
            ],
            drawRules: [{ rule: 1, drawCount: 1 }],
          },
        }),
      );
      await startEditing();

      page.save();

      const sent = update.mock.calls[0]?.[1] as EditContentRequest | undefined;
      expect(sent?.content.items.map(item => item.drawRule)).toEqual([1, 1]);
      expect(sent?.content.drawRules).toEqual([{ rule: 1, drawCount: 1 }]);
    });

    it('sends the course the quiz belongs to, not the course of the page', async () => {
      const quizCohortId = '33333333-3333-4333-8333-333333333333';
      loadForEdit.mockReturnValue(
        of({
          challengeId,
          openAttempts: 0,
          submittedAttempts: 0,
          content: savedQuiz,
          courseCohortId: quizCohortId,
        }),
      );
      await startEditing();
      page.onRandomOrderChange(false);

      page.save();

      const sent = update.mock.calls[0]?.[1] as EditContentRequest | undefined;
      expect(sent?.content.courseCohortId).toBe(quizCohortId);
    });

    it('guarda solo los puntajes por /points después de consultar el impacto', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      const catalog = TestBed.inject(ContentCatalogService);
      const impact = vi.spyOn(catalog, 'pointsImpact');
      const updatePoints = vi.spyOn(catalog, 'updatePoints');
      page.selected.update(selections =>
        selections.map((selection, index) => ({
          ...selection,
          pointsInput: index === 0 ? '7,00' : '3,00',
        })),
      );

      page.save();

      expect(impact).toHaveBeenCalledWith('content-1', [
        { itemVersionId: 71, order: 1, points: 70 },
        { itemVersionId: 82, order: 2, points: 30 },
      ]);
      expect(updatePoints).toHaveBeenCalledTimes(1);
      expect(update).not.toHaveBeenCalled();
      expect(page.pointsImpactCount()).toBeNull();
    });

    it('pide confirmación cuando el cambio de puntajes recalcula entregas', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      const catalog = TestBed.inject(ContentCatalogService);
      vi.spyOn(catalog, 'pointsImpact').mockReturnValue(of({ affectedCount: 3 }));
      const updatePoints = vi.spyOn(catalog, 'updatePoints');
      page.selected.update(selections =>
        selections.map((selection, index) => ({
          ...selection,
          pointsInput: index === 0 ? '7,00' : '3,00',
        })),
      );

      page.save();
      expect(page.pointsImpactCount()).toBe(3);
      expect(updatePoints).not.toHaveBeenCalled();
      page.confirmPoints();
      expect(updatePoints).toHaveBeenCalledTimes(1);
    });

    it('saves a weighting change without asking when the backend counts no delivery it reaches (QA H-01)', async () => {
      loadForEdit.mockReturnValue(loaded(0, 2));
      await startEditing();
      const catalog = TestBed.inject(ContentCatalogService);
      vi.spyOn(catalog, 'pointsImpact').mockReturnValue(of({ affectedCount: 0 }));
      const updatePoints = vi.spyOn(catalog, 'updatePoints');
      page.selected.update(selections =>
        selections.map((selection, index) => ({
          ...selection,
          pointsInput: index === 0 ? '7,00' : '3,00',
        })),
      );

      page.save();
      fixture.detectChanges();

      expect(page.pointsImpactCount()).toBeNull();
      expect(updatePoints).toHaveBeenCalledTimes(1);
    });

    it('drops the confirmation of a weighting change when the page moves to another challenge', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      const catalog = TestBed.inject(ContentCatalogService);
      vi.spyOn(catalog, 'pointsImpact').mockReturnValue(of({ affectedCount: 3 }));
      const updatePoints = vi.spyOn(catalog, 'updatePoints');
      page.selected.update(selections =>
        selections.map((selection, index) => ({
          ...selection,
          pointsInput: index === 0 ? '7,00' : '3,00',
        })),
      );
      page.save();
      expect(page.pointsImpactCount()).toBe(3);

      fixture.componentRef.setInput('challengeId', 'another-challenge');
      fixture.detectChanges();
      TestBed.tick();

      expect(page.pointsImpactCount()).toBeNull();
      page.confirmPoints();
      expect(updatePoints).not.toHaveBeenCalled();
    });

    it('says read only only once the course of the link has answered', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      const context = TestBed.inject(CohortContextFacade) as unknown as {
        cohort: WritableSignal<{ id: string } | null>;
        canWrite: WritableSignal<boolean>;
        isLoading: WritableSignal<boolean>;
      };
      context.canWrite.set(false);
      context.cohort.set(null);
      context.isLoading.set(true);
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'Cuestionario de solo lectura',
      );

      context.isLoading.set(false);
      context.cohort.set({ id: courseCohortId });
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'Cuestionario de solo lectura',
      );
    });

    it('opens each conflict form empty and closes it on cancel', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();
      page.selectConflict('corr-a');
      page.conflictPoints.set('50');
      page.conflictReason.set('motivo de A');

      page.selectConflict('corr-b');

      expect(page.selectedConflict()).toBe('corr-b');
      expect(page.conflictPoints()).toBe('');
      expect(page.conflictReason()).toBe('');
      page.cancelConflict();
      expect(page.selectedConflict()).toBeNull();
    });

    it('sends the edit of a saved question with the replacement instead of writing it to the bank first', async () => {
      loadForEdit.mockReturnValue(loaded());
      getItem.mockReturnValue(of({ ...firstDetail, itemId: 7, itemVersionId: 71 }));
      await startEditing();

      page.editQuestion('bank-71');
      // A saved question is the quiz's own copy: the drawer says where its changes go.
      expect(page.editorSubtitle()).toContain('versión nueva del cuestionario');
      editorForm().statement.set('¿Qué es un puerto TCP?');
      page.confirmEditor();
      page.save();

      expect(updateItem).not.toHaveBeenCalled();
      expect(update).toHaveBeenCalledWith(
        'content-1',
        expect.objectContaining({
          content: expect.objectContaining({
            items: [
              { itemVersionId: 71, order: 1, points: 60 },
              { itemVersionId: 82, order: 2, points: 40 },
            ],
          }) as unknown,
          questionEdits: [
            {
              itemId: 7,
              question: expect.objectContaining({ statement: '¿Qué es un puerto TCP?' }) as unknown,
            },
          ],
        }),
      );
    });

    it('saves a quiz that has attempts as a new version, like any other edit', async () => {
      loadForEdit.mockReturnValue(loaded(1, 0));
      await startEditing();

      page.save();

      expect(update).toHaveBeenCalledWith(
        'content-1',
        expect.objectContaining({ questionEdits: [] }),
      );
      expect(page.submitError()).toBeNull();
    });

    it('keeps the edit after a conflict and describes its state without assuming another writer', async () => {
      loadForEdit.mockReturnValue(loaded());
      update.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, message: 'el contenido no es el vigente del desafio' },
            }),
        ),
      );
      const navigateByUrl = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      await startEditing();

      page.save();

      expect(update).toHaveBeenCalledTimes(1);
      expect(page.submitError()).toContain(
        'No pudimos guardar el cuestionario con su estado actual',
      );
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('goes back to 100 when it composes a new quiz after editing one on 10', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();

      fixture.componentRef.setInput('edit', undefined);
      fixture.detectChanges();
      TestBed.tick();

      expect(page.gradeScale()).toBe(100);
    });

    it('lets the professor leave a quiz that was only opened, but asks after a change', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();

      expect(page.canLeave('/challenges')).toBe(true);

      page.removeSelection('bank-82');

      expect(page.canLeave('/challenges')).toBe(false);
    });

    it('asks before leaving when only the navigation or the random order changed', async () => {
      loadForEdit.mockReturnValue(loaded());
      await startEditing();

      page.randomOrder.set(false);

      expect(page.canLeave('/challenges')).toBe(false);
    });

    it('does not open a quiz whose saved question came without its item', async () => {
      loadForEdit.mockReturnValue(
        of({
          challengeId,
          openAttempts: 0,
          submittedAttempts: 0,
          content: { ...savedQuiz, questions: [{ ...savedQuiz.questions[0], itemId: undefined }] },
        }),
      );

      await startEditing();

      expect(page.editLoad()).toBe('failed');
      expect(page.selected()).toEqual([]);
    });

    describe('audience of a saved quiz (P6)', () => {
      const stored = (mode: 'ALL' | 'RESTRICTED', groupIds: string[] = []) => ({
        mode,
        groups: groupIds.map(id => ({ id, name: 'Comisión A' })),
        students: [],
        updatedBy: null,
        updatedAt: null,
      });
      const audienceUrl = (req: { url: string }): boolean =>
        req.url.endsWith(`/by-challenge/${challengeId}/audience`);

      it('offers the audience picker when editing, starting from the stored audience', async () => {
        loadForEdit.mockReturnValue(loaded());
        await startEditing();
        http
          .expectOne(req => req.method === 'GET' && audienceUrl(req))
          .flush(stored('RESTRICTED', ['g-1']));
        fixture.detectChanges();
        page.goToStep(1);
        fixture.detectChanges();

        const picker = fixture.debugElement.query(By.directive(ChallengeAudiencePickerComponent));
        expect(picker).toBeTruthy();
        const component = picker.componentInstance as ChallengeAudiencePickerComponent;
        expect(component.mode()).toBe('RESTRICTED');
        expect(component.groupIds()).toEqual(['g-1']);
      });

      it('does not write the audience again when the professor did not change it', async () => {
        loadForEdit.mockReturnValue(loaded());
        await startEditing();
        http.expectOne(req => req.method === 'GET' && audienceUrl(req)).flush(stored('ALL'));

        page.save();

        expect(update).toHaveBeenCalledTimes(1);
        expect(http.match(req => req.method === 'PUT')).toEqual([]);
      });

      it('does not let the quiz be saved with «some» chosen and nobody picked, and says why', async () => {
        loadForEdit.mockReturnValue(loaded());
        await startEditing();
        http.expectOne(req => req.method === 'GET' && audienceUrl(req)).flush(stored('ALL'));
        expect(page.canSave()).toBe(true);

        page.goToStep(1);
        fixture.detectChanges();
        page.onAudienceChange({ mode: 'RESTRICTED', groups: [], students: [] });
        fixture.detectChanges();

        expect(page.audienceNobody()).toBe(true);
        expect(page.canSave()).toBe(false);
        expect(page.problem()?.text).toContain('No marcaste ningún grupo ni alumno');
        expect(element.querySelector('.audience-validation')?.textContent).toContain(
          'No marcaste ningún grupo ni alumno',
        );
        const saveButton = element.querySelector<HTMLButtonElement>(
          'app-quiz-review-step generic-button[variant="primary"] button',
        );
        expect(saveButton).not.toBeNull();
        expect(saveButton?.disabled).toBe(true);

        page.onAudienceChange({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
        fixture.detectChanges();
        expect(page.canSave()).toBe(true);
        expect(element.querySelector('.audience-validation')).toBeNull();
        expect(saveButton?.disabled).toBe(false);
      });

      it('writes the audience only when the professor changed it, after the quiz is saved', async () => {
        loadForEdit.mockReturnValue(loaded());
        await startEditing();
        http.expectOne(req => req.method === 'GET' && audienceUrl(req)).flush(stored('ALL'));

        page.onAudienceChange({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
        page.save();

        expect(update).toHaveBeenCalledTimes(1);
        const put = http.expectOne(req => req.method === 'PUT' && audienceUrl(req));
        expect(put.request.body).toEqual({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
        put.flush(stored('RESTRICTED', ['g-1']));
        expect(page.audienceSaveFailed()).toBe(false);
      });
    });
  });

  describe('breadcrumb hierarchy', () => {
    it('binds course hierarchy when opened from course context', async () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      fixture = TestBed.createComponent(ComposeQuizPageComponent);
      expect(bound).toBeDefined();
      // The course is read by a resource: wait for the crumb instead of for the whole page to settle.
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(bound?.()).toEqual([
          { label: 'Mis cursos', path: '/courses' },
          {
            label: 'Programación IV',
            path: `/courses/${courseCohortId}/general`,
          },
        ]);
      });
      expect(JSON.stringify(bound?.())).not.toContain('/challenges');
    });

    it('returns null when standalone without course context', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      route.snapshot = { queryParamMap: convertToParamMap({}) };
      fixture = TestBed.createComponent(ComposeQuizPageComponent);
      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toBeNull();
    });
  });
  describe('create with AI', () => {
    const aiItems: TheoryItem[] = [firstQuestion, secondQuestion, thirdQuestion].map(item => ({
      ...item,
      payload: {},
      criterion: {},
    }));
    const aiResult = (overrides: Partial<AiQuizResult> = {}): AiQuizResult => ({
      requestId: 'req-1',
      items: aiItems,
      imports: aiItems.map((_item, index) => ({
        position: index + 1,
        outcome: 'created' as const,
      })),
      skipped: 0,
      ...overrides,
    });
    const aiButton = (): HTMLElement | undefined =>
      [...element.querySelectorAll<HTMLElement>('.head-buttons generic-button')].find(button =>
        button.textContent?.includes('Crear con IA'),
      );

    beforeEach(() => {
      courseAiEnabled = true;
    });

    it('offers "Crear con IA" when the quiz is composed for a course', async () => {
      await start();
      expect(aiButton()).toBeDefined();
      expect(page.aiQuizCohortId()).toBe(courseCohortId);
    });

    it('hides "Crear con IA" when the course does not allow AI', async () => {
      courseAiEnabled = false;
      await start();
      expect(page.canCreateAiQuiz()).toBe(false);
      expect(aiButton()).toBeUndefined();
    });

    it('opens the dialog from its button, and it reads the material of that course', async () => {
      await start();
      expect(element.querySelector('app-ai-quiz-dialog')).toBeNull();

      aiButton()?.querySelector('button')?.click();
      fixture.detectChanges();
      TestBed.tick();

      expect(page.aiQuizOpen()).toBe(true);
      expect(element.querySelector('app-ai-quiz-dialog')).not.toBeNull();
      http
        .expectOne(
          candidate =>
            candidate.url === `/api/llm/v1/courses/${courseCohortId}/generation-material/documents`,
        )
        .flush({ items: [] });
    });

    const openAiDialog = (): AiQuizDialogComponent => {
      aiButton()?.querySelector('button')?.click();
      fixture.detectChanges();
      return fixture.debugElement.query(By.directive(AiQuizDialogComponent))
        .componentInstance as AiQuizDialogComponent;
    };

    it('starts the request from the challenge being composed, as plain text', async () => {
      authoredCatalog = [
        {
          id: challengeId,
          title: '<p>Normalización</p>',
          description: '<p>Formas normales de <strong>1FN a 3FN</strong>.</p>',
          difficulty: 'ADVANCED',
        },
      ];
      await start();

      expect(openAiDialog().context()).toEqual({
        title: 'Normalización',
        description: 'Formas normales de 1FN a 3FN.',
        difficulty: 'ADVANCED',
      });
      TestBed.tick();
      http
        .expectOne(
          candidate =>
            candidate.url === `/api/llm/v1/courses/${courseCohortId}/generation-material/documents`,
        )
        .flush({ items: [] });
    });

    it('takes what the page that holds it is writing, ahead of everything else', async () => {
      fixture.componentRef.setInput('hostChallenge', {
        title: 'Transacciones',
        description: 'ACID',
        difficulty: 'BASIC',
      });
      await start();

      expect(openAiDialog().context()).toEqual({
        title: 'Transacciones',
        description: 'ACID',
        difficulty: 'BASIC',
      });
      TestBed.tick();
      http
        .expectOne(
          candidate =>
            candidate.url === `/api/llm/v1/courses/${courseCohortId}/generation-material/documents`,
        )
        .flush({ items: [] });
    });

    it('takes the challenge the previous screen handed over, as plain text', async () => {
      const getState = vi.spyOn(TestBed.inject(Location), 'getState').mockReturnValue({
        challenge: {
          id: challengeId,
          title: '<p>Joins</p>',
          description: '<p>INNER y <em>OUTER</em> JOIN.</p>',
          type: 'THEORETICAL',
          difficulty: 'BASIC',
          retries: 3,
          approvalThreshold: 70,
          currentVersion: 1,
        },
      });
      try {
        await start();

        expect(page.aiQuizContext()).toEqual({
          title: 'Joins',
          description: 'INNER y OUTER JOIN.',
          difficulty: 'BASIC',
        });
      } finally {
        getState.mockRestore();
      }
    });

    it('falls back to the title of the link when no challenge is known yet', async () => {
      route.snapshot = {
        queryParamMap: convertToParamMap({ courseCohortId, title: 'Árboles B' }),
      };
      // The page reads its query params when it is created: it is created again with the title.
      fixture.destroy();
      fixture = TestBed.createComponent(ComposeQuizPageComponent);
      page = fixture.componentInstance;
      element = fixture.nativeElement as HTMLElement;
      await start();

      expect(page.aiQuizContext()).toEqual({
        title: 'Árboles B',
        description: '',
        difficulty: undefined,
      });
    });

    it('does not offer it without a course: the questions would have nowhere to land', async () => {
      route.snapshot = { queryParamMap: convertToParamMap({}) };
      // The page reads its query params when it is created: it is created again without the course.
      fixture.destroy();
      fixture = TestBed.createComponent(ComposeQuizPageComponent);
      page = fixture.componentInstance;
      element = fixture.nativeElement as HTMLElement;
      await start();
      expect(aiButton()).toBeUndefined();
      expect(page.aiQuizCohortId()).toBeUndefined();
    });

    const aiDraft = (status: 'PENDING' | 'DISCARDED' = 'PENDING'): AiQuizDraft => ({
      requestId: 'req-1',
      draft: {
        generationRequestId: 'req-1',
        version: 1,
        status: 'IN_REVIEW',
        counts: { pending: 2, approved: 0, discarded: 0 },
        questions: [1, 2].map(position => ({
          id: `q-${position}`,
          position,
          type: 'MULTIPLE_CHOICE' as const,
          difficulty: 'MEDIUM' as const,
          statement: `¿Pregunta generada ${position}?`,
          options: ['Uno', 'Dos'],
          correctOptionIndex: 0,
          reviewStatus: status,
          edited: false,
          regenerationsUsed: 0,
          regenerationsLeft: 3,
          generationFailed: false,
          failureReasons: [],
        })),
      },
    });

    it('in the wizard, ticks the drafts in the panel and closes it once they are added (2.11d, 2.11f)', async () => {
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('wizard', true);
      await start();
      page.openAddPanel();
      expect(page.aiTabVisited()).toBe(false);

      page.onAddTab('ai');
      page.onAiDraftGenerated(aiDraft());
      fixture.detectChanges();

      expect(page.aiTabVisited()).toBe(true);
      expect(page.pickedLines().map(line => [line.key, line.origin])).toEqual([
        ['ai-q-1', 'ai'],
        ['ai-q-2', 'ai'],
      ]);
      // In the wizard the drafts are reviewed in the panel, not in the quiz list.
      expect(element.querySelector('.ai-review')).toBeNull();

      page.onAiDraftAdded({ requestId: 'req-1', items: [], imports: [], skipped: 0 });

      expect(page.addOpen()).toBe(false);
      expect(page.aiDraft()).toBeNull();
      expect(page.pickedLines()).toEqual([]);
    });

    it('shows the generated questions to review in the quiz, without adding any yet', async () => {
      await start();
      page.onAiDraftGenerated(aiDraft());
      fixture.detectChanges();

      expect(element.querySelector('app-ai-draft-review')).not.toBeNull();
      expect(element.textContent).toContain('2 por revisar · 0 aprobadas');
      expect(page.selected()).toEqual([]);
      // One review at a time: a second request would hide the first one.
      expect(aiButton()?.querySelector('button')?.disabled).toBe(true);
    });

    it('lists the generated questions inside the scrolling quiz list, numbered after its questions', async () => {
      await start();
      page.addItem(firstQuestion);
      page.onAiDraftGenerated(aiDraft());
      fixture.detectChanges();

      // One list with one scroll: the review is not a box above it that the frame cuts off.
      const frame = element.querySelector('.quiz-list-frame');
      expect(frame?.querySelector('app-ai-draft-review')).not.toBeNull();
      const numbers = [...(frame?.querySelectorAll('li[app-quiz-question-row]') ?? [])].map(row =>
        row.querySelector('.question-number')?.textContent?.trim(),
      );
      expect(numbers).toEqual(['1', '2', '3']);
    });

    it('shows the generated questions as cards too when the list is in cards view', async () => {
      await start();
      page.addItem(firstQuestion);
      page.onAiDraftGenerated(aiDraft());
      page.listView.set('cards');
      fixture.detectChanges();

      const rows = [...element.querySelectorAll('.quiz-list-frame li[app-quiz-question-row]')];
      expect(rows).toHaveLength(3);
      expect(rows.every(row => row.classList.contains('is-compact'))).toBe(true);
    });

    it('shows the generated questions even before the quiz has any question', async () => {
      await start();
      page.onAiDraftGenerated(aiDraft());
      fixture.detectChanges();

      expect(element.querySelector('.quiz-list-frame generic-empty-state')).toBeNull();
      expect(element.querySelector('.quiz-list-frame app-ai-draft-review')).not.toBeNull();
    });

    it('adds only what the review approved, splits the points evenly and keeps composing (CA2, CA7)', async () => {
      await start();
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      page.onAiDraftGenerated(aiDraft());
      page.onAiDraftAdded(aiResult());
      fixture.detectChanges();

      expect(page.step()).toBe('compose');
      expect(element.querySelector('app-ai-draft-review')).toBeNull();
      expect(page.selected().map(selection => selection.kind)).toEqual(['bank', 'bank', 'bank']);
      // Each question gets the same share rounded to the cent: 3 x 33,33 is 99,99; the save
      // normalizes the final request to 100 without changing the balanced values shown here.
      expect(points()).toEqual(['33,33', '33,33', '33,33']);
      expect(page.totalLabel()).toBe('100,00');
      // Told by a toast that goes away on its own, not by a notice that stays over the quiz.
      expect(success).toHaveBeenCalledWith(
        expect.stringContaining('Se agregaron 3 preguntas generadas con IA'),
      );
      expect(element.textContent).not.toContain('Preguntas de IA agregadas');
      // Nothing is saved until the professor says so (CA3).
      expect(compose).not.toHaveBeenCalled();
    });

    it('says how many approved questions the bank rejected, not the ones left out (CA6)', async () => {
      await start();
      const warning = vi.spyOn(TestBed.inject(ToastService), 'warning');
      page.onAiDraftAdded(
        aiResult({
          items: aiItems.slice(0, 2),
          imports: [
            { position: 1, outcome: 'created' },
            { position: 2, outcome: 'existing' },
            { position: 3, outcome: 'failed', reason: 'rechazada' },
          ],
          skipped: 4,
        }),
      );
      fixture.detectChanges();
      expect(points()).toEqual(['50,00', '50,00']);
      expect(warning).toHaveBeenCalledWith(
        expect.stringContaining(
          'Se agregaron 2 preguntas generadas con IA. 1 no se pudo guardar en el banco',
        ),
      );
    });

    it('closes the review without adding anything', async () => {
      await start();
      page.onAiDraftGenerated(aiDraft());
      page.onAiDraftDismissed();
      fixture.detectChanges();

      expect(element.querySelector('app-ai-draft-review')).toBeNull();
      expect(page.selected()).toEqual([]);
    });

    describe('saving with AI questions still to review', () => {
      it('asks first, and saves without them when the professor goes on', async () => {
        await start();
        vi.spyOn(router, 'navigate').mockResolvedValue(true);
        page.addItem(firstQuestion);
        page.onAiDraftGenerated(aiDraft());

        page.save();
        fixture.detectChanges();

        expect(compose).not.toHaveBeenCalled();
        expect(element.textContent).toContain('Quedan 2 preguntas de IA por revisar');

        page.saveWithoutAiQuestions();

        expect(compose).toHaveBeenCalledTimes(1);
        expect(page.aiDraft()).toBeNull();
      });

      it('goes back to the review when the professor wants to look at them', async () => {
        await start();
        page.addItem(firstQuestion);
        page.onAiDraftGenerated(aiDraft());
        page.goToStep(1);

        page.save();
        page.reviewAiQuestions();
        fixture.detectChanges();

        expect(compose).not.toHaveBeenCalled();
        expect(page.step()).toBe('compose');
        expect(page.aiDraft()).not.toBeNull();
        expect(element.textContent).not.toContain('Quedan 2 preguntas de IA por revisar');
      });

      it('does not ask when every generated question was discarded', async () => {
        await start();
        vi.spyOn(router, 'navigate').mockResolvedValue(true);
        page.addItem(firstQuestion);
        page.onAiDraftGenerated(aiDraft('DISCARDED'));

        page.save();

        expect(compose).toHaveBeenCalledTimes(1);
      });
    });

    it('goes to the review of the draft when the flow leaves it to be reviewed by hand', async () => {
      const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      await start();
      page.aiQuizOpen.set(true);
      page.onAiQuizReviewDraft('req-9');
      expect(page.aiQuizOpen()).toBe(false);
      expect(navigate).toHaveBeenCalledWith([
        '/challenges/theoretical/generator',
        courseCohortId,
        'requests',
        'req-9',
      ]);
    });
  });
});
