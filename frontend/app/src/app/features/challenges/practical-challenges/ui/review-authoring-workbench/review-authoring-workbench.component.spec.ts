import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ReviewChallengeAuthoringService } from '../../data-access/review-challenge-authoring.service';
import { VpcrReviewChallengeAuthoringResponse } from '../../data-access/review-challenge.models';
import { ReviewAuthoringWorkbenchComponent } from './review-authoring-workbench.component';

const localStorageMock = {
  getItem: vi.fn((): string | null => null),
  setItem: vi.fn(),
  removeItem: vi.fn(),
  clear: vi.fn(),
};
/** The real storage, so the mock cannot outlive this file and starve the specs that follow. */
const realLocalStorage = window.localStorage;

beforeEach(() => {
  Object.defineProperty(window, 'localStorage', { value: localStorageMock, writable: true });
});

afterEach(() => {
  Object.defineProperty(window, 'localStorage', { value: realLocalStorage, writable: true });
});

function resourceOf<T>(value: T | undefined, error?: unknown): unknown {
  return {
    hasValue: () => value !== undefined,
    value: () => value,
    isLoading: () => false,
    error: () => error,
    status: () => (error === undefined ? 'resolved' : 'error'),
    // A real resource starts the read and answers true, so `reloadAfterWrite` does not queue another.
    reload: vi.fn(() => true),
  };
}

function responseOf(
  status: 'DRAFT' | 'READY',
  lockVersion = 4,
): VpcrReviewChallengeAuthoringResponse {
  return {
    title: 'Review',
    statement: 'Find the bug',
    language: 'JAVA',
    pullRequest: null,
    conventions: [],
    files: [],
    contentVersionId: 'v-1',
    versionNumber: 1,
    lockVersion,
    status,
    contentHash: null,
    diffHash: null,
    problems: [],
    warnings: [],
    expectedFindings: [],
  };
}

describe('ReviewAuthoringWorkbenchComponent', () => {
  let fixture: ComponentFixture<ReviewAuthoringWorkbenchComponent>;
  let component: ReviewAuthoringWorkbenchComponent;
  let service: {
    getAuthoring: ReturnType<typeof vi.fn>;
    contentStatus: ReturnType<typeof vi.fn>;
    saveDraft: ReturnType<typeof vi.fn>;
    preview: ReturnType<typeof vi.fn>;
    markReady: ReturnType<typeof vi.fn>;
    anchorPreview: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    localStorageMock.getItem.mockReturnValue(null);
    service = {
      getAuthoring: vi.fn(() => resourceOf(undefined, new HttpErrorResponse({ status: 404 }))),
      contentStatus: vi.fn(() => resourceOf(undefined)),
      saveDraft: vi.fn(() => of(responseOf('DRAFT'))),
      preview: vi.fn(() =>
        of({
          files: [
            {
              path: 'src/main/java/com/example/discounts/DiscountPolicy.java',
              status: 'ADDED',
              additions: 1,
              deletions: 0,
              hunks: [
                {
                  oldStart: 0,
                  oldCount: 0,
                  newStart: 1,
                  newCount: 1,
                  lines: [
                    {
                      kind: 'ADD',
                      oldLine: null,
                      newLine: 1,
                      content: 'class DiscountPolicy {}',
                      noNewlineAtEndOfFile: false,
                    },
                  ],
                },
              ],
            },
          ],
          warnings: [],
          diffHash: 'diff-1',
        }),
      ),
      markReady: vi.fn(() => of(responseOf('READY', 5))),
      anchorPreview: vi.fn(() =>
        of({ diffHash: 'diff-1', fingerprint: 'fp-1', valid: true, problems: [] }),
      ),
    };

    await TestBed.configureTestingModule({
      imports: [ReviewAuthoringWorkbenchComponent],
      providers: [
        provideSpanishI18n(),
        { provide: ReviewChallengeAuthoringService, useValue: service },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ReviewAuthoringWorkbenchComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    // The challenge identity arrives with the aggregate from the creation screen; these specs
    // never adopt a real one, so they seed what that screen would have set.
    component.title.set('Review');
    component.statement.set('Find the bug');
    fixture.detectChanges();
  });

  function call<T>(name: string, ...args: unknown[]): T {
    return (component as unknown as Record<string, (...values: unknown[]) => T>)[name](...args);
  }

  it('receives the challenge id via input', () => {
    expect(component.challengeId()).toBe('challenge-1');
  });

  it('loads the example into the form', () => {
    call<void>('loadExample');

    // The example fills the authoring content, never the challenge identity.
    expect(component.title()).toBe('Review');
    expect(component.prTitle()).toBe('Aplicar descuentos a los totales');
    expect(component.files()).toHaveLength(3);
    expect(component.findings()).toHaveLength(2);
  });

  it('treats a 404 authoring read as an editable empty state', () => {
    expect(component.missingContent()).toBe(true);
    expect(component.loadError()).toBeNull();
    expect(component.canWrite()).toBe(true);
  });

  it('restores a local draft while the backend has no content', () => {
    const draft = {
      schemaVersion: 1,
      contentVersionId: null,
      language: 'JAVA',
      title: 'Saved locally',
      statement: 'Local draft',
      conventionsText: '',
      prNumber: '1',
      prTitle: 'PR',
      prDescription: 'Description',
      prAuthor: 'author',
      prState: 'OPEN',
      headBranch: 'feature/a',
      baseBranch: 'main',
      files: [
        {
          path: 'src/Main.java',
          originalContent: 'old',
          modifiedContent: 'new',
        },
      ],
      findings: [],
      activeFile: 'src/Main.java',
      activeFindingId: '',
      anchorSide: 'NEW',
      anchorSelection: null,
      updatedAt: '2026-11-18T00:00:00.000Z',
    };
    localStorageMock.getItem.mockReturnValueOnce(JSON.stringify(draft));

    const emptyFixture = TestBed.createComponent(ReviewAuthoringWorkbenchComponent);
    emptyFixture.componentRef.setInput('challengeId', 'challenge-1');
    emptyFixture.detectChanges();

    const emptyComponent = emptyFixture.componentInstance;
    expect(emptyComponent.missingContent()).toBe(true);
    expect(emptyComponent.canWrite()).toBe(true);
    expect(emptyComponent.pendingLocalDraft()?.title).toBe('Saved locally');
  });

  it('lists the files of the working draft before the first save', () => {
    call<void>('loadExample');

    expect(component.fileOptions().map(option => option.value)).toEqual(
      component.files().map(file => file.path),
    );
  });

  it('keeps the language the challenge was created with, without asking for it', () => {
    call<void>('loadExample');

    expect(component.canWrite()).toBe(true);
    expect(component.unsupportedLanguage()).toBeNull();
    // The language comes from the authoring response (or its default), never from a select.
    expect(component.language()).toBe('JAVA');
  });

  it('stores the structured preview and marks it current', () => {
    call<void>('loadExample');
    call<void>('preview');

    expect(service.preview).toHaveBeenCalledWith('challenge-1', expect.anything());
    expect(component.previewFiles()).toHaveLength(1);
    expect(component.previewWarnings()).toHaveLength(0);
    expect(component.hasCurrentPreview()).toBe(true);
  });

  it('keeps the diff when only a field outside the files changes, and clears it when they do', () => {
    call<void>('loadExample');
    fixture.detectChanges();
    call<void>('preview');
    call<void>('setPrTitle', 'Another review');
    fixture.detectChanges();

    // The PR title does not move a line: the diff stays current and is not fetched again.
    expect(component.hasCurrentPreview()).toBe(true);
    expect(service.preview).toHaveBeenCalledTimes(1);

    call<void>('setPrNumber', '7');
    fixture.detectChanges();

    // The PR number is data of the review, not of the diff: it neither clears nor fetches it.
    expect(component.hasCurrentPreview()).toBe(true);
    expect(service.preview).toHaveBeenCalledTimes(1);

    call<void>('updateFileModified', 0, 'class DiscountPolicy {}');
    fixture.detectChanges();

    // The content changed: the diff is off until the automatic fetch lands.
    expect(component.hasCurrentPreview()).toBe(false);
    expect(service.preview).toHaveBeenCalledTimes(1);
  });

  it('does not keep the previous diff on screen while a refresh is on its way', () => {
    call<void>('loadExample');
    fixture.detectChanges();
    call<void>('preview');

    // The preview covers the second example file, so the editor has a diff to show.
    call<void>('selectFile', 1);
    expect(call<unknown>('selectedFileDiff')).not.toBeNull();

    call<void>('updateFileModified', 1, 'class DiscountPolicy {}');
    fixture.detectChanges();

    // No diff belongs to the content now on screen: the section says it is being fetched again
    // instead of drawing the previous one as if it were current.
    expect(component.hasCurrentPreview()).toBe(false);
    expect(call<unknown>('selectedFileDiff')).toBeNull();
    expect(call<boolean>('awaitingDiff')).toBe(true);
  });

  it('refreshes the diff by itself once the files change', () => {
    vi.useFakeTimers();
    try {
      call<void>('loadExample');
      fixture.detectChanges();
      call<void>('preview');
      expect(service.preview).toHaveBeenCalledTimes(1);

      call<void>('updateFileModified', 0, 'class DiscountPolicy {}');
      fixture.detectChanges();
      expect(component.hasCurrentPreview()).toBe(false);

      vi.advanceTimersByTime(400);
      expect(service.preview).toHaveBeenCalledTimes(2);
      expect(component.hasCurrentPreview()).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('tells a failed preview where the diff lives and asks again on retry', () => {
    vi.useFakeTimers();
    try {
      call<void>('loadExample');
      fixture.detectChanges();
      // The request is quiet (`inlineErrors()`): its own section is the one that tells it.
      service.preview.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
      vi.advanceTimersByTime(400);
      fixture.detectChanges();

      const failure = 'No pudimos generar la vista previa. Revisá los archivos e intentá de nuevo.';
      expect(component.previewError()).toBe(failure);
      const html = fixture.nativeElement as HTMLElement;
      expect(html.textContent).toContain(failure);
      // Not waiting, not blank: the failure replaced the updating message.
      expect(html.textContent).not.toContain('Actualizando el diff');
      expect(call<boolean>('awaitingDiff')).toBe(false);

      const retry = Array.from(html.querySelectorAll('button')).find(button =>
        button.textContent?.includes('Reintentar'),
      );
      expect(retry).toBeDefined();

      retry?.click();
      vi.advanceTimersByTime(400);
      fixture.detectChanges();

      expect(service.preview).toHaveBeenCalledTimes(2);
      expect(component.previewError()).toBeNull();
      expect(html.textContent).not.toContain(failure);
      expect(component.hasCurrentPreview()).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('names the files or findings a failing checklist rule is about, in bold', () => {
    call<void>('loadExample');
    // The example findings have no line yet: the rule fails and its row says which ones.
    const checks = call<{ key: string; ok: boolean; detail: string }[]>('publishChecks');
    const incomplete = checks.find(check => check.key === 'vpcr.validation.findingIncomplete');
    expect(incomplete?.ok).toBe(false);
    expect(incomplete?.detail).toContain('Se excluye incorrectamente');
    expect(incomplete?.detail).toContain('Las pruebas no cubren');

    // A repeated path fails the routes rule and its row says which path.
    const repeatedPath = component.files()[0].path;
    call<void>('updateFilePath', 1, repeatedPath);
    const after = call<{ key: string; ok: boolean; detail: string }[]>('publishChecks');
    const routes = after.find(check => check.key === 'vpcr.checklist.filePaths');
    expect(routes?.ok).toBe(false);
    expect(routes?.detail).toBe(repeatedPath);

    fixture.detectChanges();
    const details = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('strong.check-detail'),
    );
    expect(details.some(node => node.textContent?.includes(repeatedPath))).toBe(true);
    expect(details.some(node => node.textContent?.includes('Se excluye incorrectamente'))).toBe(
      true,
    );
    // A rule that passes carries no detail: the names only appear on the failure.
    const passing = after.filter(check => check.ok && check.detail !== '');
    expect(passing.map(check => check.key)).toEqual([]);
  });

  it('blocks READY without a current preview and a valid finding', () => {
    call<void>('loadExample');
    call<void>('markReady');

    expect(component.problemKeys()).toContain('vpcr.validation.previewRequired');
    expect(component.problemKeys()).toContain('vpcr.validation.findingRequired');
    expect(service.markReady).not.toHaveBeenCalled();
  });

  it('no longer blocks READY on the identity the creation screen owns', () => {
    call<void>('loadExample');
    component.title.set('   ');
    component.statement.set('');
    call<void>('markReady');

    expect(component.problemKeys()).not.toContain('vpcr.validation.titleRequired');
    expect(component.problemKeys()).not.toContain('vpcr.validation.statementRequired');
    // The example findings have no anchor yet: the publication is refused for that, not this.
    expect(component.problemKeys()).toContain('vpcr.validation.findingRequired');
  });

  it('reloads the authoring aggregate after publishing, so the header leaves DRAFT', () => {
    call<void>('loadExample');
    call<void>('preview');
    component.anchorFindingId.set(component.findings()[0].id);
    call<void>('toggleAnchorLine', {
      filePath: component.findings()[0].filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    call<void>('attachAnchor');
    component.anchorFindingId.set(component.findings()[1].id);
    call<void>('toggleAnchorLine', {
      filePath: component.findings()[1].filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    call<void>('attachAnchor');
    call<void>('markReady');

    expect(service.markReady).toHaveBeenCalledTimes(1);
    expect(component.authoring.reload).toHaveBeenCalledTimes(1);
  });

  it('keeps a local draft only for what the author changed', () => {
    vi.useFakeTimers();
    try {
      fixture.detectChanges();
      vi.advanceTimersByTime(2000);
      // The state as it arrived is not an edit: writing it would offer a draft to restore on
      // the next visit for work that never happened.
      expect(localStorageMock.setItem).not.toHaveBeenCalled();

      call<void>('loadExample');
      vi.advanceTimersByTime(2000);
      expect(localStorageMock.setItem).toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('saves an unsaved first draft before publishing it READY', () => {
    const order: string[] = [];
    service.saveDraft.mockImplementation(() => {
      order.push('save');
      return of(responseOf('DRAFT'));
    });
    service.markReady.mockImplementation(() => {
      order.push('ready');
      return of(responseOf('READY', 5));
    });

    call<void>('loadExample');
    call<void>('preview');
    component.anchorFindingId.set(component.findings()[0].id);
    call<void>('toggleAnchorLine', {
      filePath: component.findings()[0].filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    call<void>('attachAnchor');
    // The service validates every finding, not only the first one: the second example finding
    // needs its anchor too before the publication is accepted.
    component.anchorFindingId.set(component.findings()[1].id);
    call<void>('toggleAnchorLine', {
      filePath: component.findings()[1].filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    call<void>('attachAnchor');
    call<void>('markReady');

    expect(order).toEqual(['save', 'ready']);
    expect(component.hasCurrentPreview()).toBe(true);
  });

  it('forgets the selected range when the composer moves to another finding', () => {
    call<void>('loadExample');
    call<void>('preview');
    const [first, second] = component.findings();

    component.anchorFindingId.set(first.id);
    call<void>('toggleAnchorLine', {
      filePath: first.filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    expect(component.anchorSelection()).not.toBeNull();

    call<void>('selectFinding', second.id);
    expect(component.anchorSelection()).toBeNull();

    // Picking the finding the composer already targets keeps the range it has.
    component.anchorSelection.set({
      filePath: second.filePath,
      side: 'NEW',
      startLine: 1,
      endLine: 1,
    });
    call<void>('selectFinding', second.id);
    expect(component.anchorSelection()).not.toBeNull();
  });

  it('anchors on the modified side of the current preview', () => {
    call<void>('loadExample');
    call<void>('preview');
    component.anchorFindingId.set(component.findings()[0].id);

    call<void>('toggleAnchorLine', {
      filePath: component.findings()[0].filePath,
      kind: 'ADD',
      oldLine: null,
      newLine: 1,
    });
    call<void>('attachAnchor');

    expect(service.anchorPreview).toHaveBeenCalledWith(
      'challenge-1',
      expect.objectContaining({
        anchor: {
          filePath: component.findings()[0].filePath,
          side: 'NEW',
          startLine: 1,
          endLine: 1,
        },
      }),
    );
    const anchors = component.findings()[0].anchors;
    expect(anchors).toHaveLength(1);
    expect(anchors[0]).toMatchObject({
      side: 'NEW',
      startLine: 1,
      endLine: 1,
      diffHash: 'diff-1',
      fingerprint: 'fp-1',
    });
  });
});
