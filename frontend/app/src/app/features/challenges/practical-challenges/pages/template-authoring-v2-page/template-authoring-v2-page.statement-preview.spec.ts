import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { BehaviorSubject, NEVER } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';

import { ChallengeAuthoringService } from '../../data-access/challenge-authoring.service';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { RubricAuthoringService } from '../../data-access/rubric-authoring.service';
import { DRAFT_STORAGE, MemoryDraftStorage } from '../../data-access/workspace-draft.store';
import { ChallengeVariantsService } from '../../data-access/challenge-variants.service';
import { challengeVariantsStub } from '../../data-access/challenge-variants.testing';
import { TemplateAuthoringV2PageComponent } from './template-authoring-v2-page.component';

describe('TemplateAuthoringV2PageComponent statement preview', () => {
  const STATEMENT = 'template/consigna.md';
  const NOTES = 'template/notes.md';
  const PREVIEW = '[data-testid="statement-preview"]';
  const ARCHITECTURE = 'ARCHITECTURE_AND_MICROSERVICES_MODELING';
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
    refactoringPreviewSignature: signal<string | null>(null).asReadonly(),
    clearRefactoringPreview: vi.fn(),
    select: vi.fn(),
    reload: vi.fn(),
    templateSource: (): string => 'REPOSITORY',
    provisioningHint: (): undefined => undefined,
    provisioningStatus: vi.fn(),
    retryProvisioning: vi.fn(),
    readTemplateBaseline: vi.fn(),
    adoptBaselineRefs: vi.fn(),
    templateResourceRefs: vi.fn(() => []),
    syncTemplate: vi.fn(),
  };
  const rubricApi = { profiles: resource(), rubric: resource(), select: vi.fn(), reload: vi.fn() };
  const toast = { info: vi.fn(), error: vi.fn() };
  let fixture: ComponentFixture<TemplateAuthoringV2PageComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const preview = (): HTMLElement | null => host().querySelector<HTMLElement>(PREVIEW);
  const badge = (): HTMLElement | null =>
    host().querySelector<HTMLElement>('[data-testid="statement-missing-badge"]');

  const tabLabels = (): string[] =>
    Array.from(host().querySelectorAll('[role="tab"]')).map(tab => tab.textContent?.trim() ?? '');
  const openPreview = (): void => {
    fixture.componentInstance.selectTab('preview');
    fixture.detectChanges();
  };

  const render = (
    type: string,
    selected: string,
    statement = '',
    files: WorkspaceFileDto[] = [
      { path: STATEMENT, content: '# Initial' },
      { path: NOTES, content: 'plain notes' },
    ],
  ): void => {
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => ({
      id: 'challenge-1',
      title: 'Layers',
      statement,
      difficulty: 'BASIC',
      type,
      language: 'JAVA',
      repositoryUrl: '',
      versionCommitSha: '',
    });
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => files;
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.componentInstance.selectFile(selected);
    fixture.detectChanges();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    api.challenge = resource();
    api.templateFiles = resource();
    api.contentStatus = resource();
    api.readTemplateBaseline.mockReset();
    api.readTemplateBaseline.mockReturnValue(NEVER);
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
    TestBed.configureTestingModule({
      imports: [TemplateAuthoringV2PageComponent],
      providers: [
        { provide: ToastService, useValue: toast },
        { provide: ChallengeAuthoringService, useValue: api },
        { provide: ChallengeVariantsService, useValue: challengeVariantsStub() },
        { provide: RubricAuthoringService, useValue: rubricApi },
        { provide: DRAFT_STORAGE, useValue: new MemoryDraftStorage() },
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
    vi.useRealTimers();
  });

  it('shows the preview of consigna.md for an architecture challenge, seeded without waiting', () => {
    render(ARCHITECTURE, STATEMENT);
    openPreview();

    expect(tabLabels()).toContain('Vista previa');
    expect(preview()).not.toBeNull();
    expect(preview()?.querySelector('h1')?.textContent).toContain('Initial');
  });

  it('follows the edited text after the debounce', () => {
    render(ARCHITECTURE, STATEMENT);
    openPreview();

    fixture.componentInstance.editContent('# Layered design');
    fixture.detectChanges();
    expect(preview()?.querySelector('h1')?.textContent).toContain('Initial');

    vi.advanceTimersByTime(450);
    fixture.detectChanges();
    expect(preview()?.querySelector('h1')?.textContent).toContain('Layered design');
  });

  it('shows a muted hint instead of the viewer when the statement is empty', () => {
    render(ARCHITECTURE, STATEMENT);
    openPreview();

    fixture.componentInstance.editContent('   ');
    fixture.detectChanges();
    vi.advanceTimersByTime(450);
    fixture.detectChanges();

    expect(preview()?.textContent).toContain(
      'Escribí la consigna en Contenido para ver la vista previa.',
    );
    expect(preview()?.querySelector('app-markdown-viewer')).toBeNull();
  });

  it('keeps editing other files from changing the preview source', () => {
    render(ARCHITECTURE, NOTES);
    fixture.componentInstance.editContent('changed notes');
    vi.advanceTimersByTime(450);
    openPreview();

    expect(preview()?.querySelector('h1')?.textContent).toContain('Initial');
  });

  it('does not offer the tab for a challenge type without support', () => {
    render('ALGORITHMS_WITH_AUTOMATIC_TESTS', STATEMENT);
    fixture.componentInstance.selectTab('preview');
    fixture.detectChanges();

    expect(tabLabels()).not.toContain('Vista previa');
    expect(preview()).toBeNull();
    expect(fixture.componentInstance.activeTab()).toBe('content');
  });

  it('stays quiet when neither the challenge nor the draft has a statement', () => {
    render(ARCHITECTURE, NOTES, '', [{ path: NOTES, content: 'plain notes' }]);

    expect(badge()).toBeNull();
  });

  it('asks to publish the statement when the template already carries consigna.md', () => {
    render(ARCHITECTURE, STATEMENT);

    expect(badge()?.textContent).toContain('La consigna no está publicada');
    expect(fixture.componentInstance.saveNativeDisabled()).toBe(false);
  });

  it('takes the README that came with the template as the source of the statement', () => {
    render(ARCHITECTURE, 'template/README.md', '', [
      { path: 'template/README.md', content: '# Exercise\n\nDo the thing.' },
      { path: NOTES, content: 'plain notes' },
    ]);

    expect(badge()?.textContent).toContain('La consigna no está publicada');
    expect(fixture.componentInstance.saveNativeDisabled()).toBe(false);
  });

  it('hides the warning once the challenge has a statement', () => {
    render(ARCHITECTURE, STATEMENT, '# Layers\n\nSplit the app in layers.');

    expect(badge()).toBeNull();
  });
});
