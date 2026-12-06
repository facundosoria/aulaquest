import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { DebugElement, signal } from '@angular/core';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';

import { BehaviorSubject, NEVER, Subject, of, throwError } from 'rxjs';
import { expect, it, vi } from 'vitest';

import { GenericInput, GenericSelect, GenericTabs } from '@2026-p4-fe/ui';

import { ApiError } from '../../../../../core/models/problem-details.model';
import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import {
  JAVA_LANGUAGE,
  LanguageDescriptor,
  languageDefinition,
} from '../../data-access/language-registry';
import {
  fakeLanguageCatalog,
  provideFakeLanguageCatalog,
} from '../../data-access/language-catalog-testing';
import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
} from '../../data-access/challenge-authoring.service';
import { WriteHttpResponseError } from '../../data-access/write-http-error';
import {
  AUTHORING_DRAFT_VERSION,
  readAuthoringDraft,
  writeAuthoringDraft,
} from '../../data-access/authoring-draft.store';
import { DRAFT_STORAGE, MemoryDraftStorage } from '../../data-access/workspace-draft.store';
import {
  FakeTechnologySelectionStore,
  provideFakeTechnologySelection,
  resolvedSelection,
} from '../../data-access/technology-selection-testing';
import { TechnologySelectionStore } from '../../data-access/technology-selection.store';
import { TechnologySelectorComponent } from '../../ui/technology-selector/technology-selector.component';
import { TechnologyCompositionSummaryComponent } from '../../ui/technology-composition-summary/technology-composition-summary.component';
import { WebStackSelectorComponent } from '../../ui/web-stack-selector/web-stack-selector.component';
import { ChallengeType } from '../../data-access/practical-challenges.models';
import { ChallengeProvisioningPoller } from '../../data-access/challenge-provisioning.poller';
import { emptySqlAnswerKey, toSqlAnswerKeyFile } from '../../data-access/sql-answer-key';
import { InlineAuthoringWorkbenchComponent } from '../../ui/inline-authoring-workbench/inline-authoring-workbench.component';
import { ChallengeContentPageComponent } from './challenge-content-page.component';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { TeachingOptionsService } from '../../../data-access/teaching-options.service';
import { ChallengesService } from '../../../data-access/challenges.service';

describe('ChallengeContentPageComponent', () => {
  const DEFAULT_HAND_OFF_TYPE = ChallengeType.AlgorithmsWithAutomaticTests;
  const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
  const SECTION_ID = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
  const RETURN_URL = '/courses/12/sections/34?tab=challenges';
  const params = new BehaviorSubject<ParamMap>(convertToParamMap({}));
  const resourceStub = {
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
    hasValue: (): boolean => false,
    value: (): unknown => undefined,
    reload: vi.fn(),
  };

  const serviceStub = {
    challenge: { ...resourceStub },
    templateFiles: { ...resourceStub },
    contentStatus: { ...resourceStub },
    select: vi.fn(),
    reload: vi.fn(),
    ensureFromMotor: vi.fn(),
    updateStatement: vi.fn(),
    syncTemplate: vi.fn(),
    provisioningHint: (): unknown => undefined,
    provisioningStatus: vi.fn(),
    retryProvisioning: vi.fn(),
    readTemplateBaseline: vi.fn(),
    adoptBaselineRefs: vi.fn(),
    templateResourceRefs: vi.fn((): { ref: string; sha: string | null }[] => []),
  };

  const SETUP_COMMIT_MESSAGE = 'Update challenge content';
  const expectSynced = (
    files: readonly { path: string; content: string }[],
    deleted: readonly string[] = [],
  ): void => {
    expect(serviceStub.syncTemplate).toHaveBeenCalledWith(files, deleted, SETUP_COMMIT_MESSAGE);
  };

  const readyChallenge = {
    id: 'challenge-1',
    title: 'Suma',
    statement: 'Consigna',
    difficulty: 'BASIC',
    type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    language: 'JAVA',
    repositoryUrl: 'https://git.test/org/repo',
    versionCommitSha: 'sha-0',
    // The page keeps the editor behind the "creating the repository" notice until the
    // provisioning status is READY, so a ready fixture has to say so.
    provisioningStatus: 'READY',
  };

  let fixture: ComponentFixture<ChallengeContentPageComponent>;
  let storage: MemoryDraftStorage;

  /** The engine keeps the name of the challenge; the SQL setup reads and renames it there. */
  const engineVersion = {
    id: 'version-1',
    versionNumber: 3,
    title: 'Clientes',
    description: 'Ejercicio de SQL',
    difficulty: 'BASIC',
    mandatory: false,
    retries: 2,
    approvalThreshold: 60,
    dueDate: '2026-11-30T23:59:00',
    changedFields: [],
    createdBy: 'professor-1',
    createdAt: '2026-10-01T00:00:00',
  };
  const engineResource = (value: unknown): typeof resourceStub => ({
    ...resourceStub,
    hasValue: (): boolean => true,
    value: (): unknown => value,
  });
  const engineStub = {
    getChallengeResource: vi.fn(() => engineResource({ id: 'challenge-1', currentVersion: 4 })),
    getChallengeVersionsResource: vi.fn(() => engineResource([engineVersion])),
    getChallengeOpeningResource: vi.fn(() => engineResource({ opensAt: null })),
    updateChallenge: vi.fn(),
  };
  const teachingStub = {
    enabled: signal(false),
    loading: signal(false),
    error: signal<unknown>(undefined),
    options: signal({
      courses: [{ value: 'course-1', label: 'Programming' }],
      cohorts: [{ value: 'cohort-1', courseId: 'course-1', label: 'Programming — 2026' }],
    }),
    load: vi.fn(),
    reload: vi.fn(),
  };

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const setFrontendCatalog = (entries: readonly LanguageDescriptor[]): void => {
    const catalog = fixture.componentInstance.languageCatalog as unknown as {
      readonly languages: { set(entries: readonly LanguageDescriptor[]): void };
    };
    catalog.languages.set(entries);
  };

  const javaWithFrontend: LanguageDescriptor = {
    ...JAVA_LANGUAGE,
    availableFrontendKinds: ['none', 'angular'],
  };

  const setChallenge = (
    id = 'challenge-1',
    course = 'course-1',
    cohort?: string,
    type?: ChallengeType,
  ): void => {
    fixture.componentRef.setInput('challengeId', id);
    fixture.componentRef.setInput('courseId', course);
    if (cohort !== undefined) {
      fixture.componentRef.setInput('cohortId', cohort);
    }
    if (type !== undefined) {
      fixture.componentRef.setInput('type', type);
    }
    fixture.detectChanges();
    if (course && fixture.componentInstance.compositionValid())
      fixture.componentInstance.chooseCourse();
  };

  const seedReady = (files: { path: string; content: string }[]): void => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => readyChallenge;
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => files;
    setChallenge();
  };

  const useContext = (): void => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      }),
    );
  };

  beforeEach(async () => {
    TestBed.resetTestingModule();
    vi.clearAllMocks();
    params.next(convertToParamMap({}));
    teachingStub.enabled.set(false);
    teachingStub.error.set(undefined);
    teachingStub.options.set({
      courses: [{ value: 'course-1', label: 'Programming' }],
      cohorts: [{ value: 'cohort-1', courseId: 'course-1', label: 'Programming — 2026' }],
    });
    storage = new MemoryDraftStorage();
    serviceStub.challenge = { ...resourceStub };
    serviceStub.templateFiles = { ...resourceStub };
    serviceStub.contentStatus = { ...resourceStub };
    serviceStub.ensureFromMotor.mockImplementation(
      (_id: string, _course: string, _type: ChallengeType, cohort?: string) =>
        of({ ...readyChallenge, courseCohortId: cohort }),
    );
    serviceStub.readTemplateBaseline.mockReset();
    serviceStub.readTemplateBaseline.mockReturnValue(NEVER);
    serviceStub.updateStatement.mockImplementation(() => of(readyChallenge));
    serviceStub.syncTemplate.mockImplementation(() =>
      of({ commitSha: 'sha-1', branch: 'main', timestamp: '2026-01-01T00:00:00Z' }),
    );
    engineStub.updateChallenge.mockImplementation(() => of({ id: 'challenge-1' }));
    TestBed.configureTestingModule({
      imports: [ChallengeContentPageComponent],
      providers: [
        provideFakeLanguageCatalog(),
        { provide: ChallengeAuthoringService, useValue: serviceStub },
        { provide: DRAFT_STORAGE, useValue: storage },
        { provide: TeachingOptionsService, useValue: teachingStub },
        { provide: ChallengesService, useValue: engineStub },
        provideSpanishI18n(),
        {
          provide: CoursesService,
          useValue: {
            getCohortById: vi.fn((id: string) =>
              of({
                id,
                name: 'Programming',
                courseBaseName: 'Programming',
                code: '101',
              }),
            ),
          },
        },
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: params.getValue() },
            queryParamMap: params.asObservable(),
          },
        },
      ],
    });
    TestBed.overrideComponent(ChallengeContentPageComponent, {
      set: {
        providers: [
          { provide: ChallengeAuthoringService, useValue: serviceStub },
          ChallengeProvisioningPoller,
          provideFakeTechnologySelection(),
        ],
      },
    });
    await TestBed.compileComponents();
    fixture = TestBed.createComponent(ChallengeContentPageComponent);
  });

  it('imports the Motor challenge with the route course before selecting it', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    setChallenge();
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      undefined,
      ...javaArguments,
    );
    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1']);
  });

  it('keeps a VPCR challenge on the setup page after the hand-off', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    setChallenge('challenge-1', 'course-1', undefined, ChallengeType.VirtualPeerCodeReview);
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      ChallengeType.VirtualPeerCodeReview,
      undefined,
      ...javaArguments,
    );
    // The review workbench lives here: the template editor has no repository to show for it.
    expect(navigate).not.toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1']);
  });

  const selection = (): FakeTechnologySelectionStore =>
    fixture.debugElement.injector.get(
      TechnologySelectionStore,
    ) as unknown as FakeTechnologySelectionStore;
  const composition = (
    ids: readonly string[] = ['java'],
    extra: Parameters<typeof resolvedSelection>[1] = {},
  ): void => selection().resolveAs(resolvedSelection(ids, extra));
  const javaArguments = [
    'JAVA',
    'NONE',
    {
      technologies: ['java'],
      compositionVersion: 1,
      executionFunction: null,
      persistenceKind: null,
    },
  ];

  it('does not submit a route destination automatically when the first technology resolves', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    composition(['java']);
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    expect(fixture.componentInstance.needsCourse()).toBe(true);
    expect(fixture.componentInstance.courseForm.controls.course.value).toBe('course-1');
  });

  it('invalidates same-tick modality changes and does not restore the modality from the route', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('type', ChallengeType.AlgorithmsWithAutomaticTests);
    fixture.detectChanges();
    fixture.componentInstance.chooseType(ChallengeType.Refactoring);
    fixture.componentInstance.chooseCourse();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    fixture.detectChanges();
    composition();
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      ChallengeType.Refactoring,
      undefined,
      ...javaArguments,
    );
    expect(fixture.componentInstance.typeChosen()).toBe(ChallengeType.Refactoring);
  });

  it('never prepares a refactoring challenge from a frontend composition', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    fixture.componentInstance.chooseType(ChallengeType.Refactoring);
    selection().challengeType.set('REFACTORING');
    selection().resolveAs(
      resolvedSelection(['java', 'angular'], {
        status: 'UNSUPPORTED',
        language: null,
        frontendKind: null,
        compositionVersion: null,
        unsupportedReason: 'combination_unavailable',
        message: 'REFACTORING does not accept a frontend_kind',
      }),
    );
    fixture.detectChanges();

    expect(fixture.componentInstance.compositionValid()).toBe(false);
    fixture.componentInstance.chooseCourse();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
  });

  it('uses one reusable selector and summary, without duplicate language or frontend selects', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.directive(TechnologySelectorComponent))).toHaveLength(
      1,
    );
    expect(
      fixture.debugElement.queryAll(By.directive(TechnologyCompositionSummaryComponent)),
    ).toHaveLength(1);
    expect(fixture.debugElement.queryAll(By.directive(GenericSelect))).toHaveLength(1);
  });

  it('offers the backend stacks the platform publishes, and none when it offers none', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.directive(WebStackSelectorComponent))).toHaveLength(0);

    selection().stackOptions.set([
      {
        id: 'java-spring-boot-h2',
        technologyId: 'java',
        technology: 'Java',
        framework: 'spring_boot',
        persistence: 'jpa_h2',
        available: true,
        reasonCode: null,
      },
    ]);
    fixture.detectChanges();

    expect(fixture.debugElement.queryAll(By.directive(WebStackSelectorComponent))).toHaveLength(1);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Spring Boot');
  });

  it('asks for a single language when the type shows one file, and says what it dropped', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const selector = (): TechnologySelectorComponent =>
      fixture.debugElement.query(By.directive(TechnologySelectorComponent))
        .componentInstance as TechnologySelectorComponent;
    expect(selector().single()).toBe(false);

    fixture.componentInstance.chooseType(ChallengeType.BugHunting);
    selection().dropped.set(['angular']);
    fixture.detectChanges();

    expect(selector().single()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Se quitó angular');
  });

  it('announces when H2 is removed together with Java on the content step', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    selection().h2RemovedWithJava.set(true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Se desmarcó la base H2 porque requiere Java',
    );
  });

  it('sends every authoritative resolved field, including persistence, in the handoff', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    composition(['java', 'angular', 'h2'], {
      frontendKind: 'ANGULAR',
      persistenceKind: 'H2',
      compositionVersion: 3,
    });
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      undefined,
      'JAVA',
      'ANGULAR',
      {
        technologies: ['java', 'angular', 'h2'],
        compositionVersion: 3,
        executionFunction: null,
        persistenceKind: 'H2',
      },
    );
  });

  it('sends the web stack the professor chose, and shows the selector only while creating', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    composition(['java']);
    selection().chosenStackId.set('java-spring-boot-h2');
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      undefined,
      'JAVA',
      'NONE',
      {
        technologies: ['java'],
        compositionVersion: 1,
        executionFunction: null,
        persistenceKind: null,
        stackId: 'java-spring-boot-h2',
      },
    );
  });

  it.each(['idle', 'loading', 'error'] as const)(
    'does not create while resolution is %s',
    state => {
      selection().state.set(state);
      setChallenge();
      fixture.detectChanges();
      fixture.componentInstance.chooseCourse();
      expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
      expect(fixture.componentInstance.needsCourse()).toBe(true);
    },
  );

  it.each(['UNSUPPORTED', 'NEEDS_CLARIFICATION'] as const)('does not create for %s', status => {
    composition(['javascript'], { status, language: null, executionFunction: null });
    setChallenge();
    fixture.detectChanges();
    fixture.componentInstance.chooseCourse();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
  });

  it('retries the same failed resolver through the shared summary without creating', () => {
    selection().state.set('error');
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.debugElement
      .query(By.directive(TechnologyCompositionSummaryComponent))
      .triggerEventHandler('retry');
    expect(selection().retries).toBe(1);
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
  });

  it('keeps an imported inline challenge on this page, where its answer key editor lives', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    setChallenge('challenge-1', 'course-1', undefined, ChallengeType.BugHunting);
    fixture.detectChanges();

    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
    expect(navigate).not.toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1']);
  });

  it('cancels the previous hand-off when the ID changes and the current hand-off on destroy', () => {
    const first = new Subject<typeof readyChallenge>();
    const second = new Subject<typeof readyChallenge>();
    serviceStub.ensureFromMotor.mockReturnValueOnce(first).mockReturnValue(second);
    setChallenge();
    fixture.detectChanges();
    expect(first.observed).toBe(true);

    fixture.componentRef.setInput('challengeId', 'challenge-2');
    fixture.detectChanges();
    expect(first.observed).toBe(false);
    composition();
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(second.observed).toBe(true);

    fixture.destroy();
    expect(second.observed).toBe(false);
  });
  it('uses the shared loading component while preparing and clears it on success', () => {
    const preparation = new Subject<typeof readyChallenge>();
    serviceStub.ensureFromMotor.mockReturnValue(preparation);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    setChallenge();
    fixture.detectChanges();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const status = host.querySelector('generic-page-loading [role="status"]');
    expect(status?.textContent).toContain('Estamos preparando tu repositorio');
    expect(status?.textContent).toContain('Esto puede tardar unos segundos.');
    expect(status?.getAttribute('aria-live')).toBe('polite');
    expect(host.querySelector('generic-page-loading generic-spinner')).not.toBeNull();
    expect(host.querySelectorAll('h1, [role="heading"][aria-level="1"]').length).toBe(1);
    expect(navigate).not.toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1']);

    preparation.next(readyChallenge);
    preparation.complete();
    fixture.detectChanges();
    expect(host.querySelector('generic-page-loading [role="status"]')).toBe(status);
    expect(status?.textContent?.trim()).toBe('');
    expect(host.querySelector('generic-page-loading generic-spinner')).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1']);
  });

  it('uses general loading copy while inline challenge files are loading', () => {
    serviceStub.templateFiles.isLoading = (): boolean => true;
    setChallenge('challenge-1', 'course-1', undefined, ChallengeType.BugHunting);
    fixture.detectChanges();
    fixture.detectChanges();
    const status = (fixture.nativeElement as HTMLElement).querySelector('generic-page-loading');
    expect(status?.textContent).toContain('Preparando el desafío...');
    expect(status?.textContent).not.toContain('Estamos preparando tu repositorio');
  });

  it('keeps the live region mounted and shows recovery after preparation fails', () => {
    const preparation = new Subject<typeof readyChallenge>();
    serviceStub.ensureFromMotor.mockReturnValue(preparation);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const status = host.querySelector('generic-page-loading [role="status"]');
    expect(status?.textContent?.trim()).toBe('');
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(status?.textContent).toContain('Estamos preparando tu repositorio');
    preparation.error(new Error('offline'));
    fixture.detectChanges();
    expect(host.querySelector('generic-page-loading [role="status"]')).toBe(status);
    expect(status?.textContent?.trim()).toBe('');
    expect(host.textContent).toContain('No se pudo preparar el desafío');
    expect(host.textContent).toContain('Reintentar');
  });

  it('does not chain the challenge and file reads behind the spinner once the hand-off ended', async () => {
    const reading = signal(true);
    serviceStub.challenge.isLoading = reading;
    serviceStub.templateFiles.isLoading = (): boolean => true;
    vi.spyOn(TestBed.inject(Router), 'navigate').mockRejectedValue(new Error('cancelled'));
    setChallenge();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    reading.set(false);
    fixture.detectChanges();
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    // The reads started with select() and keep running in the editor, not behind this spinner.
    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
    expect(fixture.componentInstance.ensuring()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-spinner')).toBeNull();
  });

  it('keeps only a short accessible spinner while the create call is in flight', () => {
    serviceStub.ensureFromMotor.mockReturnValue(NEVER);
    setChallenge();
    fixture.detectChanges();

    expect(fixture.componentInstance.ensuring()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-spinner')).not.toBeNull();
  });

  it('prefills the only teaching assignment but does not prepare it before confirmation', () => {
    teachingStub.enabled.set(true);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.detectChanges();
    expect(fixture.componentInstance.destination()).toEqual({
      courseId: 'course-1',
      cohortId: 'cohort-1',
    });
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    // The manual course fields stay hidden while a teaching assignment is offered.
    expect(
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input label'),
      ).some(label => label.textContent?.includes('Curso')),
    ).toBe(false);
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      ...javaArguments,
    );
    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
  });

  it('rejects an untrusted route destination instead of preparing it', () => {
    teachingStub.enabled.set(true);
    setChallenge('challenge-1', 'other-course', 'cohort-1');
    fixture.detectChanges();
    expect(fixture.componentInstance.invalidDestinationContext()).toBe(true);
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
  });

  it('does not select a challenge returned with a different stored cohort', () => {
    serviceStub.ensureFromMotor.mockReturnValue(
      of({ ...readyChallenge, courseCohortId: 'other-cohort' }),
    );
    setChallenge('challenge-1', 'course-1', 'cohort-1');
    fixture.detectChanges();
    // Only the read on entry: the challenge prepared for another cohort is never taken up.
    expect(serviceStub.select).toHaveBeenCalledTimes(1);
    expect(serviceStub.reload).not.toHaveBeenCalled();
    expect(fixture.componentInstance.ensureError()).toContain('otra comisión');
  });

  it('preserves the cohort when retrying a failed preparation', () => {
    serviceStub.ensureFromMotor.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(503, 'unavailable')),
    );
    setChallenge('challenge-1', 'course-1', 'cohort-1');
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledTimes(1);
    fixture.componentInstance.retryEnsure();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledTimes(2);
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      ...javaArguments,
    );
  });

  it('imports the Motor challenge with the route cohort when the entry carries one', () => {
    setChallenge('challenge-1', 'course-1', 'cohort-1');
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      ...javaArguments,
    );
    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
  });

  it('carries the resolved JavaScript function through creation and retry', () => {
    composition(['javascript'], { language: 'JAVASCRIPT', executionFunction: 'FRONTEND' });
    serviceStub.ensureFromMotor.mockReturnValueOnce(throwError(() => new Error('down')));
    setChallenge('challenge-1', 'course-1', 'cohort-1');
    fixture.detectChanges();
    fixture.componentInstance.retryEnsure();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledTimes(2);
    expect(serviceStub.ensureFromMotor.mock.calls.at(-1)).toEqual([
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      'JAVASCRIPT',
      'NONE',
      {
        technologies: ['javascript'],
        compositionVersion: 1,
        executionFunction: 'FRONTEND',
        persistenceKind: null,
      },
    ]);
  });

  it('never assumes Java when the route has no language or resolved selection', () => {
    selection().selection.set([]);
    selection().result.set(undefined);
    selection().state.set('idle');
    setChallenge();
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    expect(fixture.componentInstance.needsCourse()).toBe(true);
  });

  it('hands off the resolved composition after confirming the prefilled route destination', () => {
    setChallenge('challenge-1', 'course-1', 'cohort-1', ChallengeType.TimedHackathon);
    fixture.detectChanges();

    expect(fixture.componentInstance.needsCourse()).toBe(false);
    expect(fixture.componentInstance.typeChosen()).toBe(ChallengeType.TimedHackathon);
    expect(nativeText()).not.toContain('¿En qué curso');
    expect(nativeText()).not.toContain('Tipo de desafío');
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      ChallengeType.TimedHackathon,
      'cohort-1',
      ...javaArguments,
    );
    expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
  });

  it('asks for the course and the type before importing when the route did not carry one', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.componentInstance.needsCourse()).toBe(true);
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    expect(nativeText()).toContain('¿En qué curso');
    expect(nativeText()).toContain('Tipo de desafío');
    expect(nativeText()).toContain('Comisión (opcional)');
    expect(nativeText()).toContain('Tecnolog' + '\u00edas');
    expect(nativeText()).not.toContain('Motor');

    fixture.componentInstance.courseForm.controls.course.setValue('course-9');
    fixture.componentInstance.courseForm.controls.cohort.setValue('cohort-9');
    fixture.componentInstance.courseForm.controls.type.setValue(ChallengeType.Refactoring);
    fixture.detectChanges();
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-9',
      ChallengeType.Refactoring,
      'cohort-9',
      ...javaArguments,
    );
  });

  it('does not hand off while the language catalog failed, and retries it from the form', () => {
    const catalog = fakeLanguageCatalog();
    catalog.languages.set([]);
    catalog.state.set('error');
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.detectChanges();

    expect(nativeText()).toContain('No se pudieron cargar los lenguajes disponibles');
    expect(nativeText()).not.toContain('único lenguaje soportado');
    fixture.componentInstance.courseForm.controls.course.setValue('course-9');
    fixture.componentInstance.chooseCourse();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    expect(fixture.componentInstance.needsCourse()).toBe(true);

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('app-language-catalog-notice generic-button button')
      ?.click();
    expect(catalog.reloads()).toBe(1);
  });

  it('resets the prepared state when the route changes to another challenge', () => {
    // Angular reuses the instance between authoring URLs: the second challenge
    // must never be imported with the first one's course.
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-1',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      ...javaArguments,
    );

    fixture.componentRef.setInput('challengeId', 'challenge-2');
    fixture.componentRef.setInput('courseId', undefined);
    fixture.componentRef.setInput('cohortId', undefined);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.componentInstance.needsCourse()).toBe(true);
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalledWith(
      'challenge-2',
      'course-1',
      DEFAULT_HAND_OFF_TYPE,
      'cohort-1',
      ...javaArguments,
    );

    composition();
    fixture.componentInstance.courseForm.controls.course.setValue('course-2');
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
      'challenge-2',
      'course-2',
      DEFAULT_HAND_OFF_TYPE,
      undefined,
      ...javaArguments,
    );
  });

  it('shows the Motor hand-off failure and retries it', () => {
    serviceStub.ensureFromMotor.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(503, 'motor unavailable')),
    );
    setChallenge();
    fixture.detectChanges();
    fixture.detectChanges();

    // Only the read on entry: a failed hand-off never takes the challenge up.
    expect(serviceStub.select).toHaveBeenCalledTimes(1);
    expect(serviceStub.reload).not.toHaveBeenCalled();
    expect(nativeText()).toContain('No se pudo preparar el desafío');
    expect(nativeText()).toContain('no está disponible');

    serviceStub.ensureFromMotor.mockImplementation(() => of(readyChallenge));
    fixture.componentInstance.retryEnsure();

    expect(serviceStub.select).toHaveBeenCalledTimes(2);
    expect(serviceStub.select.mock.lastCall).toEqual(['challenge-1']);
    expect(serviceStub.reload).toHaveBeenCalled();
  });

  it('keeps the setup page on the workspace message and allows retrying when the Git workspace is not configured', () => {
    serviceStub.ensureFromMotor.mockReturnValue(
      throwError(
        () =>
          new ChallengeAuthoringWriteError(503, 'Service unavailable', {
            code: 'PRACTICAL_WORKSPACE_NOT_CONFIGURED',
            type: undefined,
            title: undefined,
            detail: 'raw backend detail that must never be displayed',
            retryAfter: undefined,
          }),
      ),
    );
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate');
    const navigateByUrl = vi.spyOn(router, 'navigateByUrl');
    setChallenge();
    fixture.detectChanges();

    const message = spanishI18n().t('practicalLanguages.workspaceNotConfigured');
    expect(fixture.componentInstance.ensureError()).toBe(message);
    expect(nativeText()).toContain(message);
    expect(nativeText()).not.toContain('raw backend detail');
    expect(fixture.componentInstance.ensuring()).toBe(false);
    // The page may normalise its own query params in place, but never leaves for the editor or setup.
    const visited = [...navigate.mock.calls, ...navigateByUrl.mock.calls].map(call =>
      JSON.stringify(call[0]),
    );
    expect(visited.some(url => url.includes('/challenges/practical/edit'))).toBe(false);
    expect(visited.some(url => url.includes('/setup'))).toBe(false);
    expect(serviceStub.select).toHaveBeenCalledTimes(1);

    expect(serviceStub.ensureFromMotor).toHaveBeenCalledTimes(1);
    fixture.componentInstance.retryEnsure();
    expect(serviceStub.ensureFromMotor).toHaveBeenCalledTimes(2);
    expect(fixture.componentInstance.ensureError()).toBe(message);
  });

  it('shows the frontend recovery copy when the backend rejects the selected combination', () => {
    setFrontendCatalog([javaWithFrontend]);
    serviceStub.ensureFromMotor.mockReturnValue(
      throwError(
        () =>
          new ChallengeAuthoringWriteError(400, 'backend frontend detail', {
            code: 'FRONTEND_KIND_REQUIRES_JAVA',
            type: 'https://tpi.utn.frc/errors/frontend-kind-requires-java',
            title: 'Invalid frontend kind',
            detail: 'This detail must not reach the professor',
            retryAfter: undefined,
          }),
      ),
    );
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    composition(['java', 'angular'], { frontendKind: 'ANGULAR' });
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();

    expect(fixture.componentInstance.ensureError()).toBe(
      'El frontend elegido solo se puede usar con desafíos Java. Elegí Java o «Sin frontend».',
    );
    expect(nativeText()).not.toContain('This detail must not reach the professor');
  });

  it('seeds the statement draft from the loaded challenge', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    expect(fixture.componentInstance.statement()).toBe('Consigna');
  });

  it('edits the statement in the UI kit textarea with its own save action', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const field = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    expect(field?.value).toBe('Consigna');
    expect(field?.required).toBe(true);
    expect(nativeText()).toContain('Guardar consigna');

    field!.value = 'Nueva consigna';
    field!.dispatchEvent(new Event('input'));

    expect(fixture.componentInstance.statement()).toBe('Nueva consigna');
  });

  it('saves only the statement, replaces the field with a preview and restores editing on demand', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.onStatementChange('**Nueva consigna**');
    page.saveStatement();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(serviceStub.updateStatement).toHaveBeenCalledWith('**Nueva consigna**');
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    expect(page.statementDirty()).toBe(false);
    expect(host.querySelector('generic-textarea')).toBeNull();
    expect(host.querySelector('.statement app-markdown-viewer strong')?.textContent).toBe(
      'Nueva consigna',
    );
    const edit = host.querySelector<HTMLButtonElement>('.statement generic-button button');
    expect(edit?.textContent).toContain('Editar consigna');
    expect(document.activeElement).toBe(edit);

    edit!.click();
    fixture.detectChanges();
    const field = host.querySelector<HTMLTextAreaElement>('generic-textarea textarea');
    expect(field?.value).toBe('**Nueva consigna**');
    expect(document.activeElement).toBe(field);
  });

  it('keeps the statement editable on failure and rejects empty statements without a write', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.onStatementChange('   ');
    page.saveStatement();
    fixture.detectChanges();
    expect(serviceStub.updateStatement).not.toHaveBeenCalled();
    expect(page.statementError()).toContain('Escribí la consigna');
    expect(page.editingStatement()).toBe(true);

    serviceStub.updateStatement.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(503, 'unavailable')),
    );
    page.onStatementChange('Nueva consigna');
    page.saveStatement();
    fixture.detectChanges();
    expect(page.statement()).toBe('Nueva consigna');
    expect(page.statementDirty()).toBe(true);
    expect(page.statementError()).toContain('guardar la consigna');
    expect(page.editingStatement()).toBe(true);
    expect(page.savingContent()).toBe(false);
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
  });

  it('keeps the editor open and blocks concurrent saves and leaving until the statement is saved', async () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();
    await fixture.whenStable();
    const pending = new Subject<typeof readyChallenge>();
    serviceStub.updateStatement.mockReturnValue(pending);
    const page = fixture.componentInstance;
    page.onStatementChange('Nueva consigna');
    page.saveStatement();
    page.saveStatement();
    page.saveContent();
    page.saveAndReturnToCatalog();
    fixture.detectChanges();

    expect(page.editingStatement()).toBe(true);
    expect(page.savingContent()).toBe(true);
    expect(page.canLeave('/challenges')).toBe(false);
    expect(page.leaveScope()).toBe('saving');
    expect(serviceStub.updateStatement).toHaveBeenCalledTimes(1);
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>(
        'generic-textarea textarea',
      )?.disabled,
    ).toBe(true);

    pending.next({ ...readyChallenge, statement: 'Nueva consigna' });
    pending.complete();
    fixture.detectChanges();
    expect(page.editingStatement()).toBe(false);
    expect(page.savingContent()).toBe(false);
    expect(page.canLeave('/challenges')).toBe(true);
  });

  it('keeps an isolated statement edit as a PATCH without an artificial file commit', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    fixture.componentInstance.onStatementChange('Nueva consigna');
    fixture.componentInstance.saveContent();

    expect(serviceStub.updateStatement).toHaveBeenCalledWith('Nueva consigna');
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    expect(serviceStub.challenge.reload).toHaveBeenCalled();
    expect(serviceStub.contentStatus.reload).toHaveBeenCalled();
    expect(fixture.componentInstance.contentSaved()).toBe(true);
  });

  it('saves a changed file with the authorized generic commit message after the statement', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    fixture.componentInstance.onStatementChange('Nueva consigna');
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    fixture.componentInstance.saveContent();

    expect(serviceStub.updateStatement).toHaveBeenCalledWith('Nueva consigna');
    expect(serviceStub.syncTemplate).toHaveBeenCalledWith(
      [{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main { int x; }' }],
      [],
      SETUP_COMMIT_MESSAGE,
    );
    expect(serviceStub.updateStatement.mock.invocationCallOrder[0]).toBeLessThan(
      serviceStub.syncTemplate.mock.invocationCallOrder[0],
    );
  });

  it('does not resend a statement or commit files that did not change', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    fixture.componentInstance.saveContent();

    expect(serviceStub.updateStatement).not.toHaveBeenCalled();
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
  });

  it('stops the save with an inline error while the statement is empty', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();
    const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.onStatementChange('   ');
    fixture.componentInstance.saveContent();
    fixture.detectChanges();

    // The field error is the one message: no toast repeats it.
    expect(toastError).not.toHaveBeenCalled();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.save-area generic-callout'),
    ).toBeNull();

    expect(serviceStub.updateStatement).not.toHaveBeenCalled();
    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    expect(fixture.componentInstance.savingContent()).toBe(false);
    const field = (fixture.nativeElement as HTMLElement).querySelector('generic-textarea textarea');
    expect(field?.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(field);
    expect(fixture.componentInstance.contentError()).toBeUndefined();
    expect(nativeText()).toContain('Escribí la consigna antes de guardar');

    fixture.componentInstance.onStatementChange('Consigna nueva');
    expect(fixture.componentInstance.statementError()).toBeUndefined();
  });

  it('keeps the files unsent and names the statement when saving it fails', () => {
    serviceStub.updateStatement.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(503, 'unavailable')),
    );
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();
    const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');

    fixture.componentInstance.onStatementChange('Nueva consigna');
    fixture.componentInstance.saveContent();

    expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    expect(fixture.componentInstance.savingContent()).toBe(false);
    expect(fixture.componentInstance.contentError()).toContain('guardar la consigna');
    // Outside the SQL wizard the page's own toast is the one message (the request is quiet).
    expect(toastError).toHaveBeenCalledTimes(1);
  });

  it('shows a small missing hint near the save button instead of a prominent banner', () => {
    serviceStub.contentStatus.hasValue = (): boolean => true;
    serviceStub.contentStatus.value = (): unknown => ({
      complete: false,
      missing: ['tests/src/test/java/ar/edu/utn/hidden/'],
    });
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    expect(fixture.componentInstance.missingHint()).toContain('Falta completar');
    expect(fixture.componentInstance.missingHint()).toContain('tests privados obligatorios');
    expect(nativeText()).not.toContain('Contenido incompleto');
  });

  it('names a missing frontend file in the friendly content hint', () => {
    serviceStub.contentStatus.hasValue = (): boolean => true;
    serviceStub.contentStatus.value = (): unknown => ({
      complete: false,
      missing: ['frontend/angular.json'],
    });
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    fixture.detectChanges();

    expect(fixture.componentInstance.missingHint()).toContain('frontend/angular.json');
  });

  it('writes the manual course and cohort through the UI kit inputs', () => {
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const inputs = fixture.debugElement.queryAll(By.directive(GenericInput));
    expect(inputs.map(input => (input.componentInstance as GenericInput).label())).toEqual([
      'Curso',
      'Comisión (opcional)',
    ]);

    inputs[0].triggerEventHandler('valueChange', 'course-7');
    inputs[1].triggerEventHandler('valueChange', 'cohort-2');

    expect(fixture.componentInstance.courseForm.getRawValue()).toMatchObject({
      course: 'course-7',
      cohort: 'cohort-2',
    });
  });

  it('draws the groups and the files with the UI kit tabs, naming unsaved files', () => {
    seedReady([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' },
      { path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java', content: 'y' },
    ]);
    fixture.detectChanges();
    const [groups, files] = fixture.debugElement.queryAll(By.directive(GenericTabs));
    expect((groups.componentInstance as GenericTabs).tabs().map(tab => tab.label)).toEqual([
      'Proyecto',
      'Tests',
    ]);
    expect((files.componentInstance as GenericTabs).activeId()).toBe(
      'src/main/java/ar/edu/utn/Main.java',
    );

    fixture.componentInstance.onFileContent('src/main/java/ar/edu/utn/Main.java', 'changed');
    fixture.detectChanges();
    expect((files.componentInstance as GenericTabs).tabs()[0].label).toBe(
      'Main.java · Tiene cambios sin guardar',
    );

    groups.triggerEventHandler('tabChange', { id: 'tests', label: 'Tests' });
    fixture.detectChanges();
    expect(fixture.componentInstance.mainTab()).toBe('tests');
  });

  it('shows the files as tabs grouped by code and tests', () => {
    seedReady([
      { path: 'README.md', content: '# Readme' },
      { path: 'pom.xml', content: '<project />' },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
      {
        path: 'src/test/java/ar/edu/utn/visible/SumaParesTest.java',
        content: 'class SumaParesTest {}',
      },
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
        content: 'class HiddenTest {}',
      },
    ]);
    fixture.detectChanges();

    expect(fixture.componentInstance.mainTab()).toBe('code');
    expect(fixture.componentInstance.selectedFile()?.path).toBe(
      'src/main/java/ar/edu/utn/Main.java',
    );
    expect(nativeText()).toContain('Main.java');

    fixture.componentInstance.setMainTab('tests');
    fixture.detectChanges();

    expect(fixture.componentInstance.mainTab()).toBe('tests');
    expect(fixture.componentInstance.selectedFile()?.path).toBe(
      'src/test/java/ar/edu/utn/visible/SumaParesTest.java',
    );
    expect(nativeText()).toContain('SumaParesTest.java');
  });

  it('keeps the consigna out of the code tabs and of the saved payload', () => {
    seedReady([
      { path: 'consigna.md', content: '# Consigna' },
      { path: 'README.md', content: '# Readme' },
      { path: 'pom.xml', content: '<project />' },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
        content: 'class HiddenTest {}',
      },
    ]);
    serviceStub.syncTemplate.mockReturnValue(
      of({ commitSha: 'sha-1', branch: 'main', timestamp: '2026-01-01T00:00:00Z' }),
    );
    fixture.detectChanges();

    expect(fixture.componentInstance.codeFiles().map(file => file.path)).toEqual([
      'README.md',
      'pom.xml',
      'src/main/java/ar/edu/utn/Main.java',
    ]);
    expect(fixture.componentInstance.selectedFile()?.path).toBe(
      'src/main/java/ar/edu/utn/Main.java',
    );

    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    fixture.componentInstance.saveContent();

    expectSynced(
      [
        { path: 'README.md', content: '# Readme' },
        { path: 'pom.xml', content: '<project />' },
        { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main { int x; }' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
          content: 'class HiddenTest {}',
        },
      ],
      [],
    );
  });

  it('seeds the working copy from the loaded content', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();

    expect(fixture.componentInstance.draft()).toEqual([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
    ]);
  });

  it('keeps root template files loaded from the template editable', () => {
    seedReady([
      { path: 'README.md', content: '# Base' },
      { path: 'pom.xml', content: '<project />' },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
    ]);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    expect(component.codeFiles().map(file => file.path)).toEqual([
      'README.md',
      'pom.xml',
      'src/main/java/ar/edu/utn/Main.java',
    ]);
    component.onFileContent('README.md', '# Editado');
    component.onFileContent('pom.xml', '<project><name>Editado</name></project>');
    component.onFileContent('src/main/java/ar/edu/utn/Main.java', 'class Main { int x; }');

    expect(component.draft()).toEqual([
      { path: 'README.md', content: '# Editado' },
      { path: 'pom.xml', content: '<project><name>Editado</name></project>' },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main { int x; }' },
    ]);
  });

  it('uses the visible Java package for a public test source', () => {
    fixture.detectChanges();
    const component = fixture.componentInstance;
    component.addForm.controls.kind.setValue('test-public');
    component.onKindChange();
    component.addForm.controls.name.setValue('visible-test');
    component.addFile();

    expect(component.draft()[0]?.content).toContain('package ar.edu.utn.visible;');
    expect(component.draft()[0]?.content).not.toContain('package ar.edu.utn.public;');
  });

  it('gives the file kind selector an accessible Spanish name', () => {
    seedReady([]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const kind = host.querySelector('#kind');
    const label = host.querySelector('label[for="kind"]');
    expect(kind).not.toBeNull();
    expect(label?.textContent?.trim()).toBe('Tipo de archivo');
  });
  it('adds an optional public test under the Maven public package as a JUnit source', () => {
    fixture.detectChanges();

    fixture.componentInstance.addForm.controls.kind.setValue('test-public');
    fixture.componentInstance.onKindChange();
    fixture.componentInstance.addForm.controls.name.setValue('suma');
    fixture.componentInstance.addFile();

    const added = fixture.componentInstance
      .draft()
      .find(file => file.path === 'src/test/java/ar/edu/utn/visible/suma.java');
    expect(added).toBeDefined();
    expect(added?.content).toContain('class MiTest');
    expect(added?.content).toContain('@Test');
    expect(added?.content).toContain('ar.edu.utn.Main.metodo()');
  });

  it('adds a mandatory private test under the Maven hidden package as a JUnit source', () => {
    fixture.detectChanges();

    fixture.componentInstance.addForm.controls.kind.setValue('test-private');
    fixture.componentInstance.onKindChange();
    fixture.componentInstance.addForm.controls.name.setValue('secreta');
    fixture.componentInstance.addFile();

    const added = fixture.componentInstance
      .draft()
      .find(file => file.path === 'tests/src/test/java/ar/edu/utn/hidden/secreta.java');
    expect(added).toBeDefined();
    expect(added?.content).toContain('class MiTest');
  });

  it('previews the fixed Maven project paths and labels the visibility requirement', () => {
    fixture.detectChanges();
    const component = fixture.componentInstance;

    expect(component.addPreview()).toBe('README.md');
    component.addForm.controls.kind.setValue('pom');
    expect(component.addPreview()).toBe('pom.xml');
    component.addForm.controls.kind.setValue('main');
    expect(component.addPreview()).toBe('src/main/java/ar/edu/utn/Main.java');
    component.addForm.controls.kind.setValue('test-public');
    component.addForm.controls.name.setValue('PublicTest');
    expect(component.addPreview()).toBe('src/test/java/ar/edu/utn/visible/PublicTest.java');
    component.addForm.controls.kind.setValue('test-private');
    component.addForm.controls.name.setValue('HiddenTest');
    expect(component.addPreview()).toBe('tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java');
  });

  it('publishes the private-test wrapper shown in the tree and used for new files', () => {
    seedReady([]);
    fixture.detectChanges();
    fixture.componentInstance.addForm.controls.kind.setValue('test-private');
    fixture.componentInstance.addForm.controls.name.setValue('HiddenTest');
    fixture.detectChanges();

    expect(nativeText()).toContain(
      'tests/src/test/java/ar/edu/utn/hidden/ (privado · obligatorio)',
    );
    expect(fixture.componentInstance.addPreview()).toBe(
      'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
    );
  });

  it('shows a public test as optional and a hidden test as mandatory and private', () => {
    seedReady([]);
    fixture.detectChanges();
    fixture.componentInstance.addForm.controls.kind.setValue('test-public');
    fixture.detectChanges();
    expect(nativeText()).toContain('opcional');

    fixture.componentInstance.addForm.controls.kind.setValue('test-private');
    fixture.detectChanges();
    expect(nativeText()).toContain('privado: no se comparte con estudiantes y es obligatorio');
  });

  it('counts hidden tests separately from optional public tests', () => {
    seedReady([
      {
        path: 'src/test/java/ar/edu/utn/visible/PublicTest.java',
        content: 'class PublicTest {}',
      },
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
        content: 'class HiddenTest {}',
      },
    ]);
    fixture.detectChanges();

    const draftFiles: readonly { path: string; content: string }[] =
      fixture.componentInstance.draft();
    const publicTestCount = draftFiles.filter(file => file.path.includes('/visible/')).length;
    const hiddenTestCount = draftFiles.filter(file => file.path.includes('/hidden/')).length;
    expect(publicTestCount).toBe(1);
    expect(hiddenTestCount).toBe(1);
  });

  it('fills the Main example content and a default name when none was typed', () => {
    fixture.detectChanges();

    fixture.componentInstance.insertExample();

    fixture.componentInstance.addForm.controls.kind.setValue('main');
    fixture.componentInstance.addForm.controls.name.reset('');
    fixture.componentInstance.insertExample();
    expect(fixture.componentInstance.addForm.controls.name.value).toBe('Main.java');
    expect(fixture.componentInstance.addForm.controls.content.value).toContain(
      'package ar.edu.utn;',
    );
    expect(fixture.componentInstance.addForm.controls.content.value).toContain(
      'public static int metodo()',
    );
  });

  it('fills the JUnit test example and keeps a name already typed', () => {
    fixture.detectChanges();

    fixture.componentInstance.addForm.controls.kind.setValue('test-public');
    fixture.componentInstance.addForm.controls.name.setValue('mi-caso');
    fixture.componentInstance.insertExample();

    expect(fixture.componentInstance.addForm.controls.name.value).toBe('mi-caso');
    const content = fixture.componentInstance.addForm.controls.content.value;
    expect(content).toContain('class SumaParesTest');
    expect(content).toContain('assertEquals');
    expect(content).toContain('package ar.edu.utn.visible;');
    expect(content).not.toContain('package ar.edu.utn.public;');
  });

  it('does not add a file whose path already exists', () => {
    seedReady([{ path: 'README.md', content: 'x' }]);
    fixture.detectChanges();

    fixture.componentInstance.addForm.setValue({ kind: 'readme', name: 'README.md', content: '' });
    fixture.componentInstance.addFile();

    expect(fixture.componentInstance.addError()).toContain('Ya existe');
    expect(fixture.componentInstance.draft().length).toBe(1);
  });

  it('retires a loaded file through deletedPaths on save', () => {
    seedReady([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
      { path: 'src/test/java/ar/edu/utn/visible/case-1.java', content: '{}' },
    ]);
    serviceStub.syncTemplate.mockReturnValue(
      of({ commitSha: 'sha-1', branch: 'main', timestamp: '2026-01-01T00:00:00Z' }),
    );
    fixture.detectChanges();

    fixture.componentInstance.removeFile('src/test/java/ar/edu/utn/visible/case-1.java');
    fixture.componentInstance.saveContent();

    expectSynced(
      [{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }],
      ['src/test/java/ar/edu/utn/visible/case-1.java'],
    );
  });

  describe('removing a file', () => {
    const MAIN = 'src/main/java/ar/edu/utn/Main.java';
    const CASE = 'src/test/java/ar/edu/utn/visible/case-1.java';
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    beforeEach(() => {
      seedReady([
        { path: MAIN, content: 'class Main {}' },
        { path: CASE, content: '{}' },
      ]);
      fixture.detectChanges();
    });

    it('asks first, naming the file, and keeps it until the removal is confirmed', () => {
      fixture.componentInstance.requestRemoval(CASE);
      fixture.detectChanges();

      const dialog = host().querySelector('generic-confirm-modal');
      expect(dialog?.textContent).toContain('¿Eliminar el archivo case-1.java?');
      expect(dialog?.textContent).toContain(CASE);
      expect(fixture.componentInstance.draft().map(file => file.path)).toContain(CASE);

      fixture.componentInstance.confirmRemoval();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingRemoval()).toBeNull();
      expect(fixture.componentInstance.draft().map(file => file.path)).toEqual([MAIN]);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files.map(file => file.path)).toEqual([
        MAIN,
      ]);
    });

    it('keeps the file when the removal is cancelled', () => {
      fixture.componentInstance.requestRemoval(CASE);
      fixture.componentInstance.cancelRemoval();
      fixture.detectChanges();

      expect(host().querySelector('generic-confirm-modal')).toBeNull();
      expect(fixture.componentInstance.draft().map(file => file.path)).toContain(CASE);
    });

    it('does not ask about a file that is not in the draft', () => {
      fixture.componentInstance.requestRemoval('missing.java');

      expect(fixture.componentInstance.pendingRemoval()).toBeNull();
    });
  });

  describe('leaving with unsaved work', () => {
    beforeEach(async () => {
      seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
      fixture.detectChanges();
      // The Motor hand-off redirects through the router; let it settle before the guard is asked.
      await fixture.whenStable();
    });

    it('lets the navigation go when only the files changed, because they keep a local draft', () => {
      fixture.componentInstance.onFileContent('src/main/java/ar/edu/utn/Main.java', 'edited');

      expect(fixture.componentInstance.canLeave('/challenges')).toBe(true);
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
    });

    it('holds the navigation back with an edited statement and resumes it once confirmed', () => {
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);
      fixture.componentInstance.onStatementChange('Consigna editada');

      expect(fixture.componentInstance.canLeave('/challenges')).toBe(false);
      fixture.detectChanges();
      expect(fixture.componentInstance.leaveScope()).toBe('statement');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal')?.textContent,
      ).toContain('La consigna tiene cambios sin guardar.');

      fixture.componentInstance.confirmLeave();

      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(navigateByUrl.mock.calls[0]?.[0]).toBe('/challenges');
    });

    it('stays on the page with the statement intact when the student cancels', () => {
      fixture.componentInstance.onStatementChange('Consigna editada');
      fixture.componentInstance.canLeave('/challenges');

      fixture.componentInstance.cancelLeave();

      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(fixture.componentInstance.statement()).toBe('Consigna editada');
    });

    it('holds the navigation back while a save is in flight', () => {
      fixture.componentInstance.savingContent.set(true);

      expect(fixture.componentInstance.canLeave('/challenges')).toBe(false);
      expect(fixture.componentInstance.leaveScope()).toBe('saving');
    });

    it('returns after a successful save without asking, even before the statement reloads', () => {
      useContext();
      const page = fixture.componentInstance;
      const guardAnswers: boolean[] = [];
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockImplementation(url => {
        guardAnswers.push(page.canLeave(String(url)));
        return Promise.resolve(true);
      });
      page.onStatementChange('Consigna editada');

      page.saveAndReturnToCatalog();

      expect(guardAnswers).toEqual([true]);
      expect(page.pendingLeave()).toBeNull();
    });
  });

  it('shows a friendly message naming the missing pieces when the content is incomplete', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    serviceStub.syncTemplate.mockReturnValue(
      throwError(
        () =>
          new ChallengeAuthoringWriteError(400, 'incomplete-challenge-content', {
            type: 'https://tpi.utn.frc/errors/incomplete-challenge-content',
            title: 'Incomplete challenge content',
            detail:
              'The challenge content is incomplete; it is missing: tests/src/test/java/ar/edu/utn/hidden/',
            retryAfter: undefined,
          }),
      ),
    );
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );

    fixture.componentInstance.saveContent();

    expect(fixture.componentInstance.contentError()).toContain('aún no está completo');
    expect(fixture.componentInstance.contentError()).toContain('tests privados obligatorios');
  });

  it('shows a generic incomplete message when the 400 carries no type', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    serviceStub.syncTemplate.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(400, 'incomplete')),
    );
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );

    fixture.componentInstance.saveContent();

    expect(fixture.componentInstance.contentError()).toContain('contenido quedaría incompleto');
    expect(fixture.componentInstance.contentError()).toContain('Revisá lo que falta');
  });

  it('says how long to wait for a rate-limited save, never HTTP details or the backend text (UUID-012, ERR-038)', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    serviceStub.syncTemplate.mockReturnValue(
      throwError(
        () =>
          new ChallengeAuthoringWriteError(429, 'rate limited', {
            type: 'https://example.test/problems/rate-limited',
            title: 'Límite de uso alcanzado',
            detail: 'Esperá antes de sincronizar nuevamente.',
            retryAfter: '45',
          }),
      ),
    );
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );

    fixture.componentInstance.saveContent();

    const message = fixture.componentInstance.contentError();
    expect(message).toContain('Esperá 45 segundos y volvé a intentar.');
    expect(message).not.toContain('Límite de uso alcanzado');
    expect(message).not.toContain('Esperá antes de sincronizar nuevamente.');
    expect(message).not.toContain('HTTP');
    expect(message).not.toContain('https://example.test/problems/rate-limited');
    expect(message).not.toContain('Retry-After');
  });

  it('shows a protocol error instead of a network fallback for an empty success body', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'x' }]);
    serviceStub.syncTemplate.mockReturnValue(
      throwError(() => new WriteHttpResponseError('empty-body', 'POST /template/sync')),
    );
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );

    fixture.componentInstance.saveContent();

    expect(fixture.componentInstance.contentError()).toContain(
      'el servidor respondió sin el contenido esperado',
    );
    expect(fixture.componentInstance.contentError()).not.toContain('Revisá tu conexión');
  });

  it('applies an editor save to the local working copy', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();

    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );

    expect(fixture.componentInstance.draft()).toEqual([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main { int x; }' },
    ]);
  });

  it('flags the files whose content differs from the saved template', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    fixture.componentInstance.addForm.setValue({
      kind: 'test-public',
      name: 'suma',
      content: '{}',
    });
    fixture.componentInstance.addFile();
    fixture.detectChanges();

    expect(fixture.componentInstance.modifiedPaths()).toEqual([
      'src/main/java/ar/edu/utn/Main.java',
      'src/test/java/ar/edu/utn/visible/suma.java',
    ]);
  });

  it('keeps a local draft while the working copy differs from the server', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();

    fixture.componentInstance.addForm.setValue({
      kind: 'test-public',
      name: 'suma',
      content: '{}',
    });
    fixture.componentInstance.addFile();
    fixture.detectChanges();

    const stored = readAuthoringDraft(storage, 'challenge-1');
    expect(stored?.files).toEqual([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
      { path: 'src/test/java/ar/edu/utn/visible/suma.java', content: '{}' },
    ]);
  });

  it('seeds the working copy from a stored local draft', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-01-01T00:00:00Z',
      files: [{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Local {}' }],
      originalPaths: ['src/main/java/ar/edu/utn/Main.java'],
      originalFiles: [{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Server {}' }],
    });
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Server {}' }]);
    fixture.detectChanges();

    expect(fixture.componentInstance.draft()).toEqual([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Local {}' },
    ]);
  });

  it('restores the working copy from the local draft on a fresh instance', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Server {}' }]);
    fixture.detectChanges();
    fixture.componentInstance.onFileContent('src/main/java/ar/edu/utn/Main.java', 'class Local {}');
    fixture.detectChanges();

    const second = TestBed.createComponent(ChallengeContentPageComponent);
    second.componentRef.setInput('challengeId', 'challenge-1');
    second.detectChanges();

    expect(second.componentInstance.draft()).toEqual([
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Local {}' },
    ]);
  });

  it.each(['DRAFT', 'PUBLISHED'])(
    'reads saved %s composition and preserves files and drafts when the catalog fails',
    status => {
      const files = [
        { path: 'src/main/java/ar/edu/utn/Main.java', content: 'server code' },
        { path: 'tests/grading.yaml', content: 'official rubric' },
        { path: '.custom-config', content: 'keep this configuration' },
      ];
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => files;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.BugHunting,
        status,
        technologies: ['java'],
        compositionVersion: 1,
        executionFunction: null,
        persistenceKind: null,
      });
      fakeLanguageCatalog().state.set('error');
      selection().state.set('error');
      setChallenge();
      fixture.detectChanges();
      fixture.componentInstance.onFileContent(files[0].path, 'unsaved code');
      fixture.componentInstance.chooseCourse();
      fixture.componentInstance.retryEnsure();
      fixture.componentInstance.canLeave('/challenges');
      fixture.componentInstance.cancelLeave();
      fixture.detectChanges();
      expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
      expect(fixture.debugElement.query(By.directive(TechnologySelectorComponent))).toBeNull();
      expect(fixture.componentInstance.draft()).toEqual([
        { ...files[0], content: 'unsaved code' },
        ...files.slice(1),
      ]);
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(fixture.componentInstance.challengeDetail()?.compositionVersion).toBe(1);
    },
  );

  it('offers known modalities without a separate frontend-language availability matrix', () => {
    fixture.detectChanges();
    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(select.options().map(option => option.value)).toEqual(Object.values(ChallengeType));
  });

  it('does not replace an unavailable route modality with Java or algorithms', () => {
    composition(['python'], { status: 'UNSUPPORTED', language: null });
    setChallenge('challenge-1', 'course-1', undefined, ChallengeType.BugFixing);
    fixture.detectChanges();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
    expect(fixture.componentInstance.typeChosen()).toBe(ChallengeType.BugFixing);
  });

  it('leaves type availability to the backend without silently replacing the chosen modality', () => {
    fixture.detectChanges();
    fixture.componentInstance.courseForm.controls.type.setValue(ChallengeType.Refactoring);
    composition(['javascript'], {
      status: 'UNSUPPORTED',
      language: null,
      unsupportedReason: 'combination_unavailable',
    });
    fixture.detectChanges();
    expect(fixture.componentInstance.courseForm.controls.type.value).toBe(
      ChallengeType.Refactoring,
    );
    fixture.componentInstance.chooseCourse();
    expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
  });

  describe('with a challenge practical already prepared (from the creation screen)', () => {
    const PROVISIONING_REFUSAL = {
      status: 409,
      error: { type: 'https://tpi.utn.frc/errors/challenge-provisioning' },
    };

    const seedPrepared = (detail: Record<string, unknown>, files?: unknown): void => {
      teachingStub.enabled.set(true);
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({ ...readyChallenge, ...detail });
      if (files === undefined) {
        serviceStub.templateFiles.error = (): unknown => PROVISIONING_REFUSAL;
      } else {
        serviceStub.templateFiles.hasValue = (): boolean => true;
        serviceStub.templateFiles.value = (): unknown => files;
      }
      fixture.componentRef.setInput('challengeId', 'challenge-1');
    };

    it('skips the hand-off form and opens the answer key editor of an inline challenge', () => {
      seedPrepared({ type: ChallengeType.BugHunting, provisioningStatus: 'READY' }, [
        { path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\n' },
      ]);
      fixture.detectChanges();

      expect(serviceStub.select).toHaveBeenCalledWith('challenge-1');
      expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
      expect(nativeText()).not.toContain('¿En qué curso se dicta este desafío?');
      expect(nativeText()).toContain('Encontrar el bug · Configuración');
    });

    it('waits for the repository instead of failing, and reads the challenge again once ready', () => {
      vi.useFakeTimers();
      try {
        serviceStub.provisioningStatus.mockReturnValue(
          of({ status: 'READY', retryable: true, errorCode: null, baselineMatches: null }),
        );
        seedPrepared({ type: ChallengeType.CodeCompletion, provisioningStatus: 'PROVISIONING' });
        fixture.detectChanges();

        expect(fixture.componentInstance.repositoryPending()).toBe(true);
        expect(nativeText()).toContain('Creando el repositorio en GitHub');
        expect(nativeText()).not.toContain('¿En qué curso se dicta este desafío?');
        expect(nativeText()).not.toContain('No se pudo cargar el desafío');
        expect(serviceStub.reload).not.toHaveBeenCalled();

        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(serviceStub.provisioningStatus).toHaveBeenCalledWith('challenge-1');
        expect(serviceStub.reload).toHaveBeenCalled();
      } finally {
        vi.useRealTimers();
      }
    });

    it('offers to retry a repository that could not be created', () => {
      serviceStub.retryProvisioning.mockReturnValue(
        of({ status: 'PROVISIONING', retryable: true, errorCode: null, baselineMatches: null }),
      );
      seedPrepared({
        type: ChallengeType.BugHunting,
        provisioningStatus: 'FAILED',
        provisioningErrorCode: 'GIT_UNAVAILABLE',
      });
      fixture.detectChanges();

      expect(nativeText()).toContain('No pudimos crear el repositorio');
      expect(nativeText()).toContain('GIT_UNAVAILABLE');
      const retry = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
      ).find(button => button.textContent?.trim() === 'Reintentar');
      retry?.click();

      expect(serviceStub.retryProvisioning).toHaveBeenCalledWith('challenge-1');
    });

    it('sends a repository challenge to the template editor, where it is authored', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
      seedPrepared({ provisioningStatus: 'READY' }, []);
      fixture.detectChanges();

      expect(serviceStub.ensureFromMotor).not.toHaveBeenCalled();
      expect(navigate.mock.calls[0]?.[0]).toEqual(['/challenges/practical/edit', 'challenge-1']);
    });
  });

  describe('content status read', () => {
    const seedStatusError = (error: unknown): void => {
      serviceStub.contentStatus.error = (): unknown => error;
      seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
      fixture.detectChanges();
    };

    it('treats the transient provisioning 409 as pending: no error state', () => {
      seedStatusError(
        new ApiError(
          {
            type: 'https://tpi.utn.frc/errors/challenge-provisioning',
            status: 409,
            title: 'Conflict',
            detail: 'The template repository is still being created',
            instance: '',
            requestId: '',
            code: 'PRACTICAL_CHALLENGE_PROVISIONING',
          },
          null,
        ),
      );

      expect(fixture.componentInstance.statusFailed()).toBe(false);
      expect(nativeText()).not.toContain('No se pudo comprobar el estado del contenido');
    });

    it('shows the error state with a retry for any other failure of the read', () => {
      seedStatusError(
        new ApiError(
          {
            type: 'https://tpi.utn.frc/errors/internal',
            status: 500,
            title: 'Server Error',
            detail: 'boom',
            instance: '',
            requestId: '',
          },
          null,
        ),
      );

      expect(fixture.componentInstance.statusFailed()).toBe(true);
      expect(nativeText()).toContain('No se pudo comprobar el estado del contenido');
      const retry = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(button => button.textContent?.includes('Reintentar'));
      retry!.click();
      expect(serviceStub.contentStatus.reload).toHaveBeenCalled();
    });

    it('does not treat a 409 of another problem type as the provisioning refusal', () => {
      seedStatusError(
        new ApiError(
          {
            type: 'https://tpi.utn.frc/errors/duplicate',
            status: 409,
            title: 'Conflict',
            detail: 'other',
            instance: '',
            requestId: '',
          },
          null,
        ),
      );

      expect(fixture.componentInstance.statusFailed()).toBe(true);
    });
  });

  it('authors a bug hunting challenge with the answer key editor and saves a README with it', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.BugHunting,
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' },
    ];
    setChallenge();
    fixture.detectChanges();

    expect(nativeText()).toContain('Encontrar el bug · Configuración');
    expect(nativeText()).not.toContain('Agregar archivo');
    expect(fixture.componentInstance.isInline()).toBe(true);
    expect(fixture.componentInstance.inlineSource()).toBe('a\nb\nc\n');

    fixture.componentInstance.onInlineKey({
      type: ChallengeType.BugHunting,
      scoringMode: 'ALL_OR_NOTHING',
      answerMode: 'OPTIONS',
      bugs: [{ id: 'bug-1', lines: { from: 2, to: 3 } }],
      blanks: [],
    });
    fixture.componentInstance.saveContent();

    const [files] = serviceStub.syncTemplate.mock.calls[0] as [{ path: string; content: string }[]];
    expect(files.map(file => file.path)).toEqual([
      'src/main/java/ar/edu/utn/Main.java',
      'tests/answer-key.yml',
      'README.md',
    ]);
    expect((JSON.parse(files[1].content) as { bugs: unknown[] }).bugs).toEqual([
      { id: 'bug-1', lines: { from: 2, to: 3 } },
    ]);
    expect(files[2].content).toContain('# Suma');
  });

  it('authors an inline challenge on the main source of its language', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.BugHunting,
      language: 'JAVASCRIPT',
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [
      { path: 'src/index.js', content: 'a\nb\nc\n' },
    ];
    setChallenge();
    fixture.detectChanges();

    expect(fixture.componentInstance.inlineSource()).toBe('a\nb\nc\n');

    fixture.componentInstance.onInlineKey({
      type: ChallengeType.BugHunting,
      scoringMode: 'ALL_OR_NOTHING',
      answerMode: 'OPTIONS',
      bugs: [{ id: 'bug-1', lines: { from: 2, to: 3 } }],
      blanks: [],
    });

    const key = fixture.componentInstance
      .draft()
      .find(file => file.path === 'tests/answer-key.yml');
    expect((JSON.parse(key?.content ?? '{}') as { source: string }).source).toBe('src/index.js');
  });

  it('authors an SQL inline challenge on its starter script', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.CodeCompletion,
      language: 'SQL',
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [];
    setChallenge();
    fixture.detectChanges();

    expect(fixture.componentInstance.isInline()).toBe(true);
    expect(fixture.componentInstance.isSql()).toBe(false);
    fixture.componentInstance.onInlineSource('SELECT /*@blank id=col@*/ FROM t;');

    const draft = fixture.componentInstance.draft();
    expect(draft.find(file => file.path === 'starter.sql')?.content).toBe(
      'SELECT /*@blank id=col@*/ FROM t;',
    );
    const key = draft.find(file => file.path === 'tests/answer-key.yml');
    expect((JSON.parse(key?.content ?? '{}') as { source: string }).source).toBe('starter.sql');
  });

  it('adopts the refs of the template at seeding and those of the repository after a save', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.BugHunting,
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' },
    ];
    const seededRefs = [{ ref: 'refs/heads/main', sha: 'main-sha-0' }];
    serviceStub.templateResourceRefs.mockReturnValue(seededRefs);
    setChallenge();
    fixture.detectChanges();
    expect(serviceStub.adoptBaselineRefs).toHaveBeenCalledWith(seededRefs);

    // The repository serves the saved content plus another writer's file.
    const savedRefs = [{ ref: 'refs/heads/main', sha: 'main-sha-1' }];
    serviceStub.readTemplateBaseline.mockReturnValue(
      of({
        files: [
          { path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' },
          { path: 'src/main/java/ar/edu/utn/Other.java', content: 'other writer' },
        ],
        refs: savedRefs,
      }),
    );
    fixture.componentInstance.onInlineKey({
      type: ChallengeType.BugHunting,
      scoringMode: 'ALL_OR_NOTHING',
      answerMode: 'OPTIONS',
      bugs: [{ id: 'bug-1', lines: { from: 2, to: 3 } }],
      blanks: [],
    });
    fixture.componentInstance.saveContent();

    expect(serviceStub.adoptBaselineRefs).toHaveBeenCalledWith(savedRefs);
    expect(fixture.componentInstance.draft().map(file => file.path)).toContain(
      'src/main/java/ar/edu/utn/Other.java',
    );
  });

  it('keeps one blank per marker when the code of a code completion changes', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.CodeCompletion,
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [];
    setChallenge();
    fixture.detectChanges();

    fixture.componentInstance.onInlineSource('if (/*@blank id=cond@*/) {}');

    expect(fixture.componentInstance.inlineKey().blanks.map(blank => blank.id)).toEqual(['cond']);
    const key = fixture.componentInstance
      .draft()
      .find(file => file.path === 'tests/answer-key.yml');
    const parsedKey = JSON.parse(key?.content ?? '{}') as { blanks: unknown[] };
    expect(parsedKey.blanks.length).toBe(1);
  });

  it('keeps a new empty option in the editor while the saved key drops it', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.CodeCompletion,
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [];
    setChallenge();
    fixture.detectChanges();
    fixture.componentInstance.onInlineSource('System.out./*@blank id=blank-1@*/("Hola");');

    fixture.componentInstance.onInlineKey({
      ...fixture.componentInstance.inlineKey(),
      blanks: [{ id: 'blank-1', options: ['println', '', ''], correct: 'println', accepted: [] }],
    });

    expect(fixture.componentInstance.inlineKey().blanks[0].options).toEqual(['println', '', '']);
    const key = fixture.componentInstance
      .draft()
      .find(file => file.path === 'tests/answer-key.yml');
    const parsedKey = JSON.parse(key?.content ?? '{}') as { blanks: { options: string[] }[] };
    expect(parsedKey.blanks[0].options).toEqual(['println']);
  });

  describe('inline authoring workbench', () => {
    const seedBugHunting = (files: { path: string; content: string }[]): void => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.BugHunting,
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => files;
      setChallenge();
      fixture.detectChanges();
    };

    it('shows the workbench of an inline challenge with its own title and steps', () => {
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' }]);

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('app-inline-authoring-workbench')).not.toBeNull();
      expect(host.querySelectorAll('h1, [role="heading"][aria-level="1"]').length).toBe(1);
      expect(nativeText()).toContain('Suma');
      expect(nativeText()).toContain('Main.java');
      expect(nativeText()).toContain('Marcá las líneas donde está el bug.');
      expect(
        host.querySelector('app-inline-authoring-workbench .head-main generic-stepper'),
      ).not.toBeNull();
      expect(host.hasAttribute('data-editor-viewport')).toBe(false);
    });

    it('saves the statement typed in the workbench dialog right away', () => {
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' }]);

      fixture.componentInstance.saveInlineStatement('Encontrá la línea que resta.');

      expect(serviceStub.updateStatement).toHaveBeenCalledWith('Encontrá la línea que resta.');
      expect(fixture.componentInstance.statement()).toBe('Encontrá la línea que resta.');
      expect(fixture.componentInstance.statementSaves()).toBe(1);
      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
    });

    it('commits the code and the key the workbench edited when it saves, and returns to the unit', () => {
      params.next(
        convertToParamMap({ origin: 'course', returnUrl: RETURN_URL, nodeUnitId: 'unit-7' }),
      );
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' }]);
      const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      const workbench = fixture.debugElement.query(
        element => element.name === 'app-inline-authoring-workbench',
      );

      workbench.triggerEventHandler('keyChange', {
        type: ChallengeType.BugHunting,
        scoringMode: 'ALL_OR_NOTHING',
        answerMode: 'OPTIONS',
        bugs: [{ id: 'bug-1', lines: { from: 2, to: 2 } }],
        blanks: [],
      });
      workbench.triggerEventHandler('save', undefined);

      const [files] = serviceStub.syncTemplate.mock.calls[0] as [
        { path: string; content: string }[],
      ];
      const key = files.find(file => file.path === 'tests/answer-key.yml');
      expect((JSON.parse(key?.content ?? '{}') as { bugs: unknown[] }).bugs).toEqual([
        { id: 'bug-1', lines: { from: 2, to: 2 } },
      ]);
      // The page is left at once: the toast is the visible confirmation of the save.
      expect(success).toHaveBeenCalledWith('Contenido guardado.');
      expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL, {
        state: {
          createdChallengeForNode: {
            nodeUnitId: 'unit-7',
            challengeId: fixture.componentInstance.challengeId(),
            contentSaved: true,
          },
        },
      });
    });

    it('stays on the setup when the save fails', () => {
      useContext();
      serviceStub.syncTemplate.mockReturnValue(
        throwError(() => new ChallengeAuthoringWriteError(400, 'incomplete')),
      );
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
      const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
      const workbench = fixture.debugElement.query(
        element => element.name === 'app-inline-authoring-workbench',
      );

      workbench.triggerEventHandler('keyChange', {
        type: ChallengeType.BugHunting,
        scoringMode: 'ALL_OR_NOTHING',
        answerMode: 'OPTIONS',
        bugs: [{ id: 'bug-1', lines: { from: 1, to: 1 } }],
        blanks: [],
      });
      workbench.triggerEventHandler('save', undefined);

      expect(serviceStub.syncTemplate).toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('keeps the page but closes the editor when a save finds the repository being created', () => {
      vi.useFakeTimers();
      try {
        useContext();
        serviceStub.provisioningStatus.mockReturnValue(
          of({ status: 'READY', retryable: true, errorCode: null, baselineMatches: null }),
        );
        serviceStub.syncTemplate.mockReturnValue(
          throwError(
            () =>
              new ChallengeAuthoringWriteError(409, 'provisioning', {
                type: 'https://tpi.utn.frc/errors/challenge-provisioning',
                title: undefined,
                detail: undefined,
                retryAfter: undefined,
              }),
          ),
        );
        seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
        const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
        const toast = TestBed.inject(ToastService);
        const info = vi.spyOn(toast, 'info');
        const error = vi.spyOn(toast, 'error');
        const workbench = (): DebugElement =>
          fixture.debugElement.query(element => element.name === 'app-inline-authoring-workbench');
        const editorWait = (): unknown =>
          (workbench().componentInstance as InlineAuthoringWorkbenchComponent).editorWait();
        expect(editorWait()).toBeNull();

        workbench().triggerEventHandler('keyChange', {
          type: ChallengeType.BugHunting,
          scoringMode: 'ALL_OR_NOTHING',
          answerMode: 'OPTIONS',
          bugs: [{ id: 'bug-1', lines: { from: 1, to: 1 } }],
          blanks: [],
        });
        workbench().triggerEventHandler('save', undefined);
        fixture.detectChanges();

        // The workbench stays with the rest of the page; only its editor waits for the repository.
        expect(fixture.componentInstance.repositoryPending()).toBe(false);
        expect(workbench()).not.toBeNull();
        expect(editorWait()).toBe('loading');
        expect(nativeText()).toContain('Creando el repositorio en GitHub');
        expect(info).toHaveBeenCalledWith(
          'El repositorio todavía se está creando. Tus cambios siguen guardados en este navegador.',
        );
        expect(error).not.toHaveBeenCalled();
        expect(navigateByUrl).not.toHaveBeenCalled();

        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(serviceStub.provisioningStatus).toHaveBeenCalledWith('challenge-1');
        expect(editorWait()).toBeNull();
        expect(nativeText()).not.toContain('Creando el repositorio en GitHub');
      } finally {
        vi.useRealTimers();
      }
    });

    it('waits the Retry-After of the refused save before reading the repository state', () => {
      vi.useFakeTimers();
      try {
        serviceStub.provisioningStatus.mockReturnValue(
          of({ status: 'READY', retryable: true, errorCode: null, baselineMatches: null }),
        );
        serviceStub.syncTemplate.mockReturnValue(
          throwError(
            () =>
              new ChallengeAuthoringWriteError(409, 'provisioning', {
                type: 'https://tpi.utn.frc/errors/challenge-provisioning',
                title: undefined,
                detail: undefined,
                retryAfter: '3',
              }),
          ),
        );
        seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
        const workbench = fixture.debugElement.query(
          element => element.name === 'app-inline-authoring-workbench',
        );
        workbench.triggerEventHandler('keyChange', {
          type: ChallengeType.BugHunting,
          scoringMode: 'ALL_OR_NOTHING',
          answerMode: 'OPTIONS',
          bugs: [{ id: 'bug-1', lines: { from: 1, to: 1 } }],
          blanks: [],
        });
        workbench.triggerEventHandler('save', undefined);
        fixture.detectChanges();

        vi.advanceTimersByTime(2999);
        expect(serviceStub.provisioningStatus).not.toHaveBeenCalled();
        vi.advanceTimersByTime(1);
        expect(serviceStub.provisioningStatus).toHaveBeenCalledWith('challenge-1');
      } finally {
        vi.useRealTimers();
      }
    });

    it('names on its save where the professor goes once the challenge is saved', () => {
      useContext();
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);

      expect(nativeText()).toContain('Guardar y volver al curso');
      expect(nativeText()).not.toContain('Guardar desafío');

      params.next(
        convertToParamMap({ origin: 'course', returnUrl: RETURN_URL, returnTo: 'content' }),
      );
      fixture.detectChanges();

      // The roadmap wizard that opened it ends by itself once the content is saved.
      expect(nativeText()).toContain('Guardar y volver a la unidad');
    });

    it('keeps the workbench on screen while the files reload after a save', () => {
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' }]);
      serviceStub.templateFiles.isLoading = (): boolean => true;
      serviceStub.challenge.isLoading = (): boolean => true;
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(fixture.componentInstance.pageLoading()).toBe(false);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-inline-authoring-workbench'),
      ).not.toBeNull();
    });

    it('does not commit a key the workbench still flags', () => {
      seedBugHunting([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'a\nb\nc\n' }]);

      fixture.componentInstance.saveContent();

      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.savingContent()).toBe(false);
    });
  });

  it('does not edit an answer key written by hand in plain YAML', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({
      ...readyChallenge,
      type: ChallengeType.BugHunting,
    });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [
      { path: 'tests/answer-key.yml', content: 'schema_version: 1\ntype: BUG_HUNTING\n' },
    ];
    setChallenge();
    fixture.detectChanges();

    expect(fixture.componentInstance.inlineKeyEditable()).toBe(false);
    expect(nativeText()).toContain('La clave se editó a mano');
  });

  it('shows not-found when the challenge resource is in error', () => {
    serviceStub.challenge.error = (): unknown => ({ status: 404 });
    setChallenge();

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(nativeText()).toContain('No se pudo cargar el desafío');
  });

  it('keeps the authoring context when it remembers the course in the URL', () => {
    useContext();
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.courseForm.controls.cohort.setValue('cohort-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

    fixture.componentInstance.chooseCourse();

    expect(navigate).toHaveBeenCalledWith([], {
      queryParams: {
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        courseId: 'course-1',
        cohortId: 'cohort-1',
      },
      replaceUrl: true,
    });
  });

  it('opens the editor with the authoring context and the selected destination', () => {
    useContext();
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.componentInstance.courseForm.controls.course.setValue('course-1');
    fixture.componentInstance.courseForm.controls.cohort.setValue('cohort-1');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');

    fixture.componentInstance.chooseCourse();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/edit', 'challenge-1'], {
      queryParams: {
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      },
    });
  });

  it('sends the back link to the safe return URL with a course label, or to the catalog standalone', () => {
    useContext();
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const back = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      '.content__back',
    );

    expect(back?.getAttribute('href')).toBe(RETURN_URL);
    expect(fixture.componentInstance.backLabelKey()).toBe('challengeForm.backToCourse');

    params.next(convertToParamMap({}));
    fixture.detectChanges();

    expect(back?.getAttribute('href')).toBe('/courses');
    expect(fixture.componentInstance.backLabelKey()).toBe('contentPage.back');
  });

  it('names the roadmap node as the way back when a node opened the flow', () => {
    params.next(
      convertToParamMap({ origin: 'course', nodeUnitId: 'unit-7', returnUrl: RETURN_URL }),
    );
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(fixture.componentInstance.backLabelKey()).toBe('challengeForm.backToNode');
    expect(fixture.componentInstance.saveAndReturnLabelKey()).toBe(
      'contentPage.saveAndReturnToNode',
    );
  });

  it('returns to the authoring return URL only after the content save succeeds', () => {
    useContext();
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.saveAndReturnToCatalog();

    expect(serviceStub.syncTemplate).toHaveBeenCalled();
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL, { state: undefined });
  });

  it('hands the challenge back to the roadmap node editor that opened the flow', () => {
    params.next(
      convertToParamMap({ origin: 'course', returnUrl: RETURN_URL, nodeUnitId: 'unit-7' }),
    );
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.saveAndReturnToCatalog();

    const [url, extras] = navigateByUrl.mock.calls[0] as [string, { state: unknown }];
    expect(url).toBe(RETURN_URL);
    expect(extras.state).toEqual({
      createdChallengeForNode: {
        nodeUnitId: 'unit-7',
        challengeId: fixture.componentInstance.challengeId(),
        // Saved: the roadmap wizard waiting for it then adds its node by itself.
        contentSaved: true,
      },
    });
    // The back link hands it back too, but unsaved: the wizard only reopens «Contenido».
    expect(fixture.componentInstance.backState()).toEqual({
      createdChallengeForNode: {
        nodeUnitId: 'unit-7',
        challengeId: fixture.componentInstance.challengeId(),
      },
    });
  });

  it('does not return on a failed save', () => {
    useContext();
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    serviceStub.syncTemplate.mockReturnValue(
      throwError(() => new ChallengeAuthoringWriteError(400, 'incomplete')),
    );
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.saveAndReturnToCatalog();

    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(fixture.componentInstance.contentError()).toBeTruthy();
  });

  it('returns to the courses when standalone', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();
    fixture.componentInstance.onFileContent(
      'src/main/java/ar/edu/utn/Main.java',
      'class Main { int x; }',
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');

    fixture.componentInstance.saveAndReturnToCatalog();

    expect(navigateByUrl).not.toHaveBeenCalledWith(RETURN_URL);
    expect(navigate).toHaveBeenCalledWith(['/courses']);
    // The page is left at once: the toast is the visible confirmation of the save.
    expect(success).toHaveBeenCalledWith('Contenido guardado.');
  });

  it('asks a name only for a test file, whose path is not fixed', () => {
    seedReady([{ path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' }]);
    fixture.detectChanges();
    const form = fixture.componentInstance.addForm;

    form.controls.kind.setValue('readme');
    fixture.componentInstance.onKindChange();
    expect(form.valid).toBe(true);

    form.controls.kind.setValue('test-public');
    fixture.componentInstance.onKindChange();
    expect(form.valid).toBe(false);
    form.controls.name.setValue('SumaTest');
    expect(form.valid).toBe(true);
  });
  it.each([false, true])(
    'rejects invalid inline content before any HTTP write (duplicate blanks: %s)',
    duplicate => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: duplicate ? ChallengeType.CodeCompletion : ChallengeType.BugHunting,
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => [];
      setChallenge();
      fixture.detectChanges();
      const page = fixture.componentInstance;
      page.onInlineSource(duplicate ? '/*@blank id=a@*/ + /*@blank id=a@*/' : 'a\nb');
      page.onInlineKey({
        ...page.inlineKey(),
        ...(duplicate
          ? { blanks: [{ id: 'a', options: ['x', 'y'], correct: 'x', accepted: [] }] }
          : {
              bugs: [
                { id: 'a', lines: { from: 1, to: 2 } },
                { id: 'b', lines: { from: 2, to: 2 } },
              ],
            }),
      });
      const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
      page.saveContent();
      fixture.detectChanges();
      expect(serviceStub.updateStatement).not.toHaveBeenCalled();
      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
      expect(page.savingContent()).toBe(false);
      // The workbench lists the problem in its pending panel; no toast repeats it.
      expect(nativeText()).toContain('Pendientes: 1');
      const workbench = fixture.debugElement.query(
        element => element.name === 'app-inline-authoring-workbench',
      ).componentInstance as InlineAuthoringWorkbenchComponent;
      expect(workbench.issues().map(issue => workbench.issueText(issue))).toEqual([
        duplicate
          ? 'Hay un hueco repetido en el código: borrá el marcador de más.'
          : 'Hay bugs que comparten líneas: volvé a marcarlos.',
      ]);
      expect(toastError).not.toHaveBeenCalled();
    },
  );

  it.each([false, true])(
    'updates a generated README and preserves a manual one (manual: %s)',
    manual => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.BugHunting,
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      const readme = manual ? '# Manual\nCustom instructions\n' : '# Suma\n\nConsigna\n';
      serviceStub.templateFiles.value = (): unknown => [{ path: 'README.md', content: readme }];
      setChallenge();
      fixture.detectChanges();
      const page = fixture.componentInstance;
      page.onInlineSource('a');
      page.onInlineKey({
        ...page.inlineKey(),
        bugs: [{ id: 'a', lines: { from: 1, to: 1 } }],
      });
      page.onStatementChange('Updated statement');
      page.saveContent();
      const [files] = serviceStub.syncTemplate.mock.calls[0] as [
        { path: string; content: string }[],
      ];
      expect(files.find(file => file.path === 'README.md')?.content).toBe(
        manual ? readme : '# Suma\n\nUpdated statement\n',
      );
    },
  );
  it('adds JavaScript scaffolding through the same setup form', () => {
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => ({ ...readyChallenge, language: 'JAVASCRIPT' });
    serviceStub.templateFiles.hasValue = (): boolean => true;
    serviceStub.templateFiles.value = (): unknown => [];
    setChallenge();
    fixture.detectChanges();
    const page = fixture.componentInstance;
    const language = languageDefinition('JAVASCRIPT');
    for (const kind of ['readme', 'pom', 'main', 'test-public', 'test-private'] as const) {
      page.addForm.setValue({
        kind,
        name: language.setupExamples[kind],
        content: language.setupContent(kind),
      });
      page.addFile();
    }
    expect(page.draft().map(file => file.path)).toEqual([
      'README.md',
      'package.json',
      'src/index.js',
      'visible/index.test.js',
      'tests/hidden/index.spec.js',
    ]);
    expect(page.publicTestFiles().length).toBe(1);
    expect(page.hiddenTestFiles().length).toBe(1);
    expect(page.languageForPath('src/index.js')).toBe('javascript');
  });

  describe('VPCR challenge', () => {
    const seedVpcr = (): void => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.VirtualPeerCodeReview,
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => [];
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.componentRef.setInput('courseId', undefined);
      fixture.detectChanges();
    };

    it('keeps a prepared VPCR challenge on setup and renders the workbench', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      seedVpcr();
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
      const workbench = fixture.debugElement.query(By.css('app-review-authoring-workbench'));
      expect(workbench).not.toBeNull();
    });

    it('does not hide the VPCR workbench behind a repository-provisioning notice', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.VirtualPeerCodeReview,
        provisioningStatus: 'PROVISIONING',
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => [];
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.componentRef.setInput('courseId', undefined);
      fixture.detectChanges();

      expect(fixture.componentInstance.repositoryPending()).toBe(false);
      expect(navigate).not.toHaveBeenCalled();
      expect(fixture.debugElement.query(By.css('app-review-authoring-workbench'))).not.toBeNull();
    });

    it('asks before the tab is closed with unsaved workbench edits', () => {
      seedVpcr();
      fixture.detectChanges();

      const clean = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(clean);
      expect(clean.defaultPrevented).toBe(false);

      const workbench = fixture.debugElement.query(By.css('app-review-authoring-workbench'))
        .componentInstance as unknown as { setPrTitle(value: string): void };
      workbench.setPrTitle('Edited title');
      fixture.detectChanges();

      const event = new Event('beforeunload', { cancelable: true });
      window.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
    });
  });

  describe('SQL query challenge', () => {
    const seedSql = (files: { path: string; content: string }[]): void => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.SqlQuery,
        language: 'SQL',
      });
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => files;
      setChallenge();
      fixture.componentRef.setInput('courseId', undefined);
      fixture.detectChanges();
    };

    it('keeps a prepared SQL challenge on setup without redirecting back to edit', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      seedSql([]);
      fixture.componentRef.setInput('courseId', undefined);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(navigate).not.toHaveBeenCalled();
      expect(serviceStub.select).toHaveBeenCalledTimes(1);
      expect(nativeText()).toContain('Diseñá el ejercicio, paso a paso.');
    });

    it('treats the transient provisioning 409 as preparing, then reloads and shows the editor once READY', () => {
      vi.useFakeTimers();
      try {
        serviceStub.provisioningStatus.mockReturnValue(
          of({ status: 'READY', retryable: true, errorCode: null, baselineMatches: null }),
        );
        serviceStub.challenge.hasValue = (): boolean => true;
        serviceStub.challenge.value = (): unknown => ({
          ...readyChallenge,
          type: ChallengeType.SqlQuery,
          language: 'SQL',
          provisioningStatus: 'PROVISIONING',
        });
        serviceStub.templateFiles.error = (): unknown => ({
          status: 409,
          error: { type: 'https://tpi.utn.frc/errors/challenge-provisioning' },
        });
        // The reload re-reads the template, which now answers the files.
        serviceStub.reload.mockImplementation(() => {
          serviceStub.templateFiles.error = (): unknown => undefined;
          serviceStub.templateFiles.hasValue = (): boolean => true;
          serviceStub.templateFiles.value = (): unknown => [];
        });
        fixture.componentRef.setInput('challengeId', 'challenge-1');
        fixture.detectChanges();

        expect(fixture.componentInstance.repositoryPending()).toBe(true);
        expect(nativeText()).toContain('Creando el repositorio en GitHub');
        expect(nativeText()).not.toContain('No se pudo cargar el desafío');
        expect(serviceStub.reload).not.toHaveBeenCalled();

        vi.advanceTimersByTime(1000);
        fixture.detectChanges();

        expect(serviceStub.provisioningStatus).toHaveBeenCalledWith('challenge-1');
        expect(serviceStub.reload).toHaveBeenCalled();
        expect(fixture.componentInstance.repositoryPending()).toBe(false);
        expect(nativeText()).not.toContain('No se pudo cargar el desafío');
        expect(nativeText()).toContain('Diseñá el ejercicio, paso a paso.');
      } finally {
        vi.useRealTimers();
      }
    });

    it('waits on a files 409 even when the detail carries no provisioning status', () => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.SqlQuery,
        language: 'SQL',
        provisioningStatus: undefined,
      });
      serviceStub.templateFiles.error = (): unknown => ({
        status: 409,
        error: { type: 'https://tpi.utn.frc/errors/challenge-provisioning' },
      });
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(nativeText()).toContain('Creando el repositorio en GitHub');
      expect(nativeText()).not.toContain('No se pudo cargar el desafío');
    });

    it('still reports a files failure that is not the provisioning refusal', () => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => ({
        ...readyChallenge,
        type: ChallengeType.SqlQuery,
        language: 'SQL',
      });
      serviceStub.templateFiles.error = (): unknown => ({ status: 500, error: {} });
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(nativeText()).toContain('No se pudo cargar el desafío');
    });

    it('shows the SQL key editor instead of the project editor', () => {
      seedSql([{ path: 'README.md', content: '# Suma\n\nConsigna\n' }]);
      const page = fixture.componentInstance;
      expect(page.isSql()).toBe(true);
      expect(page.isInline()).toBe(false);
      expect(nativeText()).toContain('Diseñá el ejercicio, paso a paso.');
      expect(nativeText()).toContain('¿Qué debe resolver el alumno?');
      expect(nativeText()).not.toContain('Agregar archivo');
    });

    it('saves the key, the starter and the README as one commit', () => {
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        datasets: [{ id: 'visible', seed: 'INSERT INTO a VALUES (1);' }],
        reference: 'SELECT id FROM a',
      });
      page.onSqlStarter('-- escribí tu consulta\nSELECT\n');
      page.saveContent();
      const [files] = serviceStub.syncTemplate.mock.calls[0] as [
        { path: string; content: string }[],
      ];
      expect(files.map(file => file.path).sort()).toEqual([
        'README.md',
        'starter.sql',
        'tests/answer-key.yml',
      ]);
      const key = JSON.parse(files.find(file => file.path === 'tests/answer-key.yml')!.content) as {
        type: string;
        kind: string;
        reference: string;
      };
      expect(key.type).toBe('SQL_QUERY');
      expect(key.kind).toBe('QUERY');
      expect(key.reference).toBe('SELECT id FROM a');
    });

    it('keeps the remote reference when the key editor changes after the baseline adopts it', () => {
      const baseline = new Subject<{
        files: { path: string; content: string }[];
        refs: { ref: string; sha: string | null }[];
      }>();
      serviceStub.readTemplateBaseline.mockReturnValue(baseline);
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        datasets: [{ id: 'visible', seed: 'INSERT INTO a VALUES (1);' }],
        reference: 'SELECT id FROM local',
      });
      page.saveContent();

      const remoteRefs = [{ ref: 'refs/heads/main', sha: 'main-sha-1' }];
      baseline.next({
        files: [
          {
            path: 'tests/answer-key.yml',
            content: toSqlAnswerKeyFile({
              ...page.sqlKey(),
              schema: 'CREATE TABLE a (id INT);',
              datasets: [{ id: 'visible', seed: 'INSERT INTO a VALUES (1);' }],
              reference: 'SELECT id FROM other-tab',
            }),
          },
        ],
        refs: remoteRefs,
      });
      baseline.complete();
      expect(serviceStub.adoptBaselineRefs).toHaveBeenCalledWith(remoteRefs);
      const adopted = JSON.parse(
        page.draft().find(file => file.path === 'tests/answer-key.yml')!.content,
      ) as { reference: string };
      expect(adopted.reference).toBe('SELECT id FROM other-tab');

      // The next form change starts from the key the editor shows, which must be the adopted one.
      page.onSqlKey({ ...page.sqlKey(), schema: 'CREATE TABLE a (id INT, label TEXT);' });
      page.saveContent();

      const [files] = serviceStub.syncTemplate.mock.calls[1] as [
        { path: string; content: string }[],
      ];
      const key = JSON.parse(files.find(file => file.path === 'tests/answer-key.yml')!.content) as {
        reference: string;
      };
      expect(key.reference).toBe('SELECT id FROM other-tab');
      expect(page.sqlKey().reference).toBe('SELECT id FROM other-tab');
    });

    it('keeps a pending local SQL edit when a delayed baseline brings another key', () => {
      const baseline = new Subject<{
        files: { path: string; content: string }[];
        refs: { ref: string; sha: string | null }[];
      }>();
      serviceStub.readTemplateBaseline.mockReturnValue(baseline);
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        datasets: [{ id: 'visible', seed: 'INSERT INTO a VALUES (1);' }],
        reference: 'SELECT id FROM saved',
      });
      page.saveContent();

      page.onSqlKey({
        ...page.sqlKey(),
        reference: 'SELECT id FROM pending',
        numericTolerance: '1.',
      });
      const remoteRefs = [{ ref: 'refs/heads/main', sha: 'main-sha-2' }];
      baseline.next({
        files: [
          {
            path: 'tests/answer-key.yml',
            content: toSqlAnswerKeyFile({
              ...page.sqlKey(),
              schema: 'CREATE TABLE a (id INT);',
              datasets: [{ id: 'visible', seed: 'INSERT INTO a VALUES (1);' }],
              reference: 'SELECT id FROM other-tab',
            }),
          },
        ],
        refs: remoteRefs,
      });
      baseline.complete();

      expect(page.sqlKey().reference).toBe('SELECT id FROM pending');
      expect(page.sqlKey().numericTolerance).toBe('1.');
      const key = JSON.parse(
        page.draft().find(file => file.path === 'tests/answer-key.yml')!.content,
      ) as { reference: string };
      expect(key.reference).toBe('SELECT id FROM pending');
      expect(serviceStub.adoptBaselineRefs).toHaveBeenCalledWith(remoteRefs);
    });

    it('drops the starter file when its text is cleared', () => {
      seedSql([{ path: 'starter.sql', content: 'SELECT' }]);
      const page = fixture.componentInstance;
      page.onSqlStarter('  ');
      expect(page.draft().some(file => file.path === 'starter.sql')).toBe(false);
    });

    it('rejects an incomplete SQL setup before any HTTP mutation', () => {
      const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
      seedSql([]);
      const page = fixture.componentInstance;
      page.onStatementChange('');
      page.saveSqlSetup();

      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
      expect(page.contentError()).toBeTruthy();
      expect(page.savingContent()).toBe(false);
      // The wizard's danger callout says it; no toast repeats it.
      expect(toastError).not.toHaveBeenCalled();
    });

    it('reports a failed SQL save only in the wizard callout', () => {
      const toastError = vi.spyOn(TestBed.inject(ToastService), 'error');
      serviceStub.syncTemplate.mockReturnValue(
        throwError(() => new ChallengeAuthoringWriteError(503, 'unavailable')),
      );
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        reference: 'SELECT id FROM a',
      });
      page.saveSqlSetup();
      fixture.detectChanges();

      expect(page.contentError()).toBeTruthy();
      expect(nativeText()).toContain(page.contentError() ?? '');
      expect(toastError).not.toHaveBeenCalled();
    });

    it('does not silently replace a cleared exercise name', () => {
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlTitle('  ');
      page.saveSqlSetup();

      expect(engineStub.updateChallenge).not.toHaveBeenCalled();
      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
      expect(page.contentError()).toBeTruthy();
    });

    it('leaves a key written by hand untouched and says so', () => {
      seedSql([{ path: 'tests/answer-key.yml', content: 'schema_version: 1\nkind: QUERY\n' }]);
      expect(fixture.componentInstance.sqlKeyEditable()).toBe(false);
      expect(nativeText()).not.toContain('Diseñá el ejercicio, paso a paso.');
    });

    it('starts the name from the engine and renames the challenge there before the content', () => {
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      seedSql([]);
      const page = fixture.componentInstance;
      expect(page.sqlTitle()).toBe('Clientes');

      page.onSqlTitle('Clientes con más de una compra');
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        reference: 'SELECT id FROM a',
      });
      page.saveSqlSetup();

      expect(engineStub.updateChallenge).toHaveBeenCalledWith(
        'challenge-1',
        {
          title: 'Clientes con más de una compra',
          description: 'Ejercicio de SQL',
          difficulty: 'BASIC',
          retries: 2,
          approvalThreshold: 60,
          dueDate: '2026-11-30T23:59:00',
          opensAt: null,
          settings: expect.any(Object) as object,
          baseVersion: 4,
        },
        expect.anything(),
      );
      expect(serviceStub.syncTemplate).toHaveBeenCalledTimes(1);
      expect(success).toHaveBeenCalledWith('Ejercicio guardado');
    });

    it('does not touch the engine when the name did not change', () => {
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        reference: 'SELECT id FROM a',
      });
      page.saveSqlSetup();

      expect(engineStub.updateChallenge).not.toHaveBeenCalled();
      expect(serviceStub.syncTemplate).toHaveBeenCalledTimes(1);
    });

    it('keeps the content unsaved and says why when the engine refuses the name', () => {
      engineStub.updateChallenge.mockImplementation(() =>
        throwError(() => new HttpErrorResponse({ status: 409, statusText: 'Conflict' })),
      );
      seedSql([]);
      const page = fixture.componentInstance;
      page.onSqlTitle('Otro nombre');
      page.onSqlKey({
        ...page.sqlKey(),
        schema: 'CREATE TABLE a (id INT);',
        reference: 'SELECT id FROM a',
      });
      page.saveSqlSetup();

      expect(serviceStub.syncTemplate).not.toHaveBeenCalled();
      expect(page.contentError()).toContain('El desafío cambió mientras lo editabas');
    });

    describe('when the engine answers after the detail', () => {
      const lateVersions = signal<unknown[] | undefined>(undefined);

      beforeEach(() => {
        lateVersions.set(undefined);
        engineStub.getChallengeVersionsResource.mockReturnValueOnce({
          ...resourceStub,
          hasValue: (): boolean => lateVersions() !== undefined,
          value: (): unknown => lateVersions(),
        });
        fixture.destroy();
        fixture = TestBed.createComponent(ChallengeContentPageComponent);
      });

      it('keeps the name the professor already typed', () => {
        seedSql([]);
        const page = fixture.componentInstance;
        expect(page.sqlTitle()).toBe('Suma');

        page.onSqlTitle('Nombre nuevo');
        lateVersions.set([{ ...engineVersion, title: 'Clientes' }]);
        fixture.detectChanges();

        expect(page.sqlTitle()).toBe('Nombre nuevo');
        expect(page.sqlTitleDirty()).toBe(true);
      });

      it('takes the name of the engine while nothing was typed', () => {
        seedSql([]);
        const page = fixture.componentInstance;

        lateVersions.set([{ ...engineVersion, title: 'Clientes' }]);
        fixture.detectChanges();

        expect(page.sqlTitle()).toBe('Clientes');
        expect(page.sqlTitleDirty()).toBe(false);
      });
    });

    it.each(['DML', 'DDL'] as const)(
      'sends the verification query of a new %s exercise, which the backend requires',
      kind => {
        seedSql([]);
        const page = fixture.componentInstance;
        page.onSqlKey({
          ...emptySqlAnswerKey(),
          kind,
          schema: 'CREATE TABLE a (id INT);',
          reference: 'INSERT INTO a VALUES (1);',
          verifyQuery: 'SELECT id FROM a',
        });
        page.saveSqlSetup();

        const [files] = serviceStub.syncTemplate.mock.calls[0] as [
          { path: string; content: string }[],
        ];
        const key = JSON.parse(
          files.find(file => file.path === 'tests/answer-key.yml')!.content,
        ) as {
          kind: string;
          verify_query?: string;
        };
        expect(key.kind).toBe(kind);
        expect(key.verify_query).toBe('SELECT id FROM a');
      },
    );

    it('hands the challenge over with the resolved SQL composition', () => {
      composition(['sql-query'], { language: 'SQL' });
      setChallenge('challenge-1', 'course-1', undefined, ChallengeType.SqlQuery);
      fixture.detectChanges();
      expect(serviceStub.ensureFromMotor).toHaveBeenCalledWith(
        'challenge-1',
        'course-1',
        ChallengeType.SqlQuery,
        undefined,
        'SQL',
        'NONE',
        {
          technologies: ['sql-query'],
          compositionVersion: 1,
          executionFunction: null,
          persistenceKind: null,
        },
      );
    });
  });

  describe('statement preview', () => {
    const architectureChallenge = {
      ...readyChallenge,
      type: 'ARCHITECTURE_AND_MICROSERVICES_MODELING',
      statement: '# Capas',
    };

    const seedChallenge = (challenge: typeof readyChallenge): void => {
      serviceStub.challenge.hasValue = (): boolean => true;
      serviceStub.challenge.value = (): unknown => challenge;
      serviceStub.templateFiles.hasValue = (): boolean => true;
      serviceStub.templateFiles.value = (): unknown => [];
      setChallenge();
    };

    const previewElement = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-markdown-viewer');

    const typeStatement = (value: string): void => {
      const textarea = (fixture.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>(
        'generic-textarea textarea',
      );
      if (!textarea) {
        throw new Error('statement textarea not found');
      }
      textarea.value = value;
      textarea.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };

    beforeEach(() => {
      vi.useFakeTimers();
    });

    afterEach(() => {
      vi.useRealTimers();
    });

    it('shows the preview of the loaded statement right away for the architecture type', () => {
      seedChallenge(architectureChallenge);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(nativeText()).toContain('Vista previa');
      expect(previewElement()?.querySelector('h1')?.textContent).toBe('Capas');
    });

    it('does not render the preview for a type without preview support', () => {
      seedChallenge({ ...readyChallenge, type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
      fixture.detectChanges();
      fixture.detectChanges();

      expect(nativeText()).not.toContain('Vista previa');
      expect(previewElement()).toBeNull();
    });

    it('shows a hint instead of the viewer when the draft is empty', () => {
      seedChallenge(architectureChallenge);
      fixture.detectChanges();
      fixture.detectChanges();

      typeStatement('');
      vi.advanceTimersByTime(400);
      fixture.detectChanges();

      expect(nativeText()).toContain('Escribí el enunciado para ver la vista previa.');
      expect(previewElement()).toBeNull();
    });

    it('updates the preview only after the debounce when the textarea changes', () => {
      seedChallenge(architectureChallenge);
      fixture.detectChanges();
      fixture.detectChanges();

      typeStatement('## Microservicios');
      vi.advanceTimersByTime(399);
      fixture.detectChanges();
      expect(previewElement()?.querySelector('h1')?.textContent).toBe('Capas');

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(previewElement()?.querySelector('h2')?.textContent).toBe('Microservicios');
    });

    it('keeps only the last keystroke of a burst', () => {
      seedChallenge(architectureChallenge);
      fixture.detectChanges();
      fixture.detectChanges();

      typeStatement('## Uno');
      vi.advanceTimersByTime(300);
      typeStatement('## Dos');
      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      expect(previewElement()?.querySelector('h1')?.textContent).toBe('Capas');

      vi.advanceTimersByTime(100);
      fixture.detectChanges();
      expect(previewElement()?.querySelector('h2')?.textContent).toBe('Dos');
    });
  });

  describe('breadcrumb hierarchy', () => {
    it('binds course hierarchy when opened from course context', () => {
      setChallenge();
      useContext();
      fixture.detectChanges();

      const crumbs = fixture.componentInstance.parentCrumb();
      expect(crumbs).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Programming', path: RETURN_URL },
      ]);
      expect(JSON.stringify(crumbs)).not.toContain('/challenges');
    });

    it('returns null when standalone without course context', () => {
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.componentRef.setInput('courseId', undefined);
      fixture.componentRef.setInput('cohortId', undefined);
      params.next(convertToParamMap({}));
      fixture.detectChanges();

      const crumbs = fixture.componentInstance.parentCrumb();
      expect(crumbs).toBeNull();
    });
  });
});
