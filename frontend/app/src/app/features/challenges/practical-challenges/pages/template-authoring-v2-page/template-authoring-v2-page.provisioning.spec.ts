import { signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';

import { BehaviorSubject, NEVER, Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import { tooltipOf } from '../../../../../testing/tooltip.testing';

import {
  AUTHORING_DRAFT_VERSION,
  readAuthoringDraft,
  writeAuthoringDraft,
} from '../../data-access/authoring-draft.store';
import {
  ChallengeProvisioningHint,
  ChallengeProvisioningStatus,
  ChallengeProvisioningStatusResponse,
  TemplateSource,
} from '../../data-access/challenge-authoring.models';
import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
} from '../../data-access/challenge-authoring.service';
import {
  TemplateBaselineRead,
  TemplateRefExpectation,
} from '../../data-access/challenge-authoring.models';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { PracticalAuthoringService } from '../../data-access/practical-authoring.service';
import { PracticalAuthoringPoller } from '../../data-access/practical-authoring.poller';
import { ChallengeProvisioningPoller } from '../../data-access/challenge-provisioning.poller';
import { ExecutionTargetStore } from '../../auto-grading/data-access/execution-target/execution-target.store';
import { RubricAuthoringService } from '../../data-access/rubric-authoring.service';
import { DRAFT_STORAGE, MemoryDraftStorage } from '../../data-access/workspace-draft.store';
import { ChallengeVariantsService } from '../../data-access/challenge-variants.service';
import { challengeVariantsStub } from '../../data-access/challenge-variants.testing';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { ComponentAddDialogComponent } from '../../ui/component-add-dialog/component-add-dialog.component';
import { TemplateAuthoringV2PageComponent } from './template-authoring-v2-page.component';

describe('TemplateAuthoringV2PageComponent provisioning', () => {
  const MAIN = 'src/main/java/ar/edu/utn/Main.java';
  const UTIL = 'src/main/java/ar/edu/utn/Util.java';
  const resource = (): {
    isLoading: () => boolean;
    error: () => unknown;
    hasValue: () => boolean;
    value: () => unknown;
    reload: ReturnType<typeof vi.fn>;
  } => ({
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
    hasValue: (): boolean => false,
    value: (): unknown => undefined,
    reload: vi.fn(),
  });
  const reply = (
    status: ChallengeProvisioningStatus,
    extra: Partial<ChallengeProvisioningStatusResponse> = {},
  ): ChallengeProvisioningStatusResponse => ({
    challengeId: 'challenge-1',
    status,
    retryable: true,
    errorCode: null,
    baselineMatches: null,
    updatedAt: '2026-10-17T10:00:00Z',
    ...extra,
  });
  const detail = {
    id: 'challenge-1',
    title: 'Suma',
    statement: '',
    difficulty: 'BASIC',
    type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    language: 'JAVA',
    repositoryUrl: '',
    versionCommitSha: '',
  };
  const snapshot: WorkspaceFileDto[] = [
    { path: MAIN, content: 'class Main {}' },
    { path: UTIL, content: 'class Util {}' },
  ];

  const api = {
    saveRetrying: signal(false),
    challenge: resource(),
    templateFiles: resource(),
    contentStatus: resource(),
    bugFixBaseline: resource(),
    bugFixPreview: resource(),
    refactoringBaseline: resource(),
    refactoringPreview: resource(),
    hasRefactoringPreview: (): boolean => false,
    clearRefactoringPreview: vi.fn(),
    retryStoredRefactoringBaseline: vi.fn(),
    rerunRefactoringBaseline: vi.fn(),
    select: vi.fn(),
    reload: vi.fn(),
    templateSource: (): TemplateSource => 'REPOSITORY',
    provisioningHint: (): ChallengeProvisioningHint | undefined => undefined,
    provisioningStatus: vi.fn(),
    retryProvisioning: vi.fn(),
    readTemplateBaseline: vi.fn(),
    adoptBaselineRefs: vi.fn(),
    templateResourceRefs: vi.fn((): TemplateRefExpectation[] => []),
    holdsRepositoryRefs: vi.fn((): boolean => true),
    syncTemplate: vi.fn(),
  };
  /** A template read: the files and the refs they were served at. */
  const readOf = (
    files: readonly WorkspaceFileDto[],
    mainSha: string | null = 'main-sha-1',
  ): Observable<TemplateBaselineRead> =>
    of({
      files: [...files],
      refs: [
        { ref: 'refs/heads/main', sha: mainSha },
        { ref: 'refs/heads/tests', sha: null },
      ],
    });
  const rubricApi = { profiles: resource(), rubric: resource(), select: vi.fn(), reload: vi.fn() };
  const toast = { info: vi.fn(), error: vi.fn() };
  // A settled 204 (`null`) is the discovery answer: no actionable pending proposal.
  const pendingProposal = {
    ...resource(),
    hasValue: (): boolean => true,
    value: (): unknown => null,
  };
  const copilotApi = {
    proposal: resource(),
    pendingProposal,
    operation: resource(),
    snapshot: resource(),
    selectProposal: vi.fn(),
    clearProposal: vi.fn(),
    reloadProposal: vi.fn(),
    selectPendingProposal: vi.fn(),
    clearPendingProposal: vi.fn(),
    reloadPendingProposal: vi.fn(),
    selectOperation: vi.fn(),
    clearOperation: vi.fn(),
    reloadOperation: vi.fn(),
    selectSnapshot: vi.fn(),
    clearSnapshot: vi.fn(),
    reloadSnapshot: vi.fn(),
    createOperation: vi.fn(),
    decideProposal: vi.fn(),
  };
  const copilotPoller = {
    operation: signal(undefined),
    polling: signal(false),
    lastError: signal(undefined),
    proposalId: signal(undefined),
    observe: vi.fn(),
    stop: vi.fn(),
  };
  let fixture: ComponentFixture<TemplateAuthoringV2PageComponent>;
  let storage: MemoryDraftStorage;
  let originalScrollIntoView: PropertyDescriptor | undefined;
  let originalMatchMedia: PropertyDescriptor | undefined;

  /** Puts a global back exactly as it was so later specs in the same worker see the real one. */
  function restoreProperty(target: object, key: string, original?: PropertyDescriptor): void {
    if (original) {
      Object.defineProperty(target, key, original);
    } else {
      Reflect.deleteProperty(target, key);
    }
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const banner = (): HTMLElement | null => host().querySelector('#provisioning-banner');
  const saveButton = (): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>('.challenge-actions .save-button')!;
  const saveControl = (): HTMLButtonElement => saveButton();
  const saveDisabled = (): boolean =>
    saveControl().disabled || saveControl().getAttribute('aria-disabled') === 'true';

  const render = (options: {
    files?: WorkspaceFileDto[];
    source?: TemplateSource;
    status?: ChallengeProvisioningStatus | null;
    errorCode?: string;
    hint?: ChallengeProvisioningHint;
    hasDetail?: boolean;
    type?: string;
    language?: string;
  }): void => {
    api.challenge.hasValue = (): boolean => options.hasDetail ?? true;
    api.challenge.value = (): unknown => ({
      ...detail,
      type: options.type ?? detail.type,
      language: options.language ?? detail.language,
      ...(options.status
        ? { provisioningStatus: options.status, provisioningErrorCode: options.errorCode ?? null }
        : {}),
    });
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => options.files ?? snapshot;
    api.templateSource = (): TemplateSource => options.source ?? 'REPOSITORY';
    api.provisioningHint = (): ChallengeProvisioningHint | undefined => options.hint;
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
  };

  const saveWithPrompt = (message = 'test: commit message'): void => {
    fixture.componentInstance.saveHeader();
    fixture.detectChanges();
    fixture.componentInstance.commitMessage.set(message);
    fixture.componentInstance.confirmSave();
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    toast.info.mockClear();
    toast.error.mockClear();
    api.challenge = resource();
    api.templateFiles = resource();
    api.contentStatus = resource();
    api.templateSource = (): TemplateSource => 'REPOSITORY';
    api.provisioningStatus.mockReset();
    api.retryProvisioning.mockReset();
    api.readTemplateBaseline.mockReset();
    api.readTemplateBaseline.mockReturnValue(NEVER);
    api.adoptBaselineRefs.mockReset();
    api.templateResourceRefs.mockReset();
    api.templateResourceRefs.mockReturnValue([]);
    api.holdsRepositoryRefs.mockReset();
    api.holdsRepositoryRefs.mockReturnValue(true);
    api.syncTemplate.mockReset();
    storage = new MemoryDraftStorage();
    originalScrollIntoView = Object.getOwnPropertyDescriptor(
      HTMLElement.prototype,
      'scrollIntoView',
    );
    originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      writable: true,
      value: vi.fn(),
    });
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: vi.fn(() => ({
        matches: false,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
      })),
    });
    TestBed.overrideComponent(TemplateAuthoringV2PageComponent, {
      set: {
        providers: [
          ChallengeProvisioningPoller,
          { provide: PracticalAuthoringPoller, useValue: copilotPoller },
          ExecutionTargetStore,
        ],
      },
    });
    // jsdom cannot run Monaco; the empty template keeps the component inputs available
    // without creating an editor that installs a window-level clipboard listener.
    TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
    TestBed.configureTestingModule({
      imports: [TemplateAuthoringV2PageComponent],
      providers: [
        { provide: ToastService, useValue: toast },
        { provide: ChallengeAuthoringService, useValue: api },
        { provide: ChallengeVariantsService, useValue: challengeVariantsStub() },
        { provide: PracticalAuthoringService, useValue: copilotApi },
        { provide: RubricAuthoringService, useValue: rubricApi },
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: DRAFT_STORAGE, useValue: storage },
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: convertToParamMap({}) },
            queryParamMap: new BehaviorSubject(convertToParamMap({})).asObservable(),
          },
        },
      ],
    });
  });

  afterEach(() => {
    restoreProperty(HTMLElement.prototype, 'scrollIntoView', originalScrollIntoView);
    restoreProperty(window, 'matchMedia', originalMatchMedia);
    vi.useRealTimers();
  });

  it('hands a legacy SQL editor link to setup once without starting Git polling', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    render({ type: 'SQL_QUERY', language: 'SQL', status: 'PROVISIONING', files: [] });
    vi.advanceTimersByTime(10000);
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/setup', 'challenge-1'], {
      replaceUrl: true,
    });
    expect(api.provisioningStatus).not.toHaveBeenCalled();
  });
  it('tolerates a backend that reports no provisioning fields: no banner, no polling, save enabled', () => {
    render({});
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();
    vi.advanceTimersByTime(30_000);

    expect(banner()).toBeNull();
    expect(api.provisioningStatus).not.toHaveBeenCalled();
    expect(saveDisabled()).toBe(false);
  });

  it('blocks saving while the challenge status has not been verified', () => {
    render({ hasDetail: false, source: 'REPOSITORY' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    expect(saveDisabled()).toBe(true);
    expect(host().querySelector('#save-hint')).toBeNull();
    saveControl().focus();
    fixture.detectChanges();
    expect(tooltipOf(saveControl())?.textContent).toContain('verificando');
  });

  it('shows the banner and gates Save while PROVISIONING, keeping the draft local', () => {
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    expect(banner()?.textContent).toContain('Creando el repositorio en GitHub…');
    // The blocked Save stays keyboard reachable and explains itself in a tooltip on focus.
    expect(saveControl().disabled).toBe(false);
    expect(saveControl().getAttribute('aria-disabled')).toBe('true');
    expect(saveControl().hasAttribute('aria-describedby')).toBe(false);
    expect(host().querySelector('#save-hint')).toBeNull();
    saveControl().focus();
    fixture.detectChanges();
    const tooltip = tooltipOf(saveControl());
    expect(tooltip).not.toBeNull();
    expect(tooltip?.textContent).toContain('cuando termine de crearse');
    expect(saveControl().getAttribute('aria-describedby')).toBe(tooltip!.id);
    expect(document.activeElement).toBe(saveControl());
    expect(saveButton().hasAttribute('title')).toBe(false);
    saveControl().click();
    fixture.componentInstance.save();
    expect(api.syncTemplate).not.toHaveBeenCalled();
    expect(readAuthoringDraft(storage, 'challenge-1')?.files.length).toBe(2);
    expect(readAuthoringDraft(storage, 'challenge-1')?.originalSource).toBe('SNAPSHOT');
  });

  it('uses the challenge detail to show the banner without template headers', () => {
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    render({ status: 'PROVISIONING' });

    expect(banner()).not.toBeNull();
    expect(api.provisioningStatus).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1000);
    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('clears the banner and enables Save when the repository becomes READY with the same content', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: true })));
    api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
    expect(api.readTemplateBaseline).toHaveBeenCalledWith('challenge-1');
    expect(banner()).toBeNull();
    expect(saveDisabled()).toBe(false);
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
    expect(readAuthoringDraft(storage, 'challenge-1')?.originalSource).toBe('REPOSITORY');
  });

  it('unblocks the open component dialog only after the READY repository baseline is verified', () => {
    const baselineRead = new Subject<TemplateBaselineRead>();
    api.provisioningStatus.mockReturnValue(of(reply('READY')));
    api.readTemplateBaseline.mockReturnValue(baselineRead);
    render({ source: 'SNAPSHOT' });
    const page = fixture.componentInstance;
    vi.spyOn(page.componentAdd, 'open').mockImplementation(() => undefined);
    vi.spyOn(page.componentAdd, 'block').mockReturnValue(null);
    page.editContent('class Main { int a; }', MAIN);
    page.openComponentAdd();
    fixture.detectChanges();
    const dialog = fixture.debugElement.query(By.directive(ComponentAddDialogComponent))
      .componentInstance as ComponentAddDialogComponent;

    expect(dialog.open()).toBe(true);
    expect(dialog.unavailableReason()).not.toBeNull();
    vi.advanceTimersByTime(1000);
    fixture.detectChanges();
    expect(page.provisioning.status()).toBe('READY');
    expect(page.verifyingBaseline()).toBe(true);
    expect(dialog.unavailableReason()).not.toBeNull();

    const refs: TemplateRefExpectation[] = [
      { ref: 'refs/heads/main', sha: 'verified-main-sha' },
      { ref: 'refs/heads/tests', sha: null },
    ];
    baselineRead.next({ files: snapshot, refs });
    baselineRead.complete();
    fixture.detectChanges();

    // The original resource still carries SNAPSHOT; only the adopted baseline advanced.
    expect(api.templateSource()).toBe('SNAPSHOT');
    expect(page.componentAddOpen()).toBe(true);
    expect(dialog.unavailableReason()).toBeNull();
    expect(page.draftFiles().find(file => file.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
    expect(api.adoptBaselineRefs).toHaveBeenLastCalledWith(refs);
    expect(api.templateFiles.reload).not.toHaveBeenCalled();
  });

  it('keeps the component dialog blocked after failed verification even without snapshot headers', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY')));
    api.readTemplateBaseline.mockReturnValue(throwError(() => new Error('Repository read failed')));
    render({ status: 'PROVISIONING', source: 'REPOSITORY' });
    const page = fixture.componentInstance;
    vi.spyOn(page.componentAdd, 'open').mockImplementation(() => undefined);
    vi.spyOn(page.componentAdd, 'block').mockReturnValue(null);
    page.openComponentAdd();
    fixture.detectChanges();
    const dialog = fixture.debugElement.query(By.directive(ComponentAddDialogComponent))
      .componentInstance as ComponentAddDialogComponent;

    expect(dialog.unavailableReason()).not.toBeNull();
    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    expect(page.provisioning.status()).toBe('READY');
    expect(page.verifyFailed()).toBe(true);
    expect(dialog.open()).toBe(true);
    expect(dialog.unavailableReason()).not.toBeNull();
  });

  it('unblocks the component dialog when the detail still says PROVISIONING but the poller read READY', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY')));
    api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'verified-main-sha'));
    render({ status: 'PROVISIONING', source: 'REPOSITORY' });
    const page = fixture.componentInstance;
    vi.spyOn(page.componentAdd, 'open').mockImplementation(() => undefined);
    vi.spyOn(page.componentAdd, 'block').mockReturnValue(null);
    page.openComponentAdd();
    fixture.detectChanges();
    const dialog = fixture.debugElement.query(By.directive(ComponentAddDialogComponent))
      .componentInstance as ComponentAddDialogComponent;

    expect(dialog.unavailableReason()).not.toBeNull();
    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    // Nothing reloads the challenge detail when the repository becomes ready, so the only source
    // that leaves PROVISIONING is the poller: it has to unblock the dialog on its own.
    expect(api.challenge.value()).toMatchObject({ provisioningStatus: 'PROVISIONING' });
    expect(page.provisioning.status()).toBe('READY');
    expect(page.verifyingBaseline()).toBe(false);
    expect(page.verifyFailed()).toBe(false);
    expect(dialog.open()).toBe(true);
    expect(dialog.unavailableReason()).toBeNull();
  });

  it('re-applies disjoint local edits on top of a different repository baseline', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
    api.readTemplateBaseline.mockReturnValue(
      readOf([
        { path: MAIN, content: 'class Main {}' },
        { path: UTIL, content: 'class Util { /* from repo */ }' },
      ]),
    );
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    const draft = fixture.componentInstance.draftFiles();
    expect(draft.find(f => f.path === MAIN)?.content).toBe('class Main { int a; }');
    expect(draft.find(f => f.path === UTIL)?.content).toBe('class Util { /* from repo */ }');
    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    expect(fixture.componentInstance.pendingChanges()).toBe(1);
    expect(saveDisabled()).toBe(false);
    // The re-applied case no longer renders a callout; only the screen-reader status reports it.
    expect(host().querySelector('#baseline-notice')).toBeNull();
    expect(host().querySelector('.provisioning-banners')?.textContent ?? '').not.toContain(
      'El repositorio tenía cambios respecto de la plantilla inicial',
    );
    expect(host().querySelector('.sr-status')?.textContent).toContain(
      'El repositorio tenía cambios respecto de la plantilla inicial',
    );
  });

  it('keeps the draft and lists the files when the repository changed the same path', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
    api.readTemplateBaseline.mockReturnValue(
      readOf([
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ]),
    );
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
    expect(host().textContent).toContain('Revisá estos archivos');
    expect(host().querySelector('.conflict-files')?.textContent).toContain(MAIN);

    fixture.componentInstance.useRepositoryVersions();
    fixture.detectChanges();
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { /* repo */ }',
    );
    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
  });

  it('blocks Save and offers a retry when the repository content cannot be verified', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY')));
    api.readTemplateBaseline.mockReturnValueOnce(throwError(() => ({ status: 503 })));
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();

    expect(host().textContent).toContain('No pudimos verificar el repositorio');
    expect(saveDisabled()).toBe(true);
    api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
    fixture.componentInstance.verifyBaseline();
    fixture.detectChanges();
    expect(saveDisabled()).toBe(false);
  });

  it('shows FAILED with the error code and retries without touching the draft', () => {
    api.retryProvisioning.mockReturnValue(of(reply('PROVISIONING')));
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    render({ source: 'SNAPSHOT', status: 'FAILED', errorCode: 'GITHUB_RATE_LIMIT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    expect(banner()?.textContent).toContain('GITHUB_RATE_LIMIT');
    expect(saveDisabled()).toBe(true);
    host().querySelector<HTMLButtonElement>('#provisioning-banner button')?.click();
    fixture.detectChanges();

    expect(api.retryProvisioning).toHaveBeenCalledWith('challenge-1');
    expect(banner()?.textContent).toContain('Creando el repositorio en GitHub…');
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
  });

  it('treats a 409 challenge-provisioning on save as the provisioning state, not an error', () => {
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    api.syncTemplate.mockReturnValue(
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
    render({});
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    saveWithPrompt();
    fixture.detectChanges();

    expect(banner()?.textContent).toContain('Creando el repositorio en GitHub…');
    expect(fixture.componentInstance.saveError()).toBe('');
    expect(host().textContent).not.toContain('No se pudieron guardar');
    expect(saveDisabled()).toBe(true);
    vi.advanceTimersByTime(2999);
    expect(api.provisioningStatus).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  describe('code editor while the repository is not ready', () => {
    const editorWait = (): HTMLElement | null =>
      host().querySelector('[data-testid="editor-repository-wait"]');
    const monaco = (): HTMLElement | null => host().querySelector('app-monaco-editor');
    const explorerShown = (): boolean =>
      host().querySelector<HTMLElement>('#authoring-explorer')?.style.display !== 'none';
    const expandExplorer = (): HTMLElement | null =>
      host().querySelector('app-authoring-open-files button.explorer-toggle');

    it('shows a repository loading notice instead of Monaco and the explorer', () => {
      api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
      render({ source: 'SNAPSHOT' });

      expect(monaco()).toBeNull();
      expect(editorWait()?.textContent).toContain('Cargando repositorio');
      // Busy for assistive technology, and its heading follows the page h1 (the explorer h2 is hidden).
      expect(editorWait()?.getAttribute('aria-busy')).toBe('true');
      expect(
        editorWait()?.querySelector('h2, [role="heading"][aria-level="2"]')?.textContent,
      ).toContain('Cargando repositorio');
      // The file explorer waits with the editor, and cannot be opened meanwhile.
      expect(explorerShown()).toBe(false);
      expect(host().querySelector('.editor-layout')?.classList).toContain('explorer-collapsed');
      expect(expandExplorer()).toBeNull();
      // The open files bar and the banner stay on screen.
      expect(host().querySelector('app-authoring-open-files')).not.toBeNull();
      expect(banner()).not.toBeNull();
    });

    it('keeps the explorer collapsed by the professor once the repository is ready', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: true })));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
      render({ source: 'SNAPSHOT' });
      fixture.componentInstance.explorerCollapsed.set(true);
      fixture.detectChanges();
      expect(expandExplorer()).toBeNull();

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(monaco()).not.toBeNull();
      expect(explorerShown()).toBe(false);
      expect(expandExplorer()).not.toBeNull();
    });

    it('waits for the challenge detail status before opening Monaco', () => {
      render({ hasDetail: false });

      expect(monaco()).toBeNull();
      expect(editorWait()?.textContent).toContain('Cargando repositorio');
    });

    it('opens Monaco once the repository is READY and its content was verified', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: true })));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
      render({ source: 'SNAPSHOT' });
      expect(monaco()).toBeNull();

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(editorWait()).toBeNull();
      expect(monaco()).not.toBeNull();
      expect(explorerShown()).toBe(true);
    });

    it('keeps Monaco closed while the READY content is still being compared', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY')));
      render({ source: 'SNAPSHOT' });

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(fixture.componentInstance.verifyingBaseline()).toBe(true);
      expect(monaco()).toBeNull();
      expect(editorWait()?.textContent).toContain('Cargando repositorio');
    });

    it('points to the notice above instead of loading when the repository failed', () => {
      render({ source: 'SNAPSHOT', status: 'FAILED', errorCode: 'GITHUB_RATE_LIMIT' });

      expect(monaco()).toBeNull();
      expect(editorWait()?.textContent).not.toContain('Cargando repositorio');
      expect(editorWait()?.hasAttribute('aria-busy')).toBe(false);
      expect(editorWait()?.querySelector('[role="status"]')?.textContent).toContain(
        'aviso de arriba',
      );
    });

    it('opens Monaco right away for a repository that is already READY', () => {
      render({ status: 'READY' });

      expect(editorWait()).toBeNull();
      expect(monaco()).not.toBeNull();
      expect(explorerShown()).toBe(true);
    });

    it('closes Monaco when a save finds the repository being created', () => {
      api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
      api.syncTemplate.mockReturnValue(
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
      render({});
      expect(monaco()).not.toBeNull();
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      fixture.detectChanges();

      saveWithPrompt();
      fixture.detectChanges();

      expect(monaco()).toBeNull();
      expect(explorerShown()).toBe(false);
      expect(editorWait()?.textContent).toContain('Cargando repositorio');
      expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
        'class Main { int a; }',
      );
    });
  });

  it('stops polling when the page is destroyed', () => {
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    render({ source: 'SNAPSHOT' });

    vi.advanceTimersByTime(1000);
    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
    fixture.destroy();
    vi.advanceTimersByTime(60_000);

    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
  });

  it('restores the local draft after a reload while still PROVISIONING', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-17T10:00:00.000Z',
      files: [
        { path: MAIN, content: 'local edit' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalPaths: snapshot.map(f => f.path),
      originalFiles: snapshot,
      originalSource: 'SNAPSHOT',
    });
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));

    render({ source: 'SNAPSHOT' });

    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'local edit',
    );
    expect(banner()).not.toBeNull();
    expect(toast.info).not.toHaveBeenCalled();
  });

  it('re-bases a snapshot draft instead of discarding it once the repository is served', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-17T10:00:00.000Z',
      files: [
        { path: MAIN, content: 'local edit' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalPaths: snapshot.map(f => f.path),
      originalFiles: snapshot,
      originalSource: 'SNAPSHOT',
    });

    render({
      source: 'REPOSITORY',
      files: [
        { path: MAIN, content: 'class Main {}' },
        { path: UTIL, content: 'class Util { /* repo */ }' },
      ],
    });

    const draft = fixture.componentInstance.draftFiles();
    expect(draft.find(f => f.path === MAIN)?.content).toBe('local edit');
    expect(draft.find(f => f.path === UTIL)?.content).toBe('class Util { /* repo */ }');
    expect(readAuthoringDraft(storage, 'challenge-1')?.originalSource).toBe('REPOSITORY');
  });

  it('starts the banner and polling from the create hint before the challenge detail arrives', () => {
    api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
    // REPOSITORY source: the seeding effect never observes provisioning on its own,
    // so only the create hint can start the banner and the polling here.
    render({
      source: 'REPOSITORY',
      hasDetail: false,
      hint: { challengeId: 'challenge-1', status: 'PROVISIONING', errorCode: null },
    });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);
    fixture.detectChanges();

    expect(api.challenge.hasValue()).toBe(false);
    expect(banner()?.textContent).toContain('Creando el repositorio en GitHub…');
    expect(saveDisabled()).toBe(true);

    vi.advanceTimersByTime(1000);
    expect(api.provisioningStatus).toHaveBeenCalledTimes(1);
    expect(banner()).not.toBeNull();
  });

  it('restores the conflict review from the persisted draft after a reload', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-17T10:00:00.000Z',
      files: [
        { path: MAIN, content: 'class Main { int a; }' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalPaths: snapshot.map(f => f.path),
      originalFiles: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalSource: 'REPOSITORY',
      conflictPaths: [MAIN],
    });

    render({
      files: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
    });

    expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
    expect(host().textContent).toContain('Revisá estos archivos');
    expect(host().querySelector('.conflict-files')?.textContent).toContain(MAIN);
  });

  it('keeps the "keep mine" resolution after a reload', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
    api.readTemplateBaseline.mockReturnValue(
      readOf([
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ]),
    );
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();
    expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);

    fixture.componentInstance.keepConflictingChanges();
    fixture.detectChanges();
    expect(readAuthoringDraft(storage, 'challenge-1')?.conflictPaths).toEqual([]);

    fixture.destroy();
    render({
      files: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
    });

    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
      'class Main { int a; }',
    );
    expect(host().textContent).not.toContain('Revisá estos archivos');
  });

  it('leaves no conflict behind when the draft is discarded before the reload', () => {
    api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
    api.readTemplateBaseline.mockReturnValue(
      readOf([
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ]),
    );
    render({ source: 'SNAPSHOT' });
    fixture.componentInstance.editContent('class Main { int a; }', MAIN);

    vi.advanceTimersByTime(1000);
    fixture.detectChanges();
    expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);

    fixture.componentInstance.cancelChanges();
    fixture.detectChanges();
    // Discarding removes the whole draft, so the stored conflict list goes with it.
    expect(readAuthoringDraft(storage, 'challenge-1')).toBeNull();

    fixture.destroy();
    render({
      files: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
    });

    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    expect(host().textContent).not.toContain('Revisá estos archivos');
  });

  it('drops a persisted conflict when its path was resolved before the reload', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-17T10:00:00.000Z',
      files: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalPaths: snapshot.map(f => f.path),
      originalFiles: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
      originalSource: 'REPOSITORY',
      conflictPaths: [MAIN],
    });

    render({
      files: [
        { path: MAIN, content: 'class Main { /* repo */ }' },
        { path: UTIL, content: 'class Util {}' },
      ],
    });

    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    expect(host().textContent).not.toContain('Revisá estos archivos');
  });

  describe('without the template source header', () => {
    // A proxy can strip X-Template-Source: the detail alone says the repository was not ready.
    const repositoryWithUtilChange: WorkspaceFileDto[] = [
      { path: MAIN, content: 'class Main {}' },
      { path: UTIL, content: 'class Util { /* from repo */ }' },
    ];

    it('verifies the repository after READY and re-bases the edits on a different baseline', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
      api.readTemplateBaseline.mockReturnValue(readOf(repositoryWithUtilChange));
      render({ source: 'REPOSITORY', status: 'PROVISIONING' });
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      fixture.detectChanges();
      expect(saveDisabled()).toBe(true);

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(api.readTemplateBaseline).toHaveBeenCalledWith('challenge-1');
      const draft = fixture.componentInstance.draftFiles();
      expect(draft.find(f => f.path === MAIN)?.content).toBe('class Main { int a; }');
      expect(draft.find(f => f.path === UTIL)?.content).toBe('class Util { /* from repo */ }');
      expect(host().querySelector('#baseline-notice')).toBeNull();
      expect(saveDisabled()).toBe(false);
    });

    it('lists the conflicting files when the repository changed the edited path', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: false })));
      api.readTemplateBaseline.mockReturnValue(
        readOf([
          { path: MAIN, content: 'class Main { /* repo */ }' },
          { path: UTIL, content: 'class Util {}' },
        ]),
      );
      render({ source: 'REPOSITORY', status: 'PROVISIONING' });
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);
      expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
        'class Main { int a; }',
      );
    });

    it('compares the content and keeps the baseline when the repository matches the seed', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: true })));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
      render({ source: 'REPOSITORY', status: 'PROVISIONING' });
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(api.readTemplateBaseline).toHaveBeenCalledTimes(1);
      expect(host().querySelector('#baseline-notice')).toBeNull();
      expect(fixture.componentInstance.conflictPaths()).toEqual([]);
      expect(saveDisabled()).toBe(false);
    });

    it('also verifies when only the create hint reported the repository as not ready', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY')));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
      render({
        source: 'REPOSITORY',
        hasDetail: false,
        hint: { challengeId: 'challenge-1', status: 'PROVISIONING', errorCode: null },
      });

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(api.readTemplateBaseline).toHaveBeenCalledTimes(1);
    });

    it('re-bases edits instead of discarding them when the detail reports PROVISIONING after the files', () => {
      api.provisioningStatus.mockReturnValue(of(reply('PROVISIONING')));
      // The files arrive first, without the header, and the detail answers later.
      const delayedDetail = signal<unknown>(undefined);
      api.challenge.hasValue = (): boolean => delayedDetail() !== undefined;
      api.challenge.value = (): unknown => delayedDetail();
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => snapshot;
      api.templateSource = (): TemplateSource => 'REPOSITORY';
      api.provisioningHint = (): ChallengeProvisioningHint | undefined => undefined;
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      fixture.detectChanges();
      expect(readAuthoringDraft(storage, 'challenge-1')?.originalSource).toBe('REPOSITORY');

      delayedDetail.set({ ...detail, provisioningStatus: 'PROVISIONING' });
      fixture.detectChanges();

      // The stored draft carries the new origin right away, not only after READY.
      const stored = readAuthoringDraft(storage, 'challenge-1');
      expect(stored?.originalSource).toBe('SNAPSHOT');
      expect(stored?.files.find(f => f.path === MAIN)?.content).toBe('class Main { int a; }');

      // The professor closes the tab before READY and comes back to a ready repository whose
      // baseline differs: a fresh page instance with no in-memory state.
      fixture.destroy();
      toast.info.mockClear();
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => detail;
      api.templateFiles.value = (): unknown => repositoryWithUtilChange;
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      const draft = fixture.componentInstance.draftFiles();
      expect(draft.find(f => f.path === MAIN)?.content).toBe('class Main { int a; }');
      expect(draft.find(f => f.path === UTIL)?.content).toBe('class Util { /* from repo */ }');
      const toasts = toast.info.mock.calls.map(call => String(call[0]));
      expect(toasts.some(text => text.includes('Descartamos'))).toBe(false);
      expect(toasts.some(text => text.includes('conservamos tus ediciones'))).toBe(true);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files.find(f => f.path === MAIN)).toEqual({
        path: MAIN,
        content: 'class Main { int a; }',
      });
    });

    it('never reads the repository again for a challenge that was ready when it was read', () => {
      render({ source: 'REPOSITORY' });
      vi.advanceTimersByTime(30_000);

      expect(api.readTemplateBaseline).not.toHaveBeenCalled();
      expect(api.provisioningStatus).not.toHaveBeenCalled();
    });
  });

  describe('failed template read', () => {
    it('shows a server error in its callout with a retry, and no toast repeats it', () => {
      api.templateFiles.error = (): unknown => ({ status: 500 });
      render({});

      expect(host().textContent).toContain('No se pudieron cargar los archivos');
      expect(host().textContent).toContain('Ocurrió un problema temporal');
      expect(toast.error).not.toHaveBeenCalled();
      host().querySelector<HTMLButtonElement>('.state button')?.click();
      expect(api.reload).toHaveBeenCalled();
    });

    it('shows a forbidden read in the callout only, however often the page renders', () => {
      api.templateFiles.error = (): unknown => ({ status: 403 });
      render({});
      fixture.detectChanges();
      fixture.componentInstance.editContent('x', MAIN);
      fixture.detectChanges();

      expect(host().textContent).toContain('No se pudieron cargar los archivos');
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('leaves a missing challenge to the setup redirect: no error toast', () => {
      api.templateFiles.error = (): unknown => ({ status: 404 });
      render({});

      expect(toast.error).not.toHaveBeenCalled();
    });
  });

  describe('accessibility', () => {
    it('announces the repository notices through one polite live region', () => {
      render({ status: 'PROVISIONING' });

      const region = host().querySelector('.provisioning-banners');
      expect(region?.getAttribute('role')).toBe('status');
      expect(region?.getAttribute('aria-live')).toBe('polite');
      // The callouts inside do not announce themselves: the message is heard once.
      expect(banner()?.querySelector('[role="status"], [role="alert"]')).toBeNull();
    });

    it('announces a creation failure that arrives while another tab is open', () => {
      api.provisioningStatus.mockReturnValue(of(reply('FAILED', { errorCode: 'GITHUB_DOWN' })));
      render({ status: 'PROVISIONING' });
      fixture.componentInstance.activeTab.set('preview');
      fixture.detectChanges();
      expect(fixture.componentInstance.activeTab()).toBe('preview');
      expect(
        host()
          .querySelector<HTMLElement>('.provisioning-banners')
          ?.closest<HTMLElement>('.tab-panel')?.hidden,
      ).toBe(true);

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(host().querySelector('.sr-status')?.textContent).toContain(
        'No pudimos crear el repositorio',
      );
    });

    it('announces a missing challenge when provisioning fails while another tab is open', () => {
      api.provisioningStatus.mockReturnValue(throwError(() => ({ status: 404 })));
      render({ status: 'PROVISIONING' });
      fixture.componentInstance.activeTab.set('preview');
      fixture.detectChanges();

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(host().querySelector('.sr-status')?.textContent).toContain('El desafío ya no existe');
    });

    it('announces denied access when provisioning fails while another tab is open', () => {
      api.provisioningStatus.mockReturnValue(throwError(() => ({ status: 403 })));
      render({ status: 'PROVISIONING' });
      fixture.componentInstance.activeTab.set('preview');
      fixture.detectChanges();

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(host().querySelector('.sr-status')?.textContent).toContain(
        'No tenés permisos sobre este desafío',
      );
    });

    it('keeps focus in the status region when a retry is accepted', () => {
      api.retryProvisioning.mockReturnValue(of(reply('PROVISIONING')));
      render({ status: 'FAILED', errorCode: 'GITHUB_DOWN' });
      const retry = host().querySelector<HTMLButtonElement>('#provisioning-banner button')!;
      retry.focus();
      expect(document.activeElement).toBe(retry);

      retry.click();
      fixture.detectChanges();

      const region = host().querySelector<HTMLElement>('.provisioning-banners');
      expect(region).not.toBeNull();
      expect(document.activeElement).toBe(region);
    });

    it('returns focus to the retry button when the retry request fails', () => {
      api.retryProvisioning.mockReturnValue(throwError(() => ({ status: 500 })));
      render({ status: 'FAILED', errorCode: 'GITHUB_DOWN' });
      const retry = host().querySelector<HTMLButtonElement>('#provisioning-banner button')!;
      retry.focus();

      retry.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.provisioning.retryFailed()).toBe(true);
      expect(document.activeElement).toBe(
        host().querySelector<HTMLButtonElement>('#provisioning-banner button'),
      );
    });

    it('keeps the blocked Save reason available on focus even before there is something to save', () => {
      render({ status: 'PROVISIONING' });

      expect(host().querySelector('.challenge-actions #save-hint')).toBeNull();
      expect(saveControl().getAttribute('aria-disabled')).toBe('true');
      saveControl().focus();
      fixture.detectChanges();
      let tooltip = tooltipOf(saveControl());
      expect(tooltip).not.toBeNull();
      expect(tooltip?.textContent).toContain('cuando termine de crearse');
      expect(saveControl().getAttribute('aria-describedby')).toBe(tooltip!.id);

      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      fixture.detectChanges();

      tooltip = tooltipOf(saveControl());
      expect(tooltip).not.toBeNull();
      expect(tooltip?.textContent).toContain('cuando termine de crearse');
      expect(saveControl().getAttribute('aria-describedby')).toBe(tooltip!.id);
    });

    it('keeps the failed creation reason available on focus while there is nothing to save', () => {
      render({ status: 'FAILED', errorCode: 'GITHUB_DOWN' });

      expect(host().querySelector('.challenge-actions #save-hint')).toBeNull();
      expect(saveControl().getAttribute('aria-disabled')).toBe('true');
      saveControl().focus();
      fixture.detectChanges();
      const tooltip = tooltipOf(saveControl());
      expect(tooltip).not.toBeNull();
      expect(tooltip?.textContent).toContain('Reintentá la creación del repositorio');
      expect(saveControl().getAttribute('aria-describedby')).toBe(tooltip!.id);
      expect(document.activeElement).toBe(saveControl());
      expect(saveDisabled()).toBe(true);
    });

    it('moves focus to the retry button when the creation fails', () => {
      api.provisioningStatus.mockReturnValue(of(reply('FAILED', { errorCode: 'GITHUB_DOWN' })));
      render({ status: 'PROVISIONING' });

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      const retry = host().querySelector<HTMLButtonElement>('#provisioning-banner button');
      expect(retry).not.toBeNull();
      expect(document.activeElement).toBe(retry);
    });

    it('does not move focus when the page opens already FAILED', () => {
      render({ status: 'FAILED', errorCode: 'GITHUB_DOWN' });
      fixture.detectChanges();

      expect(host().contains(document.activeElement)).toBe(false);
    });

    it('does not steal focus when the repository becomes READY', () => {
      api.provisioningStatus.mockReturnValue(of(reply('READY')));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot));
      render({ status: 'PROVISIONING' });
      const outside = document.createElement('button');
      document.body.append(outside);
      outside.focus();

      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      expect(document.activeElement).toBe(outside);
      outside.remove();
    });
  });

  describe('expected refs of the editor baseline', () => {
    interface SentSync {
      files: readonly WorkspaceFileDto[];
      refs: readonly TemplateRefExpectation[] | undefined;
    }
    const refsAt = (mainSha: string | null): TemplateRefExpectation[] => [
      { ref: 'refs/heads/main', sha: mainSha },
      { ref: 'refs/heads/tests', sha: null },
    ];
    let adopted: readonly TemplateRefExpectation[] | undefined;
    let sent: SentSync[];
    const mainShaOf = (index: number): string | null | undefined =>
      sent[index].refs?.find(ref => ref.ref === 'refs/heads/main')?.sha;

    beforeEach(() => {
      adopted = undefined;
      sent = [];
      // The same contract as the real service: a save carries the refs adopted with the baseline.
      api.adoptBaselineRefs.mockImplementation((refs: readonly TemplateRefExpectation[]) => {
        adopted = refs;
      });
      api.holdsRepositoryRefs.mockImplementation(
        () => !!adopted?.some(ref => ref.ref === 'refs/heads/main' && ref.sha),
      );
      api.syncTemplate.mockImplementation((files: readonly WorkspaceFileDto[]) => {
        sent.push({ files, refs: adopted });
        return of({ commitSha: 'sha-1', branch: 'main', timestamp: '' });
      });
    });

    /** Makes the next syncs fail with the given errors, recording what they carried. */
    const failSyncs = (...errors: unknown[]): void => {
      api.syncTemplate.mockImplementation((files: readonly WorkspaceFileDto[]) => {
        sent.push({ files, refs: adopted });
        const error = errors.shift();
        return error
          ? throwError(() => error)
          : of({ commitSha: 'sha-1', branch: 'main', timestamp: '' });
      });
    };
    const saveConfirmed = (): void => {
      fixture.componentInstance.save();
      fixture.componentInstance.commitMessage.set('fix: save template');
      fixture.componentInstance.confirmSave();
    };
    const staleRefs = (): ChallengeAuthoringWriteError =>
      new ChallengeAuthoringWriteError(409, 'The editor did not read the current refs/heads/main', {
        code: 'PRACTICAL_REPOSITORY_CONFLICT',
        type: undefined,
        title: undefined,
        detail: undefined,
        retryAfter: undefined,
      });
    const edited: WorkspaceFileDto[] = [
      { path: MAIN, content: 'class Main { int a; }' },
      { path: UTIL, content: 'class Util {}' },
    ];

    it('reads the current refs before saving a READY template seeded without them', () => {
      api.templateResourceRefs.mockReturnValue(refsAt(null));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'main-sha-2'));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(1);
      expect(mainShaOf(0)).toBe('main-sha-2');
    });

    it('never saves with null refs when the template read still carries none', () => {
      api.templateResourceRefs.mockReturnValue(refsAt(null));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, null));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(0);
      expect(fixture.componentInstance.saveError()).toContain(
        'No pudimos leer la versión actual de la plantilla',
      );
      expect(fixture.componentInstance.saving()).toBe(false);
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('lets the professor review a template that changed before the first save', () => {
      api.templateResourceRefs.mockReturnValue(refsAt(null));
      api.readTemplateBaseline.mockReturnValue(
        readOf([snapshot[0], { path: UTIL, content: 'class Util { int b; }' }], 'main-sha-2'),
      );
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(0);
      expect(fixture.componentInstance.draftFiles()).toEqual([
        { path: MAIN, content: 'class Main { int a; }' },
        { path: UTIL, content: 'class Util { int b; }' },
      ]);
      expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    });

    it('adopts the current refs and resends once after a stale-refs 409 on an unchanged template', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'main-sha-1'));
      failSyncs(staleRefs());
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(2);
      expect(mainShaOf(0)).toBe('main-sha-0');
      expect(mainShaOf(1)).toBe('main-sha-1');
      expect(fixture.componentInstance.isDirty()).toBe(false);
      expect(fixture.componentInstance.saveError()).toBe('');
    });

    it('does not loop when the resent save is rejected as stale again', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'main-sha-1'));
      failSyncs(staleRefs(), staleRefs());
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(2);
      expect(fixture.componentInstance.saveError()).toContain(
        'La plantilla cambió en el repositorio',
      );
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('keeps both versions in review when a 409 comes from another writer on the same file', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      api.readTemplateBaseline.mockReturnValue(
        readOf([{ path: MAIN, content: 'class Main { /* other */ }' }, snapshot[1]], 'main-sha-1'),
      );
      failSyncs(staleRefs());
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(1);
      expect(fixture.componentInstance.conflictPaths()).toEqual([MAIN]);
      expect(fixture.componentInstance.draftFiles().find(f => f.path === MAIN)?.content).toBe(
        'class Main { int a; }',
      );
      expect(fixture.componentInstance.saveError()).toContain(
        'La plantilla cambió en el repositorio',
      );
      expect(readAuthoringDraft(storage, 'challenge-1')?.conflictPaths).toEqual([MAIN]);
    });

    it('treats a save the gateway answered 503 as saved when the repository holds the working copy', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      api.readTemplateBaseline
        .mockReturnValueOnce(readOf(edited, 'main-sha-1'))
        .mockReturnValue(
          readOf([{ path: MAIN, content: 'class Main { int b; }' }, snapshot[1]], 'main-sha-2'),
        );
      failSyncs(new ChallengeAuthoringWriteError(503, 'Service Unavailable'));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();
      fixture.componentInstance.editContent('class Main { int b; }', MAIN);
      saveConfirmed();

      expect(sent.length).toBe(2);
      expect(mainShaOf(1)).toBe('main-sha-1');
      expect(readAuthoringDraft(storage, 'challenge-1')).toBeNull();
    });

    it('keeps the draft and adopts the unchanged refs when a 503 save did not land', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'main-sha-0'));
      failSyncs(new ChallengeAuthoringWriteError(503, 'Service Unavailable'));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);

      saveConfirmed();

      expect(sent.length).toBe(1);
      expect(fixture.componentInstance.isDirty()).toBe(true);
      expect(fixture.componentInstance.saveError()).toBe('No se pudieron guardar los cambios');
    });

    it('saves against the refs of the repository read after a SNAPSHOT turns READY', () => {
      api.templateResourceRefs.mockReturnValue(refsAt(null));
      api.provisioningStatus.mockReturnValue(of(reply('READY', { baselineMatches: true })));
      api.readTemplateBaseline.mockReturnValue(readOf(snapshot, 'main-sha-ready'));
      render({ source: 'SNAPSHOT' });
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      vi.advanceTimersByTime(1000);
      fixture.detectChanges();

      saveWithPrompt();

      expect(sent.length).toBe(1);
      expect(mainShaOf(0)).toBe('main-sha-ready');
    });

    it('incorporates a concurrent commit before the next save advances the refs', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      // Another writer committed a change to Util while this save was in flight.
      api.readTemplateBaseline.mockReturnValue(
        readOf(
          [
            { path: MAIN, content: 'class Main { int a; }' },
            { path: UTIL, content: 'class Util { /* other writer */ }' },
          ],
          'main-sha-1',
        ),
      );

      saveWithPrompt();

      expect(mainShaOf(0)).toBe('main-sha-0');
      expect(fixture.componentInstance.draftFiles().find(f => f.path === UTIL)?.content).toBe(
        'class Util { /* other writer */ }',
      );
      fixture.componentInstance.editContent('class Main { int b; }', MAIN);
      saveWithPrompt();

      expect(sent.length).toBe(2);
      expect(mainShaOf(1)).toBe('main-sha-1');
      expect(sent[1].files.find(f => f.path === UTIL)?.content).toBe(
        'class Util { /* other writer */ }',
      );
    });

    it('keeps the previous refs when the read after a save fails', () => {
      api.templateResourceRefs.mockReturnValue(refsAt('main-sha-0'));
      render({});
      fixture.componentInstance.editContent('class Main { int a; }', MAIN);
      api.readTemplateBaseline.mockReturnValue(throwError(() => ({ status: 503 })));

      saveWithPrompt();
      fixture.componentInstance.editContent('class Main { int b; }', MAIN);
      saveWithPrompt();

      expect(sent.length).toBe(2);
      expect(mainShaOf(1)).toBe('main-sha-0');
      expect(fixture.componentInstance.verifyFailed()).toBe(true);
    });
  });
});
