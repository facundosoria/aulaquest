import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import {
  SokobanGameStore,
  SokobanLogEntry,
  SokobanPendingGate,
  SokobanPhase,
} from '../../data-access/sokoban-game.store';
import { SokobanAttemptState, SokobanLevel } from '../../data-access/sokoban.models';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { SokobanPlayPageComponent } from './sokoban-play-page.component';

describe('SokobanPlayPageComponent', () => {
  const level: SokobanLevel = {
    challengeId: 'c1',
    gridWidth: 4,
    gridHeight: 4,
    walls: [],
    playerStart: { row: 1, col: 1 },
    boxStart: { row: 1, col: 2 },
    goal: { row: 2, col: 3 },
    gates: [{ id: 'g1', row: 1, col: 3, topic: 'Map', description: 'Use a Map.' }],
  };
  const attempt = (overrides: Partial<SokobanAttemptState> = {}): SokobanAttemptState => ({
    challengeId: 'c1',
    player: { row: 1, col: 1 },
    playerDir: 'down',
    box: { row: 1, col: 2 },
    unlockedGateIds: [],
    gatesResolved: 0,
    totalGates: 1,
    solved: false,
    score: 0,
    startedAt: '2026-10-16T00:00:00Z',
    ...overrides,
  });

  const store = {
    phase: signal<SokobanPhase>('ready'),
    level: signal<SokobanLevel | null>(level),
    attempt: signal<SokobanAttemptState | null>(attempt()),
    actionErrorKey: signal<string | null>(null),
    syncNoticeKey: signal<string | null>(null),
    busy: signal(false),
    overlayOpen: signal(false),
    pendingGate: signal<SokobanPendingGate | null>(null),
    gateSubmitting: signal(false),
    gateFeedback: signal<readonly string[]>([]),
    gateFailure: signal<null>(null),
    resetConfirmOpen: signal(false),
    justSolved: signal(false),
    events: signal<readonly SokobanLogEntry[]>([]),
    open: vi.fn(),
    move: vi.fn(),
    retry: vi.fn(),
    requestReset: vi.fn(),
    cancelReset: vi.fn(),
    confirmReset: vi.fn(),
    submitGate: vi.fn(),
    cancelGate: vi.fn(),
  };

  let fixture: ComponentFixture<SokobanPlayPageComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (): void => {
    fixture = TestBed.createComponent(SokobanPlayPageComponent);
    fixture.componentRef.setInput('challengeId', 'c1');
    fixture.detectChanges();
  };
  const press = (
    key: string,
    init: KeyboardEventInit = {},
    target: EventTarget = document,
  ): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
    target.dispatchEvent(event);
    return event;
  };

  beforeEach(() => {
    store.phase.set('ready');
    store.level.set(level);
    store.attempt.set(attempt());
    store.actionErrorKey.set(null);
    store.syncNoticeKey.set(null);
    store.overlayOpen.set(false);
    store.pendingGate.set(null);
    store.resetConfirmOpen.set(false);
    store.justSolved.set(false);
    store.events.set([]);
    [
      store.open,
      store.move,
      store.retry,
      store.requestReset,
      store.cancelReset,
      store.confirmReset,
      store.submitGate,
      store.cancelGate,
    ].forEach(fn => fn.mockClear());
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: CoursesService,
          useValue: {
            getCohortById: (): Observable<{ id: string; courseBaseName: string }> =>
              of({ id: 'c1', courseBaseName: 'Prog IV' }),
          },
        },
      ],
    });
    TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
    TestBed.overrideComponent(SokobanPlayPageComponent, {
      set: { providers: [{ provide: SokobanGameStore, useValue: store }] },
    });
  });

  it('opens the game of the challenge in the route', () => {
    render();

    expect(store.open).toHaveBeenCalledWith('c1');
  });

  describe('keyboard', () => {
    beforeEach(() => render());

    it('moves with the four arrow keys and keeps the page from scrolling', () => {
      const keys: [string, string][] = [
        ['ArrowUp', 'up'],
        ['ArrowDown', 'down'],
        ['ArrowLeft', 'left'],
        ['ArrowRight', 'right'],
      ];

      for (const [key, direction] of keys) {
        const event = press(key);
        expect(store.move.mock.lastCall).toEqual([direction]);
        expect(event.defaultPrevented).toBe(true);
      }
    });

    it('ignores any other key', () => {
      const event = press('a');

      expect(store.move).not.toHaveBeenCalled();
      expect(event.defaultPrevented).toBe(false);
    });

    it('leaves browser shortcuts alone', () => {
      press('ArrowLeft', { altKey: true });
      press('ArrowRight', { ctrlKey: true });
      press('ArrowUp', { shiftKey: true });
      press('ArrowDown', { metaKey: true });

      expect(store.move).not.toHaveBeenCalled();
    });

    it('does not move while the student is typing', () => {
      const input = document.createElement('input');
      document.body.appendChild(input);

      const event = press('ArrowLeft', {}, input);

      expect(store.move).not.toHaveBeenCalled();
      expect(event.defaultPrevented).toBe(false);
      input.remove();
    });

    it('does not move while typing in the code editor', () => {
      const editor = document.createElement('div');
      editor.className = 'monaco-editor';
      const inner = document.createElement('span');
      editor.appendChild(inner);
      document.body.appendChild(editor);

      press('ArrowLeft', {}, inner);

      expect(store.move).not.toHaveBeenCalled();
      editor.remove();
    });

    it('does not move while a popup is open', () => {
      store.overlayOpen.set(true);

      press('ArrowRight');

      expect(store.move).not.toHaveBeenCalled();
    });

    it('does not move, nor swallow the key, while the game is not ready', () => {
      store.phase.set('loading');

      const event = press('ArrowDown');

      expect(store.move).not.toHaveBeenCalled();
      expect(event.defaultPrevented).toBe(false);
    });
  });

  describe('touch pad', () => {
    beforeEach(() => render());

    it('moves with the direction the pad sends, like the arrow keys', () => {
      fixture.componentInstance.move('left');

      expect(store.move.mock.lastCall).toEqual(['left']);
    });

    it('does not move from the pad while a popup is open', () => {
      store.overlayOpen.set(true);

      fixture.componentInstance.move('up');

      expect(store.move).not.toHaveBeenCalled();
    });
  });

  describe('states', () => {
    it('shows the board and the side panel when ready', () => {
      render();

      expect(host().querySelector('app-sokoban-board')).not.toBeNull();
      expect(host().querySelector('app-sokoban-side-panel')).not.toBeNull();
      expect(host().querySelector('app-sokoban-victory')).toBeNull();
    });

    it('shows the victory over the board, not as another block, once solved', () => {
      store.attempt.set(attempt({ solved: true }));
      render();

      const victory = host().querySelector('app-sokoban-victory')!;
      expect(victory.closest('app-sokoban-board')).not.toBeNull();
    });

    it('starts a new game from the victory card without asking again', () => {
      store.attempt.set(attempt({ solved: true }));
      render();

      host().querySelector<HTMLElement>('app-sokoban-victory button')!.click();

      expect(store.confirmReset).toHaveBeenCalled();
    });

    it('shows a loading message while it loads', () => {
      store.phase.set('loading');
      render();

      expect(host().querySelector('generic-page-loading')!.textContent).toContain(
        'Cargando el depósito',
      );
      expect(host().querySelector('app-sokoban-board')).toBeNull();
      expect(host().querySelector('.play')!.getAttribute('aria-busy')).toBe('true');
    });

    it('tells the student the level is not ready when the professor did not configure it', () => {
      store.phase.set('not-configured');
      render();

      expect(host().textContent).toContain('Este desafío todavía no está listo');
    });

    it('offers to retry when it could not load', () => {
      store.phase.set('error');
      render();

      host().querySelector<HTMLElement>('generic-callout generic-button')!.click();

      expect(host().textContent).toContain('No se pudo cargar el juego');
      expect(store.retry).toHaveBeenCalled();
    });

    it('keeps a heading in the states without the side panel, so the page always has one', () => {
      store.phase.set('error');
      render();

      // The kit title is the page's heading: a div with role=heading + aria-level=1.
      expect(host().querySelector('h1, generic-title')!.textContent).toContain(
        'Depósito — Bloques de Código',
      );
    });

    it('shows the error of an action over the board', () => {
      store.actionErrorKey.set('sokoban.errors.move');
      render();

      expect(host().querySelector('.action-error')!.textContent).toContain(
        'No pudimos procesar tu movimiento',
      );
    });

    it('tells the student, on screen, that the game was synced with the server', () => {
      render();
      expect(host().querySelector('.sync-notice')).toBeNull();

      store.syncNoticeKey.set('sokoban.log.mismatch');
      fixture.detectChanges();

      expect(host().querySelector('.sync-notice')!.textContent).toContain(
        'sincronizamos tu partida',
      );
    });

    it('rains confetti only after winning in this visit', () => {
      render();
      expect(host().querySelector('app-confetti')).toBeNull();

      store.justSolved.set(true);
      fixture.detectChanges();

      expect(host().querySelector('app-confetti')).not.toBeNull();
    });
  });

  describe('announcements', () => {
    it('is silent until something happens', () => {
      render();

      expect(host().querySelector('.sr-only[role="status"]')!.textContent.trim()).toBe('');
    });

    it('announces the newest event, translated, in a polite live region', () => {
      store.events.set([
        {
          id: 2,
          kind: 'gate-ok',
          messageKey: 'sokoban.log.gateOk',
          params: { topic: 'Map' },
        },
        { id: 1, kind: 'start', messageKey: 'sokoban.log.started' },
      ]);
      render();
      const live = host().querySelector('.sr-only[role="status"]')!;

      expect(live.getAttribute('aria-live')).toBe('polite');
      expect(live.textContent).toContain('Bloque de Map resuelto.');
    });
  });

  describe('restart confirmation', () => {
    it('is closed unless asked for', () => {
      render();

      expect(host().querySelector('[role="alertdialog"]')).toBeNull();
    });

    it('asks with the destructive kit confirmation and a verb on the confirm button', () => {
      store.resetConfirmOpen.set(true);
      render();

      const dialog = host().querySelector('generic-confirm-modal [role="alertdialog"]')!;
      const buttons = dialog.querySelectorAll('button');
      expect(dialog.textContent).toContain('¿Reiniciar el nivel?');
      expect(buttons[0].textContent).toContain('Seguir jugando');
      expect(buttons[1].textContent).toContain('Reiniciar nivel');
      expect(buttons[1].classList).toContain('tpi-btn-danger');
    });

    it('restarts once confirmed and closes the confirmation first', () => {
      store.resetConfirmOpen.set(true);
      render();

      host().querySelectorAll<HTMLButtonElement>('generic-confirm-modal button')[1].click();

      expect(store.cancelReset).toHaveBeenCalled();
      expect(store.confirmReset).toHaveBeenCalledTimes(1);
    });

    it('keeps the game as it is when cancelled', () => {
      store.resetConfirmOpen.set(true);
      render();

      host().querySelectorAll<HTMLButtonElement>('generic-confirm-modal button')[0].click();

      expect(store.cancelReset).toHaveBeenCalled();
      expect(store.confirmReset).not.toHaveBeenCalled();
    });

    it('cancels when the modal is dismissed', () => {
      render();

      fixture.componentInstance.onResetOpenChange(false);

      expect(store.cancelReset).toHaveBeenCalled();
    });

    it('does nothing when the modal reports it opened', () => {
      render();

      fixture.componentInstance.onResetOpenChange(true);

      expect(store.cancelReset).not.toHaveBeenCalled();
    });
  });

  describe('breadcrumb hierarchy', () => {
    it('binds parent breadcrumb callback without catalog reference', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      render();

      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toBeNull();
    });
  });
});
