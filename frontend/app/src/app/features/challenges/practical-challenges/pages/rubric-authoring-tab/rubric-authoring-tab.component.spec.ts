import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MandatoryConditionsPanelComponent } from '../../ui/mandatory-conditions-panel/mandatory-conditions-panel.component';

import { of, throwError } from 'rxjs';
import { afterEach, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import { GRADING_PLAN_ENABLED } from '../../data-access/grading-plan.flag';
import { fakeResource } from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { GradingPlanTemplatesService } from '../../data-access/grading-plan-templates.service';
import {
  fakeLanguageCatalog,
  provideFakeLanguageCatalog,
} from '../../data-access/language-catalog-testing';
import {
  LlmGradingPrompt,
  PROMPT_APPROVAL_REQUIRED_CODE,
} from '../../data-access/llm-grading-prompt.models';
import {
  GradingEvaluator,
  LlmGradingRubric,
  LlmGradingRubricRequest,
} from '../../data-access/llm-grading-rubric.models';
import {
  LlmGradingRubricService,
  LlmRubricWriteError,
} from '../../data-access/llm-grading-rubric.service';
import {
  RubricAuthoringService,
  RubricWriteError,
} from '../../data-access/rubric-authoring.service';
import { RubricLibraryService } from '../../data-access/rubric-library.service';
import {
  TEST_CATALOG,
  TEST_DOCUMENT,
  TEST_DOCUMENT_WITH_CRITERIA,
  TEST_PRESET,
  validationOf,
} from '../../data-access/rubric-document-testing';
import { RubricDocument } from '../../data-access/rubric-document.models';
import { RubricEditorComponent } from '../../ui/rubric-editor/rubric-editor.component';
import { RubricLibraryPanelComponent } from '../rubric-library-panel/rubric-library-panel.component';
import { GradingPlanTabComponent } from '../grading-plan-tab/grading-plan-tab.component';
import { LlmGradingRubricTabComponent } from '../llm-grading-rubric-tab/llm-grading-rubric-tab.component';
import { LlmPromptApprovalModalComponent } from '../llm-prompt-approval-modal/llm-prompt-approval-modal.component';
import { RubricAuthoringTabComponent } from './rubric-authoring-tab.component';

describe('RubricAuthoringTabComponent', () => {
  interface FakeResource {
    hasValue: ReturnType<typeof vi.fn>;
    value: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
    reload: ReturnType<typeof vi.fn>;
    set: ReturnType<typeof vi.fn>;
  }
  const resource = (value?: unknown): FakeResource => ({
    hasValue: vi.fn(() => value !== undefined),
    value: vi.fn(() => value),
    error: vi.fn((): unknown => undefined),
    reload: vi.fn(),
    set: vi.fn(),
  });
  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  /** Template the backend offers as editable starting content; its weights total exactly 100. */
  const templateRubric: LlmGradingRubricRequest = {
    criteria: [
      {
        criterionId: 'functional_correctness',
        label: 'Functional correctness',
        description: 'Satisfy the stated requirements.',
        weight: 70,
      },
      {
        criterionId: 'code_quality',
        label: 'Code quality',
        description: 'Clear naming.',
        weight: 30,
      },
    ],
    instructionSections: [],
  };
  const storedLlmRubric: LlmGradingRubric = {
    ...templateRubric,
    rubricVersionId: 'version-1',
    challengeId: 'challenge-1',
    rubricVersion: 2,
    promptTemplateVersion: 'practical-grading-v1',
  };
  /** Preview the backend answers while the saved prompt still waits for the creator. */
  const pendingPrompt: LlmGradingPrompt = {
    rubricVersionId: 'version-1',
    promptTemplateVersion: 'practical-grading-v1',
    previewSha256: 'a'.repeat(64),
    systemInstructions: 'You evaluate repository programming solutions.',
    inputJson: JSON.stringify({
      criteria: [
        {
          criterion_id: 'functional_correctness',
          label: 'Functional correctness',
          description: 'Satisfy the stated requirements.',
          weight: 70,
        },
      ],
      private_instruction_sections: [],
      submission: { files: [{ path: '{{attempt.file_path}}' }] },
    }),
    outputSchemaJson: JSON.stringify({ required: ['criteria', 'summary'] }),
    approvalStatus: 'PENDING',
    approvedBy: null,
    approvedAt: null,
  };
  let api: {
    document: FakeResource;
    catalog: FakeResource;
    presets: FakeResource;
    current: FakeResource;
    select: ReturnType<typeof vi.fn>;
    reload: ReturnType<typeof vi.fn>;
    validate: ReturnType<typeof vi.fn>;
    saveDocument: ReturnType<typeof vi.fn>;
    refreshDocument: ReturnType<typeof vi.fn>;
  };
  let evaluatorResource: FakeResource;
  let library: {
    profiles: FakeResource;
    current: FakeResource;
    select: ReturnType<typeof vi.fn>;
    reload: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    retire: ReturnType<typeof vi.fn>;
    apply: ReturnType<typeof vi.fn>;
  };
  let llm: {
    templateResource: ReturnType<typeof vi.fn>;
    rubric: ReturnType<typeof vi.fn>;
    evaluator: ReturnType<typeof vi.fn>;
    attemptCriteria: ReturnType<typeof vi.fn>;
    readRubric: ReturnType<typeof vi.fn>;
    readPrompt: ReturnType<typeof vi.fn>;
    approvePrompt: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    selectEvaluator: ReturnType<typeof vi.fn>;
  };
  let fixture: ComponentFixture<RubricAuthoringTabComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (...args: [aiEnabled?: boolean, evaluatorIntention?: string | null]): void => {
    fixture = TestBed.createComponent(RubricAuthoringTabComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    const enabled = args.length > 0 ? args[0] : false;
    fixture.componentRef.setInput('aiEnabled', enabled);
    if (args[1] !== undefined) {
      fixture.componentRef.setInput('evaluatorIntention', args[1]);
    }
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    toast.success.mockClear();
    toast.warning.mockClear();
    toast.error.mockClear();
    api = {
      document: resource(TEST_DOCUMENT_WITH_CRITERIA),
      catalog: resource(TEST_CATALOG),
      presets: resource({ language: 'JAVA', presets: [TEST_PRESET] }),
      // The rubric in force, without metadata of its own: the language catalog describes it.
      current: resource({ language: 'JAVA' }),
      select: vi.fn(),
      reload: vi.fn(),
      validate: vi.fn((document: RubricDocument) => of(validationOf(document))),
      saveDocument: vi.fn(() => of({})),
      refreshDocument: vi.fn(() => of(TEST_DOCUMENT_WITH_CRITERIA)),
    };
    evaluatorResource = resource();
    llm = {
      templateResource: vi.fn(() => resource()),
      rubric: vi.fn(() => resource()),
      evaluator: vi.fn(() => evaluatorResource),
      attemptCriteria: vi.fn(() => resource()),
      readRubric: vi.fn(() => of(null)),
      readPrompt: vi.fn(() => of(pendingPrompt)),
      approvePrompt: vi.fn(() => of({ ...pendingPrompt, approvalStatus: 'APPROVED' })),
      save: vi.fn(() => of(storedLlmRubric)),
      selectEvaluator: vi.fn(() => of({ challengeId: 'challenge-1', evaluator: 'LLM' })),
    };
    library = {
      profiles: resource([]),
      current: resource(),
      select: vi.fn(),
      reload: vi.fn(),
      save: vi.fn(),
      retire: vi.fn(),
      apply: vi.fn(() => of({ libraryName: 'Algorithms' })),
    };
    TestBed.configureTestingModule({
      providers: [
        provideFakeLanguageCatalog(),
        { provide: RubricAuthoringService, useValue: api },
        { provide: RubricLibraryService, useValue: library },
        { provide: LlmGradingRubricService, useValue: llm },
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const editor = (): RubricEditorComponent =>
    fixture.debugElement.query(By.directive(RubricEditorComponent))
      .componentInstance as RubricEditorComponent;
  /** Lets the pause after an edit go by and the dry run answer. */
  const settle = (): void => {
    fixture.detectChanges();
    vi.advanceTimersByTime(500);
    fixture.detectChanges();
  };

  it('selects the challenge when mounted and clears the selection when destroyed', () => {
    render();

    expect(api.select).toHaveBeenCalledWith('challenge-1');

    fixture.destroy();

    expect(api.select.mock.calls.at(-1)).toEqual([undefined]);
  });

  it('renders the editor once the document and the catalog are loaded', () => {
    render();

    expect(host().querySelector('app-rubric-editor')).not.toBeNull();
    expect(fixture.componentInstance.isLoading()).toBe(false);
  });

  it('shows no editor and a retry when the language catalog failed, instead of assuming Java', () => {
    const catalog = fakeLanguageCatalog();
    catalog.languages.set([]);
    catalog.state.set('error');
    render();

    expect(host().querySelector('app-rubric-editor')).toBeNull();
    expect(host().querySelector('app-language-catalog-notice generic-callout')).not.toBeNull();
    expect(fixture.componentInstance.isLoading()).toBe(false);
    host()
      .querySelector<HTMLButtonElement>('app-language-catalog-notice generic-button button')
      ?.click();
    expect(catalog.reloads()).toBe(1);
  });

  it('waits for the language catalog while it loads', () => {
    const catalog = fakeLanguageCatalog();
    // Like the real service: no languages until the catalog is ready.
    catalog.languages.set([]);
    catalog.state.set('loading');
    render();

    expect(host().querySelector('app-rubric-editor')).toBeNull();
    expect(fixture.componentInstance.isLoading()).toBe(true);
  });

  describe('a challenge whose language the catalog cannot describe', () => {
    const OFFICIAL_WEIGHTS = { correctness: 50, performance: 20, complexity: 10, style: 20 };
    const documentOf = (language: string): RubricDocument => ({
      ...TEST_DOCUMENT,
      language,
      base: {
        ...TEST_DOCUMENT.base,
        weights: OFFICIAL_WEIGHTS,
        styleChecks: ['NAMING', 'LONG_METHOD'],
      },
    });
    const unavailable = (code: string): void => {
      const catalog = fakeLanguageCatalog();
      catalog.languages.set([]);
      catalog.unavailable.set([{ code, name: code === 'CSHARP' ? 'C#' : code, reason: 'Down' }]);
    };

    ['CSHARP', 'TYPESCRIPT', 'JAVA'].forEach(language => {
      it(`shows the saved ${language} rubric read-only when the catalog does not offer it`, () => {
        api.document = resource(documentOf(language));
        api.current = resource({ language });
        unavailable(language);
        render();

        expect(host().querySelector('app-rubric-editor')).toBeNull();
        expect(host().querySelector('app-rubric-library-panel')).toBeNull();
        const text = host().textContent ?? '';
        expect(text).toContain('Rendimiento: 20');
        expect(text).toContain('Estilo: 20');
        expect(text).toContain('NAMING');
        expect(text).toContain('LONG_METHOD');
        expect(fixture.componentInstance.isLoading()).toBe(false);
      });
    });

    it('cannot save, and never sends a rewritten correctness-only rubric', () => {
      api.document = resource(documentOf('CSHARP'));
      api.current = resource({ language: 'CSHARP' });
      unavailable('CSHARP');
      render();

      expect(fixture.componentInstance.canSaveChanges()).toBe(false);
      fixture.componentInstance.saveChanges();

      expect(api.saveDocument).not.toHaveBeenCalled();
      expect(api.validate).not.toHaveBeenCalled();
    });

    it('keeps the official dimensions when the rubric itself describes the language and the catalog is down', () => {
      api.document = resource(documentOf('CSHARP'));
      api.current = resource({
        language: 'CSHARP',
        applicableDimensions: ['correctness', 'performance', 'complexity', 'style'],
        availableStyleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
        defaultStyleChecks: ['NAMING'],
      });
      const catalog = fakeLanguageCatalog();
      catalog.languages.set([]);
      catalog.state.set('error');
      render();
      settle();

      expect(editor().builtDocument()?.base.weights).toEqual(OFFICIAL_WEIGHTS);
      expect(editor().builtDocument()?.base.styleChecks).toEqual(['NAMING', 'LONG_METHOD']);
      expect(editor().pendingChanges()).toBe(0);
      // Even a save that goes out carries the official rubric, never a rewritten one.
      fixture.componentInstance.saveChanges();
      const sent = api.saveDocument.mock.calls[0][0] as RubricDocument;
      expect(sent.base.weights).toEqual(OFFICIAL_WEIGHTS);
      expect(sent.base.styleChecks).toEqual(['NAMING', 'LONG_METHOD']);
    });

    it('prefers what the rubric reports over the catalog for an existing challenge', () => {
      api.current = resource({
        language: 'JAVA',
        applicableDimensions: ['correctness', 'performance'],
        availableStyleChecks: [],
        defaultStyleChecks: [],
      });
      render();

      expect(editor().applicable()).not.toContain('style');
      expect(editor().applicable()).toContain('performance');
    });

    it('keeps the mounted editor and its unsaved draft when the catalog fails afterwards', () => {
      const catalog = fakeLanguageCatalog();
      render();
      settle();
      editor().changeArea('correctness', 30);
      settle();
      const mounted = editor();
      const edited = mounted.builtDocument();
      expect(mounted.pendingChanges()).toBeGreaterThan(0);

      catalog.languages.set([]);
      catalog.state.set('error');
      settle();

      expect(editor()).toBe(mounted);
      expect(mounted.builtDocument()).toEqual(edited);
      expect(mounted.pendingChanges()).toBeGreaterThan(0);
      expect(host().querySelector('app-language-catalog-notice')).toBeNull();

      // The retry that follows does not reset it either.
      catalog.state.set('loading');
      settle();
      expect(editor()).toBe(mounted);
      expect(mounted.builtDocument()).toEqual(edited);
    });
  });

  describe('library', () => {
    const panel = (): RubricLibraryPanelComponent =>
      fixture.debugElement.query(By.directive(RubricLibraryPanelComponent))
        .componentInstance as RubricLibraryPanelComponent;

    it('shows the library panel after the editor and selects the challenge', () => {
      render();

      const element = host().querySelector('app-rubric-library-panel');
      expect(element).not.toBeNull();
      expect(element?.previousElementSibling?.tagName.toLowerCase()).toBe('app-rubric-editor');
      expect(library.select).toHaveBeenCalledWith('challenge-1');
    });

    it('hands the panel the language, the rubric on screen and the clean state', () => {
      render();
      settle();

      expect(panel().challengeId()).toBe('challenge-1');
      expect(panel().language()).toBe(TEST_DOCUMENT_WITH_CRITERIA.language);
      expect(panel().candidate()).toEqual(editor().builtDocument());
      expect(panel().dirty()).toBe(false);
      expect(panel().rubricInvalid()).toBe(false);
    });

    it('tells the panel about unsaved edits, and follows the rubric on screen', () => {
      render();
      settle();

      editor().changeArea('correctness', 30);
      settle();

      expect(panel().dirty()).toBe(true);
      expect(panel().candidate()).toEqual(editor().builtDocument());
      expect(panel().candidate()?.base.weights.correctness).toBeLessThan(60);
    });

    it('tells the panel when the dry run rejects the draft', () => {
      api.validate.mockReturnValue(
        throwError(
          () =>
            new RubricWriteError(422, 'invalid', undefined, [
              { field: 'criteria.items[0].params.max_statements', code: 'RUBRIC_OUT_OF_RANGE' },
            ]),
        ),
      );
      render();

      settle();

      expect(panel().rubricInvalid()).toBe(true);
    });

    it('does not read the document again over edits made after applying a profile', () => {
      render();
      settle();
      editor().changeArea('correctness', 30);
      settle();
      api.refreshDocument.mockClear();

      panel().applied.emit();

      expect(api.refreshDocument).not.toHaveBeenCalled();
    });

    it('reads the rubric in force again after publishing a document', () => {
      render();
      settle();
      editor().changeArea('correctness', 30);
      settle();
      library.current.reload.mockClear();

      fixture.componentInstance.saveChanges();

      expect(library.current.reload).toHaveBeenCalledTimes(1);
    });

    it('reads the document again when a library profile was applied', () => {
      render();
      api.refreshDocument.mockClear();

      panel().applied.emit();

      expect(api.refreshDocument).toHaveBeenCalledTimes(1);
    });

    it('falls back to a reload when the document cannot be read after applying', () => {
      api.refreshDocument.mockReturnValue(throwError(() => new Error('boom')));
      render();

      fixture.componentInstance.libraryProfileApplied();

      expect(api.document.reload).toHaveBeenCalledTimes(1);
    });

    it('does not offer the library while the hybrid plan or the LLM editor is shown', () => {
      evaluatorResource = resource({ challengeId: 'challenge-1', evaluator: 'LLM' });
      llm.evaluator.mockReturnValue(evaluatorResource);

      render(true);

      expect(host().querySelector('app-rubric-library-panel')).toBeNull();
    });
  });

  it('renders the loading state while the reads are pending', () => {
    api.document = resource();

    render();

    expect(host().querySelector('app-rubric-editor')).toBeNull();
    expect(fixture.componentInstance.isLoading()).toBe(true);
    expect(host().textContent).toContain('Cargando');
  });

  it('offers to retry when a read failed', () => {
    api.catalog = resource();
    api.catalog.error.mockReturnValue(new Error('boom'));

    render();
    host().querySelector<HTMLElement>('generic-callout generic-button button')?.click();

    expect(host().textContent).toContain('No se pudo cargar la rúbrica');
    expect(api.reload.mock.calls.length).toBe(1);
  });

  describe('dry run', () => {
    it('checks the rubric once the professor pauses and keeps the answer', () => {
      render();

      settle();

      expect(api.validate.mock.calls.length).toBe(1);
      expect(fixture.componentInstance.validation().status).toBe('valid');
    });

    it('does not check on every edit, only after the pause', () => {
      render();
      settle();
      api.validate.mockClear();

      editor().changeArea('correctness', 30);
      fixture.detectChanges();
      editor().changeArea('correctness', 35);
      settle();

      expect(api.validate.mock.calls.length).toBe(1);
    });

    it('keeps the problems of a 422 and refuses to save until they are fixed', () => {
      api.validate.mockReturnValue(
        throwError(
          () =>
            new RubricWriteError(422, 'invalid', undefined, [
              { field: 'criteria.items[0].params.max_statements', code: 'RUBRIC_OUT_OF_RANGE' },
            ]),
        ),
      );
      render();

      settle();

      expect(fixture.componentInstance.validation().status).toBe('invalid');
      expect(fixture.componentInstance.canSaveChanges()).toBe(false);
    });

    it('says the check failed, without blocking, when the backend cannot answer', () => {
      api.validate.mockReturnValue(throwError(() => new RubricWriteError(503, 'down')));
      render();

      settle();

      expect(fixture.componentInstance.validation().status).toBe('failed');
    });
  });

  describe('save', () => {
    const edit = (): void => {
      render();
      settle();
      editor().changeArea('correctness', 30);
      settle();
    };

    it('validates, publishes the document, reads it again and tells the professor', () => {
      edit();
      const calls: string[] = [];
      api.validate.mockImplementation((document: RubricDocument) => {
        calls.push('validate');
        return of(validationOf(document));
      });
      api.saveDocument.mockImplementation(() => {
        calls.push('save');
        return of({});
      });
      api.refreshDocument.mockImplementation(() => {
        calls.push('refresh');
        return of(TEST_DOCUMENT_WITH_CRITERIA);
      });

      fixture.componentInstance.saveChanges();

      expect(calls).toEqual(['validate', 'save', 'refresh']);
      expect(
        (api.saveDocument.mock.calls[0][0] as RubricDocument).base.weights.correctness < 60,
      ).toBe(true);
      expect(toast.success.mock.calls.length).toBe(1);
      expect(fixture.componentInstance.saving()).toBe(false);
    });

    it('stays quiet on success and tells the caller when asked to', () => {
      edit();
      const onSettled = vi.fn();

      fixture.componentInstance.saveChanges({ quietSuccess: true, onSettled });

      expect(toast.success).not.toHaveBeenCalled();
      expect(onSettled).toHaveBeenCalledTimes(1);
      expect(onSettled).toHaveBeenCalledWith(true);
    });

    it('tells the caller about a failed save and still reports the failure itself', () => {
      edit();
      api.saveDocument.mockReturnValueOnce(throwError(() => new Error('unavailable')));
      const onSettled = vi.fn();

      fixture.componentInstance.saveChanges({ quietSuccess: true, onSettled });

      expect(onSettled).toHaveBeenCalledTimes(1);
      expect(onSettled).toHaveBeenCalledWith(false);
      expect(toast.error).toHaveBeenCalledTimes(1);
    });

    it('tells the caller nothing was saved when the rubric cannot be saved', () => {
      edit();
      fixture.componentInstance.saving.set(true);
      const onSettled = vi.fn();

      fixture.componentInstance.saveChanges({ onSettled });

      expect(api.saveDocument).not.toHaveBeenCalled();
      expect(onSettled).toHaveBeenCalledTimes(1);
      expect(onSettled).toHaveBeenCalledWith(false);
    });

    it('does nothing while it is already saving', () => {
      edit();
      fixture.componentInstance.saving.set(true);

      fixture.componentInstance.saveChanges();

      expect(api.saveDocument).not.toHaveBeenCalled();
    });

    it('marks the problems on the rubric when the backend rejects the document', () => {
      edit();
      api.saveDocument.mockReturnValue(
        throwError(
          () =>
            new RubricWriteError(422, 'invalid', undefined, [
              { field: 'criteria.pending_policy', code: 'RUBRIC_UNKNOWN_VALUE' },
            ]),
        ),
      );

      fixture.componentInstance.saveChanges();

      expect(fixture.componentInstance.validation().status).toBe('invalid');
      // The marks and the summary on the rubric are the one message.
      expect(toast.error.mock.calls.length).toBe(0);
      expect(fixture.componentInstance.saving()).toBe(false);
    });

    it('lets the teacher choose between the current rubric and the edits when it changed meanwhile', () => {
      edit();
      api.saveDocument.mockReturnValue(throwError(() => new RubricWriteError(409, 'conflict')));

      fixture.componentInstance.saveChanges();
      fixture.detectChanges();

      // The edits are not dropped by reading the rubric again on its own.
      expect(api.document.reload.mock.calls.length).toBe(0);
      expect(fixture.componentInstance.conflictNotice()).toBe(true);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'La rúbrica cambió mientras la editabas',
      );

      fixture.componentInstance.loadCurrentRubric();

      expect(api.document.reload.mock.calls.length).toBe(1);
      expect(fixture.componentInstance.conflictNotice()).toBe(false);
    });

    describe('save errors never show the backend text (UUID-010)', () => {
      const BACKEND =
        "Unknown style check 'NAME_NOT_DESCRIPTIVE'; allowed: NAMING, LONG_METHOD, DUPLICATE_LITERAL";
      const INVALID_TITLE = 'La rúbrica tiene datos que el corrector no acepta.';
      const INVALID_DETAIL =
        'Revisá que los criterios de estilo elegidos existan para este lenguaje y que, si Estilo pesa en la nota, tenga al menos un criterio activo.';
      const failWith = (error: unknown): void => {
        api.saveDocument.mockReturnValue(throwError(() => error));
        edit();
        fixture.componentInstance.saveChanges();
      };
      const shown = (): string => JSON.stringify(toast.error.mock.calls);

      it('explains an invalid rubric in its own words instead of the backend text', () => {
        failWith(
          new RubricWriteError(400, 'invalid', {
            type: 'https://tpi.utn.frc/errors/invalid-evaluation-rubric',
            title: 'invalid-evaluation-rubric',
            detail: BACKEND,
            retryAfter: undefined,
          }),
        );

        expect(toast.error).toHaveBeenCalledWith(INVALID_TITLE, INVALID_DETAIL);
        expect(shown()).not.toContain('NAME_NOT_DESCRIPTIVE');
        expect(fixture.componentInstance.saving()).toBe(false);
      });

      it('never forwards the backend title or type either', () => {
        failWith(
          new RubricWriteError(400, 'invalid', {
            type: 'https://tpi.utn.frc/errors/invalid-evaluation-rubric',
            title: 'invalid-evaluation-rubric',
            detail: BACKEND,
            retryAfter: undefined,
          }),
        );

        expect(shown()).not.toContain('invalid-evaluation-rubric');
        expect(shown()).not.toContain('tpi.utn.frc');
      });

      it('explains a 400 without a backend detail the same way', () => {
        failWith(new RubricWriteError(400, 'invalid'));

        expect(toast.error).toHaveBeenCalledWith(INVALID_TITLE, INVALID_DETAIL);
      });

      it('keeps the language message for an unsupported language, without the backend text', () => {
        failWith(
          new RubricWriteError(400, 'unsupported', {
            type: 'https://tpi.utn.frc/errors/unsupported-language',
            title: 'unsupported-language',
            detail: 'Language KOTLIN is not supported',
            retryAfter: undefined,
          }),
        );

        const [message, detail] = toast.error.mock.calls[0] as [string, unknown];
        expect(message).not.toBe(INVALID_TITLE);
        expect(detail).toBeUndefined();
        expect(shown()).not.toContain('KOTLIN');
      });

      it('does not show the backend text of a server failure', () => {
        failWith(
          new RubricWriteError(500, 'down', {
            type: undefined,
            title: 'Internal Server Error',
            detail: 'NullPointerException at RubricService.java:88',
            retryAfter: undefined,
          }),
        );

        expect(toast.error).toHaveBeenCalledWith(
          'No se pudo guardar la rúbrica. Revisá los datos y volvé a intentar.',
          undefined,
        );
        expect(shown()).not.toContain('NullPointerException');
      });

      it('uses the generic message for an error that is not from the backend', () => {
        failWith(new Error('network down'));

        expect(toast.error).toHaveBeenCalledWith(
          'No se pudo guardar la rúbrica. Revisá los datos y volvé a intentar.',
          undefined,
        );
        expect(shown()).not.toContain('network down');
      });

      it('marks the problems on the rubric when the backend lists them', () => {
        failWith(
          new RubricWriteError(422, 'invalid', undefined, [
            { field: 'criteria.pending_policy', code: 'RUBRIC_UNKNOWN_VALUE' },
          ]),
        );

        // The problems are marked on the rubric and summarized there: no toast repeats them.
        expect(toast.error).not.toHaveBeenCalled();
        expect(fixture.componentInstance.validation().status).toBe('invalid');
        expect(fixture.componentInstance.saveFailureInline()).toBe(true);
        expect(shown()).not.toContain('RUBRIC_UNKNOWN_VALUE');
      });
    });

    it('reloads the document when publishing worked but reading it again failed', () => {
      edit();
      api.refreshDocument.mockReturnValue(throwError(() => new Error('offline')));

      fixture.componentInstance.saveChanges();

      expect(api.document.reload.mock.calls.length).toBe(1);
      expect(toast.success.mock.calls.length).toBe(1);
    });
  });

  it('discards the edits through the editor', () => {
    render();
    settle();
    editor().changeArea('correctness', 30);
    fixture.detectChanges();
    expect(fixture.componentInstance.isDirty()).toBe(true);

    fixture.componentInstance.discardChanges();
    fixture.detectChanges();

    expect(fixture.componentInstance.isDirty()).toBe(false);
  });

  describe('LLM evaluator of the challenge', () => {
    const evaluatorOf = (evaluator: GradingEvaluator): FakeResource =>
      resource({ challengeId: 'challenge-1', evaluator });

    it('keeps the internal editor and sends no LLM read when the course has AI disabled', () => {
      render(false);

      expect(host().querySelector('.evaluator generic-segmented')).toBeNull();
      expect(host().querySelector('app-rubric-editor')).not.toBeNull();
      expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
      expect(fixture.componentInstance.showLlm()).toBe(false);
    });

    it('offers the evaluator switch when the course has AI enabled', () => {
      evaluatorResource = evaluatorOf('INTERNAL');

      render(true);

      expect(host().querySelector('.rubric-tab > .evaluator generic-segmented')).not.toBeNull();
      expect(host().querySelector('app-rubric-editor')).not.toBeNull();
      expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
    });

    it('swaps the internal editor for the LLM rubric when the evaluator is LLM', () => {
      evaluatorResource = evaluatorOf('LLM');

      render(true);

      expect(host().querySelector('app-llm-grading-rubric-tab')).not.toBeNull();
      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(fixture.componentInstance.showLlm()).toBe(true);
    });

    it('does not switch the evaluator while the editor has unsaved changes', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);
      (
        fixture.debugElement.query(By.directive(RubricEditorComponent))
          .componentInstance as RubricEditorComponent
      ).changeArea('correctness', 30);
      fixture.detectChanges();

      fixture.componentInstance.chooseEvaluator('LLM');
      fixture.detectChanges();

      expect(fixture.componentInstance.costOpen()).toBe(false);
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(host().textContent).toContain('Guardá o descartá los cambios de la rúbrica primero');
      expect(host().querySelector('app-rubric-editor')).not.toBeNull();
    });

    it('asks for confirmation, with the cost notice, before activating LLM', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);

      fixture.componentInstance.chooseEvaluator('LLM');
      fixture.detectChanges();

      expect(fixture.componentInstance.costOpen()).toBe(true);
      expect(llm.selectEvaluator).not.toHaveBeenCalled();
      expect(host().textContent).toContain('consume una inferencia');
    });

    it('never stores the template: without a stored rubric it opens the LLM editor to review it', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);

      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      expect(llm.readRubric).toHaveBeenCalledWith('challenge-1');
      expect(llm.save).not.toHaveBeenCalled();
      expect(llm.selectEvaluator).not.toHaveBeenCalled();
      expect(fixture.componentInstance.preparingLlm()).toBe(true);
      expect(fixture.componentInstance.selection()).toBe('LLM');
      expect(fixture.componentInstance.evaluatorSaving()).toBe(false);
      expect(host().querySelector('app-llm-grading-rubric-tab')).not.toBeNull();
      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(host().textContent).toContain('Revisá la rúbrica LLM antes de activarla');
    });

    const approvalModal = (): LlmPromptApprovalModalComponent =>
      fixture.debugElement.query(By.directive(LlmPromptApprovalModalComponent))
        .componentInstance as LlmPromptApprovalModalComponent;

    it('asks for the prompt approval, and only then activates LLM, once the prepared rubric is saved', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);
      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();
      const llmTab = fixture.debugElement.query(By.directive(LlmGradingRubricTabComponent))
        .componentInstance as LlmGradingRubricTabComponent;

      llmTab.saved.emit(storedLlmRubric);
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(true);
      expect(fixture.componentInstance.approvalIntent()).toBe('activate');
      expect(llm.readPrompt).toHaveBeenCalledWith('challenge-1');
      expect(llm.selectEvaluator).not.toHaveBeenCalled();

      approvalModal().reviewed.set(true);
      approvalModal().approve();
      fixture.detectChanges();

      expect(llm.approvePrompt).toHaveBeenCalledWith('challenge-1', {
        rubricVersionId: 'version-1',
        previewSha256: 'a'.repeat(64),
      });
      expect(llm.selectEvaluator).toHaveBeenCalledWith('challenge-1', 'LLM');
      expect(evaluatorResource.set).toHaveBeenCalledWith({
        challengeId: 'challenge-1',
        evaluator: 'LLM',
      });
      expect(fixture.componentInstance.preparingLlm()).toBe(false);
      expect(fixture.componentInstance.approvalOpen()).toBe(false);
      expect(toast.success).toHaveBeenCalledWith(
        'Evaluador LLM activado para los intentos nuevos.',
      );
    });

    it('asks for the approval, without touching the evaluator, when a rubric is saved on LLM', () => {
      evaluatorResource = evaluatorOf('LLM');
      render(true);

      fixture.componentInstance.llmRubricSaved();
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(true);
      expect(fixture.componentInstance.approvalIntent()).toBe('keep');
      expect(llm.selectEvaluator).not.toHaveBeenCalled();

      fixture.componentInstance.promptApproved();

      expect(llm.selectEvaluator).not.toHaveBeenCalled();
      expect(fixture.componentInstance.approvalPending()).toBe(false);
    });

    it('does not open the pop-up for a prompt that was already approved', () => {
      evaluatorResource = evaluatorOf('LLM');
      llm.readPrompt.mockReturnValue(of({ ...pendingPrompt, approvalStatus: 'APPROVED' }));
      render(true);

      fixture.componentInstance.llmRubricSaved();
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(false);
      expect(fixture.componentInstance.approvalPending()).toBe(false);
      expect(llm.approvePrompt).not.toHaveBeenCalled();
    });

    it('keeps saying that approval is pending after the teacher leaves the pop-up', () => {
      evaluatorResource = evaluatorOf('LLM');
      render(true);
      fixture.componentInstance.llmRubricSaved();
      fixture.detectChanges();

      approvalModal().dismiss();
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(false);
      expect(fixture.componentInstance.approvalPending()).toBe(true);
      expect(host().textContent).toContain('Falta aprobar el prompt');
      expect(host().textContent).toContain('no pueden empezar hasta que apruebes');

      fixture.componentInstance.reviewPrompt();
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(true);
    });

    it('reviews the prompt, then retries, when the evaluator switch asks for the approval', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      llm.readRubric.mockReturnValue(of(storedLlmRubric));
      llm.selectEvaluator.mockReturnValueOnce(
        throwError(
          () =>
            new LlmRubricWriteError(409, 'Approval required', {
              code: PROMPT_APPROVAL_REQUIRED_CODE,
              type: undefined,
              title: undefined,
              detail: undefined,
              retryAfter: undefined,
            }),
        ),
      );
      render(true);

      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalOpen()).toBe(true);
      expect(fixture.componentInstance.approvalIntent()).toBe('activate');
      expect(fixture.componentInstance.preparingLlm()).toBe(true);
      expect(fixture.componentInstance.evaluatorFailure()).toBeNull();
      expect(llm.selectEvaluator).toHaveBeenCalledTimes(1);

      approvalModal().reviewed.set(true);
      approvalModal().approve();

      expect(llm.selectEvaluator).toHaveBeenCalledTimes(2);
      expect(fixture.componentInstance.preparingLlm()).toBe(false);
    });

    it('clears the pending notice when the teacher goes back to INTERNAL', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);
      fixture.componentInstance.confirmLlm();
      fixture.componentInstance.llmRubricSaved();
      fixture.detectChanges();
      approvalModal().dismiss();
      fixture.detectChanges();
      expect(fixture.componentInstance.approvalPending()).toBe(true);

      fixture.componentInstance.chooseEvaluator('INTERNAL');
      fixture.detectChanges();

      expect(fixture.componentInstance.approvalPending()).toBe(false);
      expect(fixture.componentInstance.preparingLlm()).toBe(false);
    });

    it('leaves a preparation without writing anything when INTERNAL is chosen again', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);
      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      fixture.componentInstance.chooseEvaluator('INTERNAL');
      fixture.detectChanges();

      expect(fixture.componentInstance.preparingLlm()).toBe(false);
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(llm.selectEvaluator).not.toHaveBeenCalled();
      expect(host().querySelector('app-rubric-editor')).not.toBeNull();
    });

    it('goes back to the evaluator in force when the activation after the save is refused', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      llm.selectEvaluator.mockReturnValue(
        throwError(() => new LlmRubricWriteError(403, 'AI is not enabled for this course')),
      );
      render(true);
      fixture.componentInstance.confirmLlm();

      fixture.componentInstance.llmRubricSaved();
      fixture.componentInstance.promptApproved();
      fixture.detectChanges();

      expect(fixture.componentInstance.preparingLlm()).toBe(false);
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(host().textContent).toContain('No se pudo cambiar el evaluador');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('keeps INTERNAL and explains the failure when the stored rubric cannot be read', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      llm.readRubric.mockReturnValue(throwError(() => new LlmRubricWriteError(500, 'unavailable')));
      render(true);

      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      expect(llm.selectEvaluator).not.toHaveBeenCalled();
      expect(fixture.componentInstance.preparingLlm()).toBe(false);
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(fixture.componentInstance.evaluatorSaving()).toBe(false);
      expect(host().textContent).toContain('No se pudo cambiar el evaluador');
    });

    it('only writes the evaluator when the challenge already has a stored rubric', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      llm.readRubric.mockReturnValue(of(storedLlmRubric));
      render(true);

      fixture.componentInstance.confirmLlm();

      expect(llm.save).not.toHaveBeenCalled();
      expect(fixture.componentInstance.preparingLlm()).toBe(false);
      expect(llm.selectEvaluator).toHaveBeenCalledTimes(1);
      expect(llm.selectEvaluator).toHaveBeenCalledWith('challenge-1', 'LLM');
    });

    it('shows neither editor while the evaluator is still being read', () => {
      render(true);

      expect(fixture.componentInstance.evaluatorLoading()).toBe(true);
      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
      expect(host().querySelector('.evaluator generic-segmented')).not.toBeNull();
    });

    it('keeps a way to change evaluators when the internal rubric fails to load', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      api.document = resource();
      api.document.error.mockReturnValue(new Error('offline'));

      render(true);

      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(host().querySelector('.evaluator generic-segmented')).not.toBeNull();
      expect(host().querySelector('generic-callout')).not.toBeNull();
    });

    it('shows neither editor while the course has not said whether it has AI', () => {
      fixture = TestBed.createComponent(RubricAuthoringTabComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.componentRef.setInput('aiEnabled', undefined);
      fixture.detectChanges();

      expect(fixture.componentInstance.aiPending()).toBe(true);
      expect(host().querySelector('.evaluator generic-segmented')).toBeNull();
      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
      expect(fixture.componentInstance.canSaveChanges()).toBe(false);
    });

    it('shows no editor and cannot save when the evaluator could not be read', () => {
      evaluatorResource = resource();
      evaluatorResource.error.mockReturnValue(new Error('offline'));

      render(true);

      expect(fixture.componentInstance.evaluatorUnknown()).toBe(true);
      expect(host().querySelector('app-rubric-editor')).toBeNull();
      expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
      expect(host().querySelector('generic-callout')).not.toBeNull();
      expect(host().querySelector('.evaluator generic-segmented')).not.toBeNull();
      expect(fixture.componentInstance.canSaveChanges()).toBe(false);
    });

    it('leaves the confirmation without writing anything', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      render(true);

      fixture.componentInstance.chooseEvaluator('LLM');
      fixture.componentInstance.cancelLlm();

      expect(fixture.componentInstance.costOpen()).toBe(false);
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(llm.readRubric).not.toHaveBeenCalled();
      expect(llm.selectEvaluator).not.toHaveBeenCalled();
    });

    it('switches back to INTERNAL without confirmation', () => {
      evaluatorResource = evaluatorOf('LLM');
      llm.selectEvaluator.mockReturnValue(
        of({ challengeId: 'challenge-1', evaluator: 'INTERNAL' }),
      );
      render(true);

      fixture.componentInstance.chooseEvaluator('INTERNAL');

      expect(fixture.componentInstance.costOpen()).toBe(false);
      expect(llm.selectEvaluator).toHaveBeenCalledTimes(1);
      expect(llm.selectEvaluator).toHaveBeenCalledWith('challenge-1', 'INTERNAL');
      expect(llm.readRubric).not.toHaveBeenCalled();
      expect(llm.save).not.toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalledWith('El desafío vuelve al motor interno.');
    });

    it('explains that LLM needs a saved rubric when the evaluator write is refused', () => {
      evaluatorResource = evaluatorOf('INTERNAL');
      llm.selectEvaluator.mockReturnValue(
        throwError(() => new LlmRubricWriteError(400, 'no rubric')),
      );
      llm.readRubric.mockReturnValue(of(storedLlmRubric));
      render(true);

      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      expect(host().textContent).toContain('necesita una rúbrica guardada');
      expect(fixture.componentInstance.selection()).toBe('INTERNAL');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('ignores a change to the evaluator already selected', () => {
      evaluatorResource = evaluatorOf('LLM');
      render(true);

      fixture.componentInstance.chooseEvaluator('LLM');

      expect(fixture.componentInstance.costOpen()).toBe(false);
      expect(llm.selectEvaluator).not.toHaveBeenCalled();
    });

    it('delegates the header save and discard to the LLM rubric', () => {
      evaluatorResource = evaluatorOf('LLM');
      render(true);
      const llmTab = fixture.debugElement.query(By.directive(LlmGradingRubricTabComponent))
        .componentInstance as LlmGradingRubricTabComponent;
      const save = vi.spyOn(llmTab, 'save');
      const reset = vi.spyOn(llmTab, 'reset');
      vi.spyOn(llmTab, 'canSave').mockReturnValue(true);

      fixture.componentInstance.saveChanges();
      fixture.componentInstance.discardChanges();

      expect(save).toHaveBeenCalledTimes(1);
      expect(reset).toHaveBeenCalledTimes(1);
    });

    it('hands the header options to the LLM rubric and counts its save as saving', () => {
      evaluatorResource = evaluatorOf('LLM');
      render(true);
      const llmTab = fixture.debugElement.query(By.directive(LlmGradingRubricTabComponent))
        .componentInstance as LlmGradingRubricTabComponent;
      const save = vi.spyOn(llmTab, 'save').mockImplementation(() => undefined);
      vi.spyOn(llmTab, 'canSave').mockReturnValue(true);
      const options = { quietSuccess: true, onSettled: vi.fn() };

      fixture.componentInstance.saveChanges(options);

      expect(save).toHaveBeenCalledWith(undefined, options);
      expect(fixture.componentInstance.isSaving()).toBe(false);
      llmTab.saving.set(true);
      expect(fixture.componentInstance.isSaving()).toBe(true);
    });

    describe('evaluator intention from creation flow', () => {
      it('asks for the cost confirmation before anything changes', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(true, 'LLM');

        expect(fixture.componentInstance.costOpen()).toBe(true);
        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.selection()).toBe('INTERNAL');
        expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
        expect(llm.readRubric).not.toHaveBeenCalled();
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });

      it('activates LLM only after the confirmation and once the rubric is saved', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(true, 'LLM');

        fixture.componentInstance.confirmLlm();
        fixture.detectChanges();

        expect(fixture.componentInstance.costOpen()).toBe(false);
        expect(fixture.componentInstance.preparingLlm()).toBe(true);
        expect(fixture.componentInstance.showLlm()).toBe(true);
        expect(llm.selectEvaluator).not.toHaveBeenCalled();

        const llmTab = fixture.debugElement.query(By.directive(LlmGradingRubricTabComponent))
          .componentInstance as LlmGradingRubricTabComponent;
        llmTab.saved.emit(storedLlmRubric);

        expect(fixture.componentInstance.approvalOpen()).toBe(true);
        expect(llm.selectEvaluator).not.toHaveBeenCalled();

        fixture.componentInstance.promptApproved();

        expect(llm.selectEvaluator).toHaveBeenCalledWith('challenge-1', 'LLM');
        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(toast.success).toHaveBeenCalledWith(
          'Evaluador LLM activado para los intentos nuevos.',
        );
      });

      it('keeps the internal evaluator when the teacher cancels, and does not ask again', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(true, 'LLM');

        fixture.componentInstance.cancelLlm();
        fixture.detectChanges();
        fixture.detectChanges();

        expect(fixture.componentInstance.costOpen()).toBe(false);
        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.selection()).toBe('INTERNAL');
        expect(host().querySelector('app-rubric-editor')).not.toBeNull();
        expect(llm.readRubric).not.toHaveBeenCalled();
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });

      it('waits for the evaluator in force before asking', () => {
        const loaded = signal<unknown>(undefined);
        evaluatorResource = {
          ...resource(),
          hasValue: vi.fn(() => loaded() !== undefined),
          value: vi.fn(() => loaded()),
        };
        render(true, 'LLM');
        expect(fixture.componentInstance.costOpen()).toBe(false);

        loaded.set({ challengeId: 'challenge-1', evaluator: 'INTERNAL' });
        fixture.detectChanges();
        expect(fixture.componentInstance.costOpen()).toBe(true);
      });

      it('does not ask when the evaluator in force cannot be read', () => {
        evaluatorResource = { ...resource(), error: vi.fn(() => new Error('down')) };
        render(true, 'LLM');

        expect(fixture.componentInstance.costOpen()).toBe(false);
        expect(fixture.componentInstance.preparingLlm()).toBe(false);
      });

      it('ignores the LLM intention when the course does not have AI enabled', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(false, 'LLM');

        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.showLlm()).toBe(false);
        expect(host().querySelector('.evaluator generic-segmented')).toBeNull();
        expect(host().querySelector('app-rubric-editor')).not.toBeNull();
        expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });

      it('ignores the LLM intention while AI permission is undefined and stays off if denied', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(undefined, 'LLM');

        expect(fixture.componentInstance.aiPending()).toBe(true);
        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(host().querySelector('app-rubric-editor')).toBeNull();
        expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();

        fixture.componentRef.setInput('aiEnabled', false);
        fixture.detectChanges();

        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.showLlm()).toBe(false);
        expect(host().querySelector('app-rubric-editor')).not.toBeNull();
        expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });

      it('does not change default behavior when no intention is given', () => {
        evaluatorResource = evaluatorOf('INTERNAL');
        render(true, undefined);

        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.selection()).toBe('INTERNAL');
        expect(fixture.componentInstance.showLlm()).toBe(false);
        expect(host().querySelector('app-rubric-editor')).not.toBeNull();
        expect(host().querySelector('app-llm-grading-rubric-tab')).toBeNull();
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });

      it('does not enter preparation if the challenge already has LLM evaluator', () => {
        evaluatorResource = evaluatorOf('LLM');
        render(true, 'LLM');

        expect(fixture.componentInstance.preparingLlm()).toBe(false);
        expect(fixture.componentInstance.costOpen()).toBe(false);
        expect(fixture.componentInstance.evaluator()).toBe('LLM');
        expect(fixture.componentInstance.selection()).toBe('LLM');
        expect(fixture.componentInstance.showLlm()).toBe(true);
        expect(llm.selectEvaluator).not.toHaveBeenCalled();
      });
    });
  });
  describe('mandatory conditions', () => {
    const panel = (): MandatoryConditionsPanelComponent | null =>
      (
        fixture.debugElement.query(By.directive(MandatoryConditionsPanelComponent)) as {
          componentInstance: MandatoryConditionsPanelComponent;
        } | null
      )?.componentInstance ?? null;

    const withType = (type: string | undefined): void => {
      render();
      fixture.componentRef.setInput('challengeType', type);
      fixture.detectChanges();
    };

    it('shows the panel for bug fixing and keeps every control of the rubric', () => {
      withType('BUG_FIXING');

      expect(panel()?.kind()).toBe('BUG_FIXING');
      expect(host().querySelector('app-rubric-editor')).not.toBeNull();
    });

    it('shows the panel for refactoring', () => {
      withType('REFACTORING');

      expect(panel()?.kind()).toBe('REFACTORING');
    });

    it('shows no panel for any other type, nor when the type is unknown', () => {
      for (const type of ['ALGORITHMS_WITH_AUTOMATIC_TESTS', 'SQL', 'refactoring', undefined]) {
        withType(type);
        expect(panel()).toBeNull();
        expect(host().querySelector('app-mandatory-conditions-panel')).toBeNull();
      }
    });

    it('places the panel above the rubric editor', () => {
      withType('BUG_FIXING');

      const panelNode = host().querySelector('app-mandatory-conditions-panel');
      const editorNode = host().querySelector('app-rubric-editor');
      expect(panelNode).not.toBeNull();
      expect(editorNode).not.toBeNull();
      expect(
        panelNode!.compareDocumentPosition(editorNode!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('forwards the reference run and the thresholds the page reports', () => {
      withType('REFACTORING');
      fixture.componentRef.setInput('referenceRun', 'stale');
      fixture.componentRef.setInput('minComplexityImprovementPct', 10);
      fixture.componentRef.setInput('maxStyleRegressionPct', 0);
      fixture.detectChanges();

      expect(panel()?.referenceRun()).toBe('stale');
      expect(panel()?.minComplexityImprovementPct()).toBe(10);
      expect(panel()?.maxStyleRegressionPct()).toBe(0);
    });

    it('asks the page to open the policy editor', () => {
      let opened = 0;
      withType('REFACTORING');
      fixture.componentInstance.editPolicy.subscribe(() => (opened += 1));

      host().querySelector<HTMLButtonElement>('app-mandatory-conditions-panel button')!.click();

      expect(opened).toBe(1);
    });
  });

  describe('evaluation plan layout', () => {
    it('keeps the evaluator switch above the editor, outside its sidebar', () => {
      evaluatorResource = resource({ challengeId: 'challenge-1', evaluator: 'INTERNAL' });

      render(true);

      expect(host().querySelector('.rubric-tab > .evaluator generic-segmented')).not.toBeNull();
      expect(host().querySelector('app-rubric-editor .evaluator-nav')).toBeNull();
      expect(host().querySelectorAll('.evaluator').length).toBe(1);
    });

    it('keeps the same evaluator switch when the editor swaps to LLM', () => {
      evaluatorResource = resource({ challengeId: 'challenge-1', evaluator: 'INTERNAL' });
      llm.rubric = vi.fn(() => resource(storedLlmRubric));
      render(true);
      const before = host().querySelector('.evaluator generic-segmented');

      evaluatorResource.value.mockReturnValue({ challengeId: 'challenge-1', evaluator: 'LLM' });
      fixture.componentInstance.selection.set('LLM');
      fixture.componentInstance.chooseEvaluator('LLM');
      fixture.componentInstance.confirmLlm();
      fixture.detectChanges();

      expect(host().querySelector('app-llm-grading-rubric-tab')).not.toBeNull();
      expect(host().querySelectorAll('.evaluator').length).toBe(1);
      expect(host().querySelector('.evaluator generic-segmented')).toBe(before);
    });

    it('keeps the evaluator switch above the LLM rubric too', () => {
      evaluatorResource = resource({ challengeId: 'challenge-1', evaluator: 'LLM' });
      llm.rubric = vi.fn(() => resource(storedLlmRubric));

      render(true);

      expect(host().querySelectorAll('.evaluator').length).toBe(1);
      expect(host().querySelector('.rubric-tab > .evaluator generic-segmented')).not.toBeNull();
    });

    it('switching the selected item keeps pendingChanges', () => {
      render();
      editor().changeArea('performance', 100);
      fixture.detectChanges();
      const pending = fixture.componentInstance.pendingChanges();

      host().querySelectorAll<HTMLElement>('app-plan-nav .row')[3].click();
      fixture.detectChanges();

      expect(pending).toBe(1);
      expect(fixture.componentInstance.pendingChanges()).toBe(pending);
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('LLM mode lists criteria and the instructions row', () => {
      evaluatorResource = resource({ challengeId: 'challenge-1', evaluator: 'LLM' });
      llm.rubric = vi.fn(() => resource(storedLlmRubric));

      render(true);

      const rows = host().querySelectorAll('app-llm-grading-rubric-tab app-plan-nav .row');
      expect(rows.length).toBe(storedLlmRubric.criteria.length + 1);
      expect(rows[rows.length - 1].textContent).toContain('Instrucciones para la IA');
    });
  });
});

describe('RubricAuthoringTabComponent with the grading plan flag on', () => {
  const plan = {
    candidate: null,
    active: null,
    pendingPromptItemIds: [] as string[],
  };
  const resource = (value: unknown): object => ({
    hasValue: () => value !== undefined,
    value: () => value,
    error: () => undefined,
    reload: vi.fn(),
    set: vi.fn(),
  });
  const legacy = {
    select: vi.fn((_id?: string) => undefined),
    document: resource(undefined),
    catalog: resource(undefined),
    current: resource(undefined),
  };
  const llm = { evaluator: vi.fn((_id?: () => unknown) => resource(undefined)) };
  const planApi = {
    state: vi.fn(() => resource(plan)),
    catalog: vi.fn(() => resource(undefined)),
    presets: vi.fn(() => resource(undefined)),
    save: vi.fn(() => of(plan)),
  };
  let fixture: ComponentFixture<RubricAuthoringTabComponent>;

  beforeEach(() => {
    legacy.select.mockClear();
    llm.evaluator.mockClear();
    TestBed.configureTestingModule({
      providers: [
        { provide: GRADING_PLAN_ENABLED, useValue: true },
        { provide: RubricAuthoringService, useValue: legacy },
        { provide: LlmGradingRubricService, useValue: llm },
        {
          provide: FunctionModelsService,
          useValue: { personalKeysResource: () => fakeResource([]) },
        },
        { provide: GradingPlanService, useValue: planApi },
        { provide: GradingPlanTemplatesService, useValue: { list: () => resource([]) } },
        { provide: ToastService, useValue: { success: vi.fn(), warning: vi.fn(), error: vi.fn() } },
        provideSpanishI18n(),
        provideFakeLanguageCatalog(),
      ],
    });
    fixture = TestBed.createComponent(RubricAuthoringTabComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('aiEnabled', true);
    fixture.detectChanges();
  });

  it('edits the plan, with no evaluator switch and no legacy request', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-grading-plan-tab')).not.toBeNull();
    expect(host.querySelector('.evaluator')).toBeNull();
    expect(host.querySelector('app-rubric-editor')).toBeNull();
    expect(legacy.select.mock.calls.every(([id]) => id === undefined)).toBe(true);
    const evaluatorIds = llm.evaluator.mock.calls as unknown as (() => unknown)[][];
    expect(evaluatorIds.every(([id]) => id() === undefined)).toBe(true);
  });

  it('passes the challenge type to the grading plan', () => {
    fixture.componentRef.setInput('challengeType', 'REFACTORING');
    fixture.detectChanges();

    const planTab = fixture.debugElement.query(By.directive(GradingPlanTabComponent))
      .componentInstance as GradingPlanTabComponent;

    expect(planTab.challengeType()).toBe('REFACTORING');
  });

  it('shows the mandatory conditions above the plan for the two types that have them', () => {
    const panelOf = (): MandatoryConditionsPanelComponent | undefined =>
      fixture.debugElement.query(By.directive(MandatoryConditionsPanelComponent))
        ?.componentInstance as MandatoryConditionsPanelComponent | undefined;

    for (const type of ['BUG_FIXING', 'REFACTORING'] as const) {
      fixture.componentRef.setInput('challengeType', type);
      fixture.detectChanges();
      expect(panelOf()?.kind()).toBe(type);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-grading-plan-tab'),
      ).not.toBeNull();
    }

    fixture.componentRef.setInput('challengeType', 'SQL');
    fixture.detectChanges();
    expect(panelOf()).toBeUndefined();
  });

  it('keeps the public API the page header uses, answered by the plan', () => {
    const tab = fixture.componentInstance;
    // An untouched starting plan is not a change: nothing to save and no exit guard.
    expect(tab.pendingChanges()).toBe(0);
    expect(tab.isDirty()).toBe(false);
    expect(tab.isSaving()).toBe(false);
    expect(tab.canSaveChanges()).toBe(false);
    // The header save of another tab's edits must not write the untouched starting plan.
    planApi.save.mockClear();
    tab.saveChanges();
    expect(planApi.save).not.toHaveBeenCalled();
  });
});
