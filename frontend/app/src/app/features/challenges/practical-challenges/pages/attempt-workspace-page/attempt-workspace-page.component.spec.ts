import { signal } from '@angular/core';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ComponentFixture, DeferBlockBehavior, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import {
  PracticalChallengesService,
  WorkspaceWriteError,
} from '../../data-access/practical-challenges.service';
import { ViewportService } from '../../data-access/viewport.service';
import { AccountingApiService } from '../../../../accounting/data-access/accounting-http/accounting-api.service';
import {
  DRAFT_STORAGE,
  DRAFT_VERSION,
  MemoryDraftStorage,
  WorkspaceDraft,
  readDraft,
  writeDraft,
} from '../../data-access/workspace-draft.store';
import { SyncChannelService } from '../../../../roadmap/data-access/roadmap/sync-channel.service';
import { AttemptWorkspacePageComponent } from './attempt-workspace-page.component';

describe('AttemptWorkspacePageComponent', () => {
  const resourceStub = {
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
    hasValue: (): boolean => false,
    value: (): unknown => undefined,
    reload: vi.fn(),
  };

  const serviceStub = {
    attempt: { ...resourceStub },
    challenge: { ...resourceStub },
    files: { ...resourceStub },
    result: { ...resourceStub },
    select: vi.fn(),
    reload: vi.fn(),
    sync: vi.fn(),
    submit: vi.fn(),
    evaluate: vi.fn(),
    startResultPolling: vi.fn(),
    stopResultPolling: vi.fn(),
    reloadResult: vi.fn(),
    sendTutorMessage: vi.fn(),
    getTutorMaterials: vi.fn(() => of({ items: [] as { id: string; name: string }[] })),
    ensureTutorSession: vi.fn(() => of({ attemptId: 'intento-1', sessionId: 'session-1' })),
    initTutorSession: vi.fn(() => of({ attemptId: 'intento-1', sessionId: 'session-1' })),
    getTutorSession: vi.fn(() => of({ attemptId: 'intento-1', sessionId: 'session-1' })),
    originalFiles: vi.fn(),
  };

  const isDesktop = signal(true);
  let storage: MemoryDraftStorage;
  let fixture: ComponentFixture<AttemptWorkspacePageComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  const readyAttempt = {
    id: 'intento-1',
    practicalChallengeId: 'desafio-1',
    challengeTitle: 'Suma',
    statement: 'Sumá dos enteros.',
    challengeRepositoryUrl: null,
    challengeVersionCommitSha: null,
    status: 'STARTED',
    creationDatetime: '2026-01-01T00:00:00Z',
  };

  const readyChallenge = {
    id: 'desafio-1',
    title: 'Suma',
    statement: 'Sumá dos enteros.',
    difficulty: 'BASIC',
    type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    language: 'JAVA',
    repositoryUrl: 'https://git.test/org/repo',
    versionCommitSha: 'sha-0',
  };

  const draftOf = (files: { path: string; content: string }[]): WorkspaceDraft => ({
    version: DRAFT_VERSION,
    attemptId: 'intento-1',
    baseCommitSha: null,
    savedAt: '2026-01-01T00:00:00.000Z',
    files,
  });

  const setNoticeInputs = (): void => {
    fixture.componentRef.setInput('intentoId', 'intento-1');
    fixture.componentRef.setInput('desafioId', 'desafio-1');
    fixture.componentRef.setInput('alumnoId', 'alumno-1');
  };

  const makeReady = (files: { path: string; content: string }[]): void => {
    serviceStub.attempt.hasValue = (): boolean => true;
    serviceStub.attempt.value = (): unknown => readyAttempt;
    serviceStub.challenge.hasValue = (): boolean => true;
    serviceStub.challenge.value = (): unknown => readyChallenge;
    serviceStub.files.hasValue = (): boolean => true;
    serviceStub.files.value = (): unknown => files;
    setNoticeInputs();
  };

  const makeSubmitted = (files: { path: string; content: string }[]): void => {
    makeReady(files);
    serviceStub.attempt.value = (): unknown => ({ ...readyAttempt, status: 'SUBMITTED' });
  };

  beforeEach(() => {
    vi.clearAllMocks();
    isDesktop.set(true);
    storage = new MemoryDraftStorage();
    serviceStub.attempt = { ...resourceStub };
    serviceStub.challenge = { ...resourceStub };
    serviceStub.files = { ...resourceStub };
    serviceStub.result = { ...resourceStub };
    serviceStub.originalFiles = vi.fn();
    serviceStub.sendTutorMessage = vi.fn();
    serviceStub.getTutorMaterials = vi.fn(() =>
      of({ items: [] as { id: string; name: string }[] }),
    );
    TestBed.configureTestingModule({
      // The editors sit in @defer blocks that load Monaco. These tests never await that load, so
      // in Playthrough mode it outlives the test and fails after Vitest tears the environment down.
      deferBlockBehavior: DeferBlockBehavior.Manual,
      imports: [AttemptWorkspacePageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: PracticalChallengesService, useValue: serviceStub },
        { provide: ViewportService, useValue: { isDesktop } },
        { provide: DRAFT_STORAGE, useValue: storage },
        {
          provide: AccountingApiService,
          useValue: { myItemsResource: (): typeof resourceStub => ({ ...resourceStub }) },
        },
      ],
    });
    fixture = TestBed.createComponent(AttemptWorkspacePageComponent);
  });

  it('reports an invalid notice when the identifiers are missing', () => {
    fixture.detectChanges();

    expect(nativeText()).toContain('Aviso de apertura inválido');
  });

  it('shows the desktop-only notice on mobile and never the workspace', () => {
    isDesktop.set(false);
    setNoticeInputs();
    fixture.detectChanges();

    const content = nativeText();
    expect(content).toContain('computadora');
    expect(content).not.toContain('Espacio de resolución');
  });

  it('does not consult the backend on mobile even with well-formed identifiers', () => {
    isDesktop.set(false);
    setNoticeInputs();
    fixture.detectChanges();

    expect(serviceStub.select).not.toHaveBeenCalled();
  });

  it('selects the attempt context on desktop with well-formed identifiers', () => {
    setNoticeInputs();
    fixture.detectChanges();

    expect(serviceStub.select).toHaveBeenCalledWith({
      intentoId: 'intento-1',
      desafioId: 'desafio-1',
      alumnoId: 'alumno-1',
    });
  });

  describe('mandatory requirement', () => {
    const withCondition = (condition: unknown): void => {
      makeReady([{ path: 'Main.java', content: 'class Main {}' }]);
      serviceStub.attempt.value = (): unknown => ({
        ...readyAttempt,
        mandatoryCondition: condition,
      });
      fixture = TestBed.createComponent(AttemptWorkspacePageComponent);
      setNoticeInputs();
      fixture.detectChanges();
    };
    const notice = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-attempt-requirement-notice');

    it('shows the requirement pinned to the attempt', () => {
      withCondition({ kind: 'BUG_FIXING', ruleVersion: 1 });

      expect(notice()?.textContent).toContain('Los tests que ya pasaban tienen que seguir pasando');
    });

    it('does not promise the no-regression check to an attempt under the historical rule', () => {
      withCondition({ kind: 'BUG_FIXING' });

      expect(notice()?.textContent).toContain('Los tests que fallaban con el código original');
      expect(notice()?.textContent).not.toContain('Los tests que ya pasaban');
    });

    it('shows nothing when the attempt has no mandatory condition', () => {
      withCondition(undefined);

      expect(notice()).toBeNull();
    });
  });

  describe('tutor panel', () => {
    const files = [{ path: 'src/Main.java', content: 'class Main {}' }];

    it('renders next to a ready workspace and can be collapsed', () => {
      makeReady(files);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-tutor-panel'),
      ).not.toBeNull();

      fixture.componentInstance.tutorOpen.set(false);
      fixture.detectChanges();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-attempt-tutor-panel'),
      ).not.toBeNull();
      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('app-attempt-tutor-panel')
          ?.classList.contains('workspace-tutor-panel-hidden'),
      ).toBe(true);
      expect(nativeText()).toContain('Abrir tutor IA');
    });

    it('adds and sends submitted questions with the current workspace context', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        of({
          message: 'Considerá el caso vacío.',
          state: 'completed',
          conversationId: 'session-1',
          messageId: 'message-1',
          sessionId: 'session-1',
          role: 'TUTOR',
          content: 'Considerá el caso vacío.',
          createdAt: '2026-01-01T00:00:00Z',
        }),
      );
      makeReady(files);
      fixture.detectChanges();

      fixture.componentInstance.onTutorQuestionSubmitted('¿Qué caso límite debería revisar?');

      expect(
        fixture.componentInstance
          .tutorMessages()
          .some(
            message =>
              message.id === 'local-question-1' &&
              message.text === '¿Qué caso límite debería revisar?' &&
              message.from === 'me',
          ),
      ).toBe(true);
      expect(serviceStub.sendTutorMessage).toHaveBeenCalledWith(
        '¿Qué caso límite debería revisar?',
        '--- src/Main.java ---\nclass Main {}',
        [],
      );
      expect(fixture.componentInstance.tutorError()).toBeUndefined();
    });

    it('shows a session error when the backend rejects a tutor question with 409', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        throwError(() => new WorkspaceWriteError(409, 'conflict')),
      );
      makeReady(files);
      fixture.detectChanges();

      fixture.componentInstance.onTutorQuestionSubmitted('Ayuda');
      fixture.detectChanges();

      expect(fixture.componentInstance.tutorError()).toContain('sesión del tutor');
      const tutorPanel = (fixture.nativeElement as HTMLElement).querySelector(
        'app-attempt-tutor-panel',
      );
      expect(tutorPanel?.querySelector('generic-callout')).not.toBeNull();
      expect(tutorPanel?.textContent).toContain('No se pudo enviar la consulta');
    });

    const POLICY_CASES: readonly (readonly [number, string, string])[] = [
      [409, 'LLM_FUNCTION_OFF', 'apagada'],
      [409, 'LLM_FUNCTION_REQUIRES_TEACHER_KEY', 'todavía no está disponible'],
      [429, 'LLM_TEACHER_KEY_STUDENT_CAP_REACHED', 'límite de uso'],
      [429, 'LLM_FALLBACK_CAP_REACHED', 'límite de uso'],
      [503, 'LLM_TEACHER_KEY_UNAVAILABLE', 'no está disponible'],
      [409, 'LLM_FUNCTION_DEPENDENCY_UNAVAILABLE', 'no está disponible'],
    ];
    for (const [status, code, text] of POLICY_CASES) {
      it(`shows a neutral message, not the session or usage-limit one, for ${status} ${code}`, () => {
        serviceStub.sendTutorMessage.mockReturnValue(
          throwError(
            () =>
              new WorkspaceWriteError(status, 'policy', {
                code,
                type: undefined,
                title: undefined,
                detail: 'teacher@example.com key sk-secret',
                retryAfter: undefined,
              }),
          ),
        );
        makeReady(files);
        fixture.detectChanges();

        fixture.componentInstance.onTutorQuestionSubmitted('Ayuda');
        fixture.detectChanges();

        const message = fixture.componentInstance.tutorError() ?? '';
        expect(message).toContain(text);
        expect(message).not.toContain('sesión del tutor');
        expect(message).not.toContain('sk-secret');
        expect(fixture.componentInstance.tutorUsageLimitReached()).toBe(false);
      });
    }

    it('keeps the submitted question and warns when the tutor usage limit is reached', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        throwError(() => new WorkspaceWriteError(429, 'usage limit reached')),
      );
      makeReady(files);
      fixture.detectChanges();

      fixture.componentInstance.onTutorQuestionSubmitted('¿Podés darme otra pista?');
      fixture.detectChanges();

      expect(fixture.componentInstance.tutorUsageLimitReached()).toBe(true);
      expect(fixture.componentInstance.tutorError()).toBeUndefined();
      expect(
        fixture.componentInstance
          .tutorMessages()
          .some(message => message.text === '¿Podés darme otra pista?' && message.from === 'me'),
      ).toBe(true);
      expect(nativeText()).toContain('El tutor no puede responder por ahora');
      expect(nativeText()).toContain('continuar resolviendo');
      expect(nativeText()).not.toContain('No se pudo enviar la consulta');

      fixture.componentInstance.onTutorQuestionSubmitted('No debería enviarse');

      expect(serviceStub.sendTutorMessage).toHaveBeenCalledTimes(1);
    });
  });

  it('shows attempt-not-found without throwing when the attempt resource is in error', () => {
    serviceStub.attempt.error = (): unknown => ({ status: 404 });
    setNoticeInputs();

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(nativeText()).toContain('No se pudo recuperar la resolución');
  });

  it('shows challenge-not-found without throwing when the challenge resource is in error', () => {
    serviceStub.attempt.hasValue = (): boolean => true;
    serviceStub.attempt.value = (): unknown => readyAttempt;
    serviceStub.challenge.error = (): unknown => ({ status: 404 });
    setNoticeInputs();

    expect(() => fixture.detectChanges()).not.toThrow();
    expect(nativeText()).toContain('No se pudo iniciar la resolución');
  });

  describe('local draft', () => {
    const savedFiles = [
      { path: 'src/Main.java', content: 'class Main {}' },
      { path: 'src/Solver.java', content: 'class Solver {}' },
    ];

    it('seeds the working copy from the saved version when there is no draft', () => {
      makeReady(savedFiles);
      fixture.detectChanges();

      expect(fixture.componentInstance.workingFiles()).toEqual(savedFiles);
      expect(fixture.componentInstance.draftConflict()).toBeNull();
    });

    it('opens the conflict when the local draft differs from the saved version', () => {
      writeDraft(storage, draftOf([{ path: 'src/Main.java', content: 'edited' }]));
      makeReady(savedFiles);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(fixture.componentInstance.draftConflict()).not.toBeNull();
      expect(host.querySelector('app-draft-conflict-panel')).not.toBeNull();
      expect(host.querySelector('generic-modal')).toBeNull();
      expect(host.querySelector('app-resolution-space')).toBeNull();
    });

    it('drops a stale draft that already matches the saved version', () => {
      writeDraft(storage, draftOf(savedFiles));
      makeReady(savedFiles);
      fixture.detectChanges();

      expect(fixture.componentInstance.draftConflict()).toBeNull();
      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('keeps the draft content when the student chooses to keep it', () => {
      const draftFiles = [{ path: 'src/Main.java', content: 'edited' }];
      writeDraft(storage, draftOf(draftFiles));
      makeReady(savedFiles);
      fixture.detectChanges();

      fixture.componentInstance.onKeepDraft();
      fixture.detectChanges();

      expect(fixture.componentInstance.workingFiles()).toEqual(draftFiles);
      expect(fixture.componentInstance.draftConflict()).toBeNull();
    });

    it('asks before discarding the draft and keeps it when the student cancels', () => {
      writeDraft(storage, draftOf([{ path: 'src/Main.java', content: 'edited' }]));
      makeReady(savedFiles);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      fixture.componentInstance.requestDiscardDraft();
      fixture.detectChanges();

      expect(host.querySelector('generic-confirm-modal')?.textContent).toContain(
        '¿Descartar tu borrador local?',
      );
      expect(fixture.componentInstance.draftConflict()).not.toBeNull();
      expect(readDraft(storage, 'intento-1')).not.toBeNull();

      fixture.componentInstance.discardDraftConfirmOpen.set(false);
      fixture.detectChanges();

      expect(host.querySelector('generic-confirm-modal')).toBeNull();
      expect(fixture.componentInstance.draftConflict()).not.toBeNull();
    });

    it('falls back to the saved version and clears the draft once the discard is confirmed', () => {
      writeDraft(storage, draftOf([{ path: 'src/Main.java', content: 'edited' }]));
      makeReady(savedFiles);
      fixture.detectChanges();

      fixture.componentInstance.requestDiscardDraft();
      fixture.componentInstance.confirmDiscardDraft();

      expect(fixture.componentInstance.discardDraftConfirmOpen()).toBe(false);
      expect(fixture.componentInstance.draftConflict()).toBeNull();
      expect(fixture.componentInstance.workingFiles()).toEqual(savedFiles);
      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('tracks unsaved changes from the working copy', () => {
      makeReady(savedFiles);
      fixture.detectChanges();

      fixture.componentInstance.onFilesChanged([
        { path: 'src/Main.java', content: 'edited' },
        savedFiles[1],
      ]);

      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
      expect(fixture.componentInstance.dirtyPaths()).toEqual(['src/Main.java']);
    });

    it('registers a beforeunload warning while there are unsaved changes', () => {
      const addSpy = vi.spyOn(window, 'addEventListener');
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.onFilesChanged([{ path: 'src/Main.java', content: 'edited' }]);
      fixture.detectChanges();

      const beforeUnloadCalls = addSpy.mock.calls.filter(call => call[0] === 'beforeunload');
      expect(beforeUnloadCalls.length).toBeGreaterThan(0);
      expect(typeof beforeUnloadCalls[0][1]).toBe('function');
      addSpy.mockRestore();
    });
  });

  describe('reset actions', () => {
    const savedFiles = [
      { path: 'src/Main.java', content: 'class Main {}' },
      { path: 'src/Solver.java', content: 'class Solver {}' },
    ];

    it('discards unsaved changes back to the saved version', () => {
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.onFilesChanged([{ path: 'src/Main.java', content: 'edited' }]);
      fixture.componentInstance.requestDiscard();

      fixture.componentInstance.confirmPendingAction();

      expect(fixture.componentInstance.workingFiles()).toEqual(savedFiles);
      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('resets the workspace to the original files', () => {
      serviceStub.originalFiles.mockReturnValue(
        of([{ path: 'src/Main.java', content: 'original' }]),
      );
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.onFilesChanged([{ path: 'src/Main.java', content: 'edited' }]);
      fixture.componentInstance.requestReset();

      fixture.componentInstance.confirmPendingAction();

      expect(serviceStub.originalFiles).toHaveBeenCalled();
      expect(fixture.componentInstance.workingFiles()).toEqual([
        { path: 'src/Main.java', content: 'original' },
      ]);
    });

    it('shows an error when the original files cannot be fetched', () => {
      serviceStub.originalFiles.mockReturnValue(throwError(() => new Error('boom')));
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.requestReset();

      fixture.componentInstance.confirmPendingAction();

      expect(fixture.componentInstance.resetError()).toContain('No se pudieron recuperar');
    });

    it('cancels a pending reset without touching the working copy', () => {
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.onFilesChanged([{ path: 'src/Main.java', content: 'edited' }]);
      fixture.componentInstance.requestReset();

      fixture.detectChanges();
      const cancel = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        'generic-confirm-modal button',
      );
      cancel!.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingAction()).toBeNull();
      expect(serviceStub.originalFiles).not.toHaveBeenCalled();
      expect(fixture.componentInstance.workingFiles()).toEqual([
        { path: 'src/Main.java', content: 'edited' },
      ]);
    });

    it('closes the confirmation before the reset runs and never reopens it meanwhile', () => {
      const original = new Subject<{ path: string; content: string }[]>();
      serviceStub.originalFiles.mockReturnValue(original.asObservable());
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.requestReset();

      fixture.componentInstance.confirmPendingAction();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingAction()).toBeNull();
      expect(fixture.componentInstance.resetting()).toBe(true);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
      ).toBeNull();

      fixture.componentInstance.requestReset();
      fixture.componentInstance.requestDiscard();
      expect(fixture.componentInstance.pendingAction()).toBeNull();

      original.next([{ path: 'src/Main.java', content: 'original' }]);
      expect(fixture.componentInstance.resetting()).toBe(false);
    });

    it('confirms a reset with the destructive kit confirmation', () => {
      makeReady(savedFiles);
      fixture.detectChanges();
      fixture.componentInstance.requestReset();
      fixture.detectChanges();

      const dialog = (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal');
      const buttons = dialog!.querySelectorAll('button');
      expect(dialog!.textContent).toContain('¿Restablecer los archivos originales?');
      expect(buttons[1].classList).toContain('tpi-btn-danger');
      expect(buttons[1].textContent).toContain('Restablecer originales');
    });
  });

  describe('onSave', () => {
    it('calls sync, reloads the files and records the save instant on success', () => {
      serviceStub.sync.mockReturnValue(
        of({ commitSha: 'sha-1', branch: 'intento-1', timestamp: '2026-01-01T00:00:00Z' }),
      );
      const component = fixture.componentInstance;

      component.onSave([{ path: 'a.java', content: 'x' }]);

      expect(serviceStub.sync).toHaveBeenCalledWith([{ path: 'a.java', content: 'x' }]);
      expect(component.saving()).toBe(false);
      expect(component.saveError()).toBeUndefined();
      expect(component.lastSavedAt()).toBeInstanceOf(Date);
      expect(serviceStub.files.reload).toHaveBeenCalled();
    });

    it('confirms the save with a success callout, not a warning one', () => {
      makeReady([{ path: 'a.java', content: 'x' }]);
      fixture.detectChanges();
      serviceStub.sync.mockReturnValue(
        of({ commitSha: 'sha-1', branch: 'intento-1', timestamp: '2026-01-01T00:00:00Z' }),
      );

      fixture.componentInstance.onSave([{ path: 'a.java', content: 'x' }]);
      fixture.detectChanges();

      const saved = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('generic-callout'),
      ).find(callout => callout.textContent?.includes('Guardado'));
      expect(saved?.getAttribute('tone')).toBe('success');
    });

    it('clears the local draft on a successful save', () => {
      serviceStub.sync.mockReturnValue(
        of({ commitSha: 'sha-1', branch: 'intento-1', timestamp: '2026-01-01T00:00:00Z' }),
      );
      writeDraft(storage, draftOf([{ path: 'a.java', content: 'x' }]));
      setNoticeInputs();
      fixture.detectChanges();

      fixture.componentInstance.onSave([{ path: 'a.java', content: 'x' }]);

      expect(readDraft(storage, 'intento-1')).toBeNull();
    });

    it('shows a conflict message on a 409 without touching the files', () => {
      serviceStub.sync.mockReturnValue(throwError(() => new WorkspaceWriteError(409, 'conflict')));
      const component = fixture.componentInstance;

      component.onSave([]);

      expect(component.saving()).toBe(false);
      expect(component.saveError()).toContain('Otro guardado está en curso');
      expect(serviceStub.files.reload).not.toHaveBeenCalled();
    });

    it('shows a generic message on any other failure', () => {
      serviceStub.sync.mockReturnValue(throwError(() => new Error('network down')));
      const component = fixture.componentInstance;

      component.onSave([]);

      expect(component.saveError()).toContain('No se pudo guardar');
    });
  });

  describe('onSubmit', () => {
    it('submits and reloads the attempt and the files on success', () => {
      const savedFiles = [{ path: 'a.java', content: 'x' }];
      makeReady(savedFiles);
      fixture.detectChanges();
      serviceStub.submit.mockReturnValue(
        of({
          attemptId: 'intento-1',
          status: 'COMPLETED',
          commitSha: 'sha-2',
          branch: 'intento-1',
          submissionDatetime: '2026-01-01T00:00:00Z',
        }),
      );
      const component = fixture.componentInstance;

      component.onSubmit(savedFiles);

      expect(serviceStub.submit).toHaveBeenCalledWith(savedFiles);
      expect(serviceStub.evaluate).not.toHaveBeenCalled();
      expect(component.submitting()).toBe(false);
      expect(component.submitError()).toBeUndefined();
      expect(component.evaluationError()).toBeUndefined();
      expect(serviceStub.attempt.reload).toHaveBeenCalled();
      expect(serviceStub.files.reload).toHaveBeenCalled();
    });

    it('tells the roadmap to refresh progress after a successful delivery', () => {
      const savedFiles = [{ path: 'a.java', content: 'x' }];
      makeReady(savedFiles);
      fixture.detectChanges();
      serviceStub.submit.mockReturnValue(
        of({
          attemptId: 'intento-1',
          status: 'COMPLETED',
          commitSha: 'sha-2',
          branch: 'intento-1',
          submissionDatetime: '2026-01-01T00:00:00Z',
        }),
      );
      const broadcast = vi.spyOn(TestBed.inject(SyncChannelService), 'broadcast');

      fixture.componentInstance.onSubmit(savedFiles);

      expect(broadcast).toHaveBeenCalledWith({ type: 'roadmap_updated' });
    });

    it('shows an already-submitted message on a 409 and does not evaluate', () => {
      const savedFiles = [{ path: 'a.java', content: 'x' }];
      makeReady(savedFiles);
      fixture.detectChanges();
      serviceStub.submit.mockReturnValue(
        throwError(() => new WorkspaceWriteError(409, 'conflict')),
      );
      const component = fixture.componentInstance;

      component.onSubmit(savedFiles);

      expect(component.submitting()).toBe(false);
      expect(component.submitError()).toContain('ya fue entregado');
      expect(serviceStub.evaluate).not.toHaveBeenCalled();
      expect(serviceStub.attempt.reload).not.toHaveBeenCalled();
    });

    it('shows a generic message on any other submit failure', () => {
      const savedFiles = [{ path: 'a.java', content: 'x' }];
      makeReady(savedFiles);
      fixture.detectChanges();
      serviceStub.submit.mockReturnValue(throwError(() => new Error('network down')));
      const component = fixture.componentInstance;

      component.onSubmit(savedFiles);

      expect(component.submitError()).toContain('No se pudo entregar');
      expect(serviceStub.evaluate).not.toHaveBeenCalled();
    });

    it('refuses to submit a snapshot with unsaved changes', () => {
      const savedFiles = [{ path: 'a.java', content: 'saved' }];
      const changedFiles = [{ path: 'a.java', content: 'edited' }];
      makeReady(savedFiles);
      fixture.detectChanges();

      fixture.componentInstance.onSubmit(changedFiles);

      expect(serviceStub.submit).not.toHaveBeenCalled();
      expect(fixture.componentInstance.submitting()).toBe(false);
      expect(fixture.componentInstance.submitError()).toContain(
        'Guardá los cambios antes de entregar',
      );
    });

    it('re-triggers the evaluation on retryEvaluation', () => {
      serviceStub.evaluate.mockReturnValue(of(undefined));
      const component = fixture.componentInstance;

      component.retryEvaluation();

      expect(serviceStub.evaluate).toHaveBeenCalled();
      expect(component.evaluationError()).toBeUndefined();
      expect(serviceStub.reloadResult).toHaveBeenCalled();
    });
  });

  describe('onTutorQuestionSubmitted', () => {
    it('appends the student question and the received tutor response using backend format', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        of({
          message: 'Podés usar una variable int.',
          state: 'completed',
          conversationId: 'session-1',
        }),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('¿Cómo declaro un entero?');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toBeUndefined();
      const messages = component.tutorMessages();
      expect(messages.some(m => m.text === '¿Cómo declaro un entero?' && m.from === 'me')).toBe(
        true,
      );
      expect(
        messages.some(
          m =>
            m.text === 'Podés usar una variable int.' &&
            m.from === 'them' &&
            m.id === 'tutor-answer-2',
        ),
      ).toBe(true);
    });

    it('keeps a unique id per tutor answer across consecutive questions', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        of({
          message: 'Respuesta del tutor.',
          state: 'completed',
          conversationId: 'session-1',
        }),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('Primera pregunta');
      component.onTutorQuestionSubmitted('Segunda pregunta');

      const answerIds = component
        .tutorMessages()
        .slice(1)
        .filter(message => message.from === 'them')
        .map(message => message.id);
      expect(answerIds.length).toBe(2);
      expect(new Set(answerIds).size).toBe(2);
    });

    it('sets tutorError when tutor response state is unavailable', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        of({
          message: 'El servicio está experimentando demoras.',
          state: 'unavailable',
          conversationId: 'session-1',
        }),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('¿Podés ayudarme?');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toContain('El tutor no está disponible en este momento');
      expect(
        component
          .tutorMessages()
          .some(message => message.text === 'El servicio está experimentando demoras.'),
      ).toBe(false);
    });

    it('sets tutorError when tutor response state is blocked', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        of({
          message: 'No puedo responder esa consulta.',
          state: 'blocked',
          conversationId: 'session-1',
        }),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('Escribí todo el código por mí');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toContain('políticas de moderación');
      expect(
        component
          .tutorMessages()
          .some(
            message =>
              message.from === 'them' && message.text === 'No puedo responder esa consulta.',
          ),
      ).toBe(true);
    });

    it('sets tutorError and resets tutorSending on 409 conflict', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        throwError(() => new WorkspaceWriteError(409, 'Conflict')),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('Pregunta');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toContain('La sesión del tutor todavía no está disponible');
    });

    it('gives the question back and shows a controlled error on a 422 selection', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        throwError(() => new WorkspaceWriteError(422, 'Unprocessable')),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('Pregunta');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toContain('selección de material no es válida');
      expect(component.tutorRejectedQuestion()).toEqual({ text: 'Pregunta' });
      expect(component.tutorMessages().some(message => message.text === 'Pregunta')).toBe(false);
    });

    it('sends the chosen material in every message', () => {
      serviceStub.sendTutorMessage.mockReturnValue(of({ message: 'ok', state: 'completed' }));
      const component = fixture.componentInstance;
      component.tutorSelectedMaterialIds.set(['doc-1', 'doc-2']);

      component.onTutorQuestionSubmitted('Primera');
      component.onTutorQuestionSubmitted('Segunda');

      const calls = serviceStub.sendTutorMessage.mock.calls;
      expect(calls[0]).toEqual(['Primera', undefined, ['doc-1', 'doc-2']]);
      expect(calls[1]).toEqual(['Segunda', undefined, ['doc-1', 'doc-2']]);
    });

    it('loads the material list once the workspace is ready', () => {
      serviceStub.getTutorMaterials.mockReturnValue(
        of({ items: [{ id: 'doc-1', name: 'Unidad 1 - Apunte' }] }),
      );
      makeReady([{ path: 'src/Main.java', content: 'class Main {}' }]);
      fixture.detectChanges();

      expect(fixture.componentInstance.tutorMaterials()).toEqual([
        { id: 'doc-1', name: 'Unidad 1 - Apunte' },
      ]);
    });

    it('keeps the tutor without selector when the material list fails', () => {
      serviceStub.getTutorMaterials.mockReturnValue(
        throwError(() => new WorkspaceWriteError(503, 'Unavailable')),
      );
      makeReady([{ path: 'src/Main.java', content: 'class Main {}' }]);
      fixture.detectChanges();

      expect(fixture.componentInstance.tutorMaterials()).toEqual([]);
    });

    it('clears selection and cancels material reads on attempt change and destroy', () => {
      const first = new Subject<{ items: { id: string; name: string }[] }>();
      const second = new Subject<{ items: { id: string; name: string }[] }>();
      serviceStub.getTutorMaterials.mockReturnValueOnce(first).mockReturnValueOnce(second);
      makeReady([{ path: 'src/Main.java', content: 'class Main {}' }]);
      fixture.detectChanges();
      first.next({ items: [{ id: 'old', name: 'Old' }] });
      fixture.componentInstance.tutorSelectedMaterialIds.set(['old']);
      fixture.detectChanges();
      expect(serviceStub.getTutorMaterials).toHaveBeenCalledTimes(1);

      fixture.componentRef.setInput('intentoId', 'intento-2');
      fixture.detectChanges();
      expect(first.observed).toBe(false);
      expect(fixture.componentInstance.tutorMaterials()).toEqual([]);
      expect(fixture.componentInstance.tutorSelectedMaterialIds()).toEqual([]);
      first.next({ items: [{ id: 'stale', name: 'Stale' }] });
      second.next({ items: [{ id: 'new', name: 'New' }] });
      expect(fixture.componentInstance.tutorMaterials()).toEqual([{ id: 'new', name: 'New' }]);

      fixture.destroy();
      expect(second.observed).toBe(false);
      second.next({ items: [{ id: 'late', name: 'Late' }] });
      expect(fixture.componentInstance.tutorMaterials()).toEqual([{ id: 'new', name: 'New' }]);
    });

    it('sets generic tutorError and resets tutorSending on connection error', () => {
      serviceStub.sendTutorMessage.mockReturnValue(
        throwError(() => new Error('Connection failed')),
      );
      const component = fixture.componentInstance;

      component.onTutorQuestionSubmitted('Pregunta');

      expect(component.tutorSending()).toBe(false);
      expect(component.tutorError()).toContain('Revisá tu conexión');
    });
  });

  describe('evaluation result', () => {
    const files = [{ path: 'src/Main.java', content: 'class Main {}' }];

    const panel = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-evaluation-result-panel');

    it('starts polling and shows the evaluating panel once the attempt is submitted', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'PARTIAL_PENDING', verdict: null });
      makeSubmitted(files);
      fixture.detectChanges();

      expect(serviceStub.startResultPolling).toHaveBeenCalled();
      expect(panel()).not.toBeNull();
      expect(nativeText()).toContain('Evaluando tu entrega');
    });

    it('shows the passed verdict when the evaluation completes', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'COMPLETED', verdict: 'PASSED' });
      makeSubmitted(files);
      fixture.detectChanges();

      expect(nativeText()).toContain('Aprobado');
    });

    it('tells the roadmap to refresh progress when the evaluation passes', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'COMPLETED', verdict: 'PASSED' });
      makeSubmitted(files);
      const broadcast = vi.spyOn(TestBed.inject(SyncChannelService), 'broadcast');

      fixture.detectChanges();

      expect(broadcast).toHaveBeenCalledWith({ type: 'roadmap_updated' });
    });

    it('shows the not-passed verdict when the evaluation completes', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'COMPLETED', verdict: 'NOT_PASSED' });
      makeSubmitted(files);
      fixture.detectChanges();

      expect(nativeText()).toContain('No aprobado');
    });

    it('shows the compile failure when the delivery does not compile', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'NO_COMPILE', verdict: null });
      makeSubmitted(files);
      fixture.detectChanges();

      expect(nativeText()).toContain('La entrega no compila');
    });

    it('shows the evaluation error when the runner could not evaluate', () => {
      serviceStub.result.hasValue = (): boolean => true;
      serviceStub.result.value = (): unknown => ({ status: 'ERROR', verdict: null });
      makeSubmitted(files);
      fixture.detectChanges();

      expect(nativeText()).toContain('No se pudo evaluar la entrega');
    });

    it('keeps evaluating and retrying on a transient result read failure', () => {
      vi.useFakeTimers();
      try {
        serviceStub.result.error = (): unknown => ({ status: 500 });
        makeSubmitted(files);
        fixture.detectChanges();

        expect(nativeText()).toContain('Evaluando tu entrega');

        vi.advanceTimersByTime(3000);

        expect(serviceStub.reloadResult).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('gives up and warns after exhausting the result retries', () => {
      vi.useFakeTimers();
      try {
        serviceStub.result.error = (): unknown => ({ status: 500 });
        makeSubmitted(files);
        fixture.detectChanges();

        vi.advanceTimersByTime(15 * 60 * 1000);
        fixture.detectChanges();

        expect(nativeText()).toContain('No pudimos obtener el resultado');
      } finally {
        vi.useRealTimers();
      }
    });

    it('does not poll nor render the panel while the attempt is still in progress', () => {
      makeReady(files);
      fixture.detectChanges();

      expect(serviceStub.startResultPolling).not.toHaveBeenCalled();
      expect(panel()).toBeNull();
    });

    it('keeps re-fetching the result while the evaluation is pending', () => {
      vi.useFakeTimers();
      try {
        serviceStub.result.hasValue = (): boolean => true;
        serviceStub.result.value = (): unknown => ({ status: 'PARTIAL_PENDING', verdict: null });
        makeSubmitted(files);
        fixture.detectChanges();

        vi.advanceTimersByTime(3000);

        expect(serviceStub.reloadResult).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('stops polling when a final status arrives', () => {
      vi.useFakeTimers();
      try {
        serviceStub.result.hasValue = (): boolean => true;
        serviceStub.result.value = (): unknown => ({ status: 'COMPLETED', verdict: 'PASSED' });
        makeSubmitted(files);
        fixture.detectChanges();

        vi.advanceTimersByTime(6000);

        expect(serviceStub.reloadResult).not.toHaveBeenCalled();
      } finally {
        vi.useRealTimers();
      }
    });
  });
});
