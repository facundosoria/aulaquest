import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import { SokobanApiService } from './sokoban-api.service';
import { SOKOBAN_LOG_LIMIT, SokobanGameStore } from './sokoban-game.store';
import { SokobanAttemptState, SokobanGateAttemptResult, SokobanLevel } from './sokoban.models';

describe('SokobanGameStore', () => {
  const level: SokobanLevel = {
    challengeId: 'c1',
    gridWidth: 8,
    gridHeight: 6,
    walls: [],
    playerStart: { row: 2, col: 1 },
    boxStart: { row: 2, col: 3 },
    goal: { row: 4, col: 5 },
    gates: [{ id: 'g1', row: 3, col: 2, topic: 'Map', description: 'Use a Map.' }],
  };

  const attempt = (overrides: Partial<SokobanAttemptState> = {}): SokobanAttemptState => ({
    challengeId: 'c1',
    player: { row: 2, col: 1 },
    playerDir: 'down',
    box: { row: 2, col: 3 },
    unlockedGateIds: [],
    gatesResolved: 0,
    totalGates: 1,
    solved: false,
    score: 0,
    startedAt: '2026-10-16T00:00:00Z',
    ...overrides,
  });

  const problem = (slug: string, status: number): ApiError => {
    const body: ProblemDetails = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status,
      detail: 'detail',
      instance: '',
      requestId: 'req-1',
    };
    return new ApiError(body, null);
  };

  const levelValue = signal<SokobanLevel | undefined>(undefined);
  const levelError = signal<unknown>(undefined);
  const reloadLevel = vi.fn();
  const httpStub = {
    resource: (): object => ({
      hasValue: (): boolean => levelValue() !== undefined,
      value: (): SokobanLevel | undefined => levelValue(),
      error: (): unknown => levelError(),
      reload: reloadLevel,
    }),
  };

  const api = {
    start: vi.fn(),
    move: vi.fn(),
    attemptGate: vi.fn(),
    reset: vi.fn(),
  };

  let store: SokobanGameStore;

  const openReady = (initial: SokobanAttemptState = attempt()): void => {
    api.start.mockReturnValue(of(initial));
    store.open('c1');
    levelValue.set(level);
    TestBed.tick();
  };

  const logKeys = (): string[] => store.events().map(entry => entry.messageKey);

  beforeEach(() => {
    levelValue.set(undefined);
    levelError.set(undefined);
    reloadLevel.mockClear();
    Object.values(api).forEach(fn => fn.mockReset());
    TestBed.configureTestingModule({
      providers: [
        SokobanGameStore,
        { provide: HttpGenericService, useValue: httpStub },
        { provide: SokobanApiService, useValue: api },
      ],
    });
    store = TestBed.inject(SokobanGameStore);
  });

  describe('loading', () => {
    it('is loading until the level and the attempt are known', () => {
      store.open('c1');

      expect(store.phase()).toBe('loading');
      expect(api.start).not.toHaveBeenCalled();
    });

    it('starts the attempt once the level is there and becomes ready', () => {
      openReady();

      expect(api.start).toHaveBeenCalledWith('c1');
      expect(store.phase()).toBe('ready');
      expect(store.attempt()?.player).toEqual({ row: 2, col: 1 });
      expect(logKeys()).toEqual(['sokoban.log.started']);
    });

    it('says the game was resumed when gates were already solved', () => {
      openReady(attempt({ gatesResolved: 1, unlockedGateIds: ['g1'] }));

      expect(logKeys()).toEqual(['sokoban.log.resumed']);
      expect(store.unlockedGateIds().has('g1')).toBe(true);
    });

    it('starts the attempt only once', () => {
      openReady();
      TestBed.tick();

      expect(api.start).toHaveBeenCalledTimes(1);
    });

    it('reports a level that was never configured', () => {
      store.open('c1');
      levelError.set(problem('sokoban-level-not-configured', 404));

      expect(store.phase()).toBe('not-configured');
    });

    it('reports any other level failure as an error and retries by reloading the level', () => {
      store.open('c1');
      levelError.set(new Error('network'));

      expect(store.phase()).toBe('error');

      store.retry();

      expect(reloadLevel).toHaveBeenCalledTimes(1);
    });

    it('reports a failed start and retries it', () => {
      api.start.mockReturnValueOnce(throwError(() => problem('challenge-not-found', 404)));
      store.open('c1');
      levelValue.set(level);
      TestBed.tick();

      expect(store.phase()).toBe('error');

      api.start.mockReturnValue(of(attempt()));
      store.retry();

      expect(store.phase()).toBe('ready');
    });

    it('reports a start that answers the level is not configured', () => {
      api.start.mockReturnValue(throwError(() => problem('sokoban-level-not-configured', 404)));
      store.open('c1');
      levelValue.set(level);
      TestBed.tick();

      expect(store.phase()).toBe('not-configured');
    });

    it('forgets the previous game when another challenge is opened', () => {
      openReady();

      store.open('c2');

      expect(store.attempt()).toBeNull();
      expect(store.events()).toEqual([]);
    });
  });

  describe('moving', () => {
    it('sends the direction and renders the state the server returned', () => {
      openReady();
      const after = attempt({ player: { row: 2, col: 2 }, playerDir: 'right' });
      api.move.mockReturnValue(of(after));

      store.move('right');

      expect(api.move).toHaveBeenCalledWith('c1', 'right');
      expect(store.attempt()).toEqual(after);
      expect(store.busy()).toBe(false);
    });

    it('logs a wall when the player did not move', () => {
      openReady();
      api.move.mockReturnValue(of(attempt({ playerDir: 'up' })));

      store.move('up');

      expect(logKeys()[0]).toBe('sokoban.log.wall');
    });

    it('logs a stuck box when the box was straight ahead and nothing moved', () => {
      openReady(attempt({ player: { row: 2, col: 2 } }));
      api.move.mockReturnValue(of(attempt({ player: { row: 2, col: 2 }, playerDir: 'right' })));

      store.move('right');

      expect(logKeys()[0]).toBe('sokoban.log.boxStuck');
    });

    it('opens the snippet popup when a locked gate stops the move', () => {
      openReady();
      const blocked = { id: 'g1', topic: 'Map', description: 'Use a Map.' };
      api.move.mockReturnValue(of(attempt({ playerDir: 'down', blockedByGate: blocked })));

      store.move('down');

      expect(store.pendingGate()).toEqual({ gate: blocked, direction: 'down' });
      expect(store.attempt()?.blockedByGate).toBeUndefined();
      expect(store.overlayOpen()).toBe(true);
      expect(logKeys()[0]).toBe('sokoban.log.blocked');
    });

    it('celebrates when the box reaches the goal', () => {
      openReady();
      api.move.mockReturnValue(of(attempt({ solved: true, box: { row: 4, col: 5 } })));

      store.move('right');

      expect(store.solved()).toBe(true);
      expect(store.justSolved()).toBe(true);
      expect(logKeys()[0]).toBe('sokoban.log.win');
    });

    it('ignores a key while a request is in flight', () => {
      openReady();
      api.move.mockReturnValue(new Subject<SokobanAttemptState>());

      store.move('right');
      store.move('left');

      expect(api.move).toHaveBeenCalledTimes(1);
      expect(store.busy()).toBe(true);
      expect(store.inputLocked()).toBe(true);
    });

    it('ignores moves while a popup is open and once the level is solved', () => {
      openReady();
      store.requestReset();
      store.move('right');
      store.cancelReset();
      store.attempt.set(attempt({ solved: true }));
      store.move('right');

      expect(api.move).not.toHaveBeenCalled();
    });

    it('shows an error and unlocks the input when the move fails', () => {
      openReady();
      api.move.mockReturnValue(throwError(() => new Error('boom')));

      store.move('right');

      expect(store.actionErrorKey()).toBe('sokoban.errors.move');
      expect(store.busy()).toBe(false);
      expect(logKeys()[0]).toBe('sokoban.errors.move');
    });

    it('clears the previous error on the next successful move', () => {
      openReady();
      api.move.mockReturnValueOnce(throwError(() => new Error('boom')));
      store.move('right');
      api.move.mockReturnValue(of(attempt({ player: { row: 2, col: 2 } })));

      store.move('right');

      expect(store.actionErrorKey()).toBeNull();
    });

    it('keeps the log to its limit, newest first', () => {
      openReady();
      api.move.mockReturnValue(of(attempt()));

      for (let step = 0; step < SOKOBAN_LOG_LIMIT + 5; step++) store.move('up');

      expect(store.events().length).toBe(SOKOBAN_LOG_LIMIT);
      expect(store.events()[0].id).toBeGreaterThan(store.events()[1].id);
    });
  });

  describe('gates', () => {
    const blocked = { id: 'g1', topic: 'Map', description: 'Use a Map.' };

    const openGate = (): void => {
      openReady();
      api.move.mockReturnValue(of(attempt({ playerDir: 'down', blockedByGate: blocked })));
      store.move('down');
    };

    it('keeps the popup open with what is missing when the snippet is incomplete', () => {
      openGate();
      const failed: SokobanGateAttemptResult = {
        passed: false,
        failedChecks: ['Missing Map.Entry'],
      };
      api.attemptGate.mockReturnValue(of(failed));

      store.submitGate('new HashMap');

      expect(api.attemptGate).toHaveBeenCalledWith('c1', 'g1', {
        code: 'new HashMap',
        direction: 'down',
      });
      expect(store.pendingGate()).not.toBeNull();
      expect(store.gateFeedback()).toEqual(['Missing Map.Entry']);
      expect(store.gateSubmitting()).toBe(false);
      expect(logKeys()[0]).toBe('sokoban.log.gateFail');
    });

    it('applies the state of a passed gate and closes the popup', () => {
      openGate();
      const after = attempt({
        player: { row: 3, col: 2 },
        unlockedGateIds: ['g1'],
        gatesResolved: 1,
      });
      api.attemptGate.mockReturnValue(of({ passed: true, failedChecks: [], state: after }));

      store.submitGate('code');

      expect(store.attempt()).toEqual(after);
      expect(store.pendingGate()).toBeNull();
      expect(store.gateFeedback()).toEqual([]);
      expect(logKeys()[0]).toBe('sokoban.log.gateOk');
    });

    it('celebrates when the gate that passed also put the box on the goal', () => {
      openGate();
      const after = attempt({ solved: true, unlockedGateIds: ['g1'], gatesResolved: 1 });
      api.attemptGate.mockReturnValue(of({ passed: true, failedChecks: [], state: after }));

      store.submitGate('code');

      expect(store.justSolved()).toBe(true);
      expect(logKeys()[0]).toBe('sokoban.log.win');
    });

    it('sends one snippet at a time', () => {
      openGate();
      api.attemptGate.mockReturnValue(new Subject<SokobanGateAttemptResult>());

      store.submitGate('a');
      store.submitGate('b');

      expect(api.attemptGate).toHaveBeenCalledTimes(1);
      expect(store.gateSubmitting()).toBe(true);
    });

    it('cannot be dismissed while the snippet is being checked', () => {
      openGate();
      api.attemptGate.mockReturnValue(new Subject<SokobanGateAttemptResult>());
      store.submitGate('a');

      store.cancelGate();

      expect(store.pendingGate()).not.toBeNull();
    });

    it('closes the popup without sending anything when cancelled', () => {
      openGate();

      store.cancelGate();

      expect(store.pendingGate()).toBeNull();
      expect(api.attemptGate).not.toHaveBeenCalled();
    });

    it('takes the position of the server when the direction does not reach the gate', () => {
      openGate();
      api.attemptGate.mockReturnValue(throwError(() => problem('gate-position-mismatch', 409)));
      const synced = attempt({ player: { row: 1, col: 1 } });
      api.start.mockReturnValue(of(synced));

      store.submitGate('code');

      expect(store.pendingGate()).toBeNull();
      expect(store.attempt()).toEqual(synced);
      expect(logKeys()).toContain('sokoban.log.mismatch');
      expect(store.busy()).toBe(false);
    });

    it('leaves a visible notice that the game was synced, and clears it on the next move', () => {
      openGate();
      api.attemptGate.mockReturnValue(throwError(() => problem('gate-position-mismatch', 409)));
      api.start.mockReturnValue(of(attempt({ player: { row: 1, col: 1 } })));

      store.submitGate('code');

      expect(store.syncNoticeKey()).toBe('sokoban.log.mismatch');

      api.move.mockReturnValue(of(attempt({ player: { row: 1, col: 2 } })));
      store.move('right');

      expect(store.syncNoticeKey()).toBeNull();
    });

    it('explains a snippet the server refused and keeps the popup open', () => {
      openGate();
      api.attemptGate.mockReturnValue(throwError(() => problem('invalid-gate-attempt', 400)));

      store.submitGate('x'.repeat(10));

      expect(store.gateFailure()).toBe('invalid-attempt');
      expect(store.pendingGate()).not.toBeNull();
    });

    it('reports an unexpected failure inside the popup', () => {
      openGate();
      api.attemptGate.mockReturnValue(throwError(() => new Error('network')));

      store.submitGate('code');

      expect(store.gateFailure()).toBe('unknown');
      expect(store.gateSubmitting()).toBe(false);
    });
  });

  describe('restarting', () => {
    it('asks for confirmation first and can be cancelled', () => {
      openReady();

      store.requestReset();

      expect(store.resetConfirmOpen()).toBe(true);
      expect(api.reset).not.toHaveBeenCalled();

      store.cancelReset();

      expect(store.resetConfirmOpen()).toBe(false);
    });

    it('does not ask while a gate popup is open', () => {
      openReady();
      api.move.mockReturnValue(
        of(attempt({ blockedByGate: { id: 'g1', topic: 'Map', description: 'd' } })),
      );
      store.move('down');

      store.requestReset();

      expect(store.resetConfirmOpen()).toBe(false);
    });

    it('returns to the state the server resets to and forgets the victory', () => {
      openReady(attempt({ solved: true }));
      store.justSolved.set(true);
      const fresh = attempt();
      api.reset.mockReturnValue(of(fresh));

      store.confirmReset();

      expect(api.reset).toHaveBeenCalledWith('c1');
      expect(store.attempt()).toEqual(fresh);
      expect(store.justSolved()).toBe(false);
      expect(store.resetConfirmOpen()).toBe(false);
      expect(logKeys()[0]).toBe('sokoban.log.reset');
    });

    it('shows an error and closes the confirmation when the reset fails', () => {
      openReady();
      store.requestReset();
      api.reset.mockReturnValue(throwError(() => new Error('boom')));

      store.confirmReset();

      expect(store.actionErrorKey()).toBe('sokoban.errors.reset');
      expect(store.resetConfirmOpen()).toBe(false);
      expect(store.busy()).toBe(false);
    });
  });
});
