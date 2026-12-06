import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  SokobanAttemptState,
  SokobanDirection,
  SokobanLevel,
} from '../../data-access/sokoban.models';
import { SokobanBoardComponent } from './sokoban-board.component';

describe('SokobanBoardComponent', () => {
  const walls = [
    ...[0, 1, 2, 3].map(col => ({ row: 0, col })),
    ...[0, 1, 2, 3].map(col => ({ row: 3, col })),
  ];
  const level: SokobanLevel = {
    challengeId: 'c1',
    gridWidth: 4,
    gridHeight: 4,
    walls,
    playerStart: { row: 1, col: 1 },
    boxStart: { row: 1, col: 2 },
    goal: { row: 2, col: 3 },
    gates: [
      { id: 'g1', row: 1, col: 3, topic: 'Map', description: 'Use a Map.' },
      { id: 'g2', row: 2, col: 1, topic: 'Streams', description: 'Use a stream.' },
    ],
  };
  const attempt = (overrides: Partial<SokobanAttemptState> = {}): SokobanAttemptState => ({
    challengeId: 'c1',
    player: { row: 1, col: 1 },
    playerDir: 'down',
    box: { row: 1, col: 2 },
    unlockedGateIds: [],
    gatesResolved: 0,
    totalGates: 2,
    solved: false,
    score: 0,
    startedAt: '2026-10-16T00:00:00Z',
    ...overrides,
  });

  let fixture: ComponentFixture<SokobanBoardComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (state: SokobanAttemptState = attempt()): void => {
    fixture = TestBed.createComponent(SokobanBoardComponent);
    fixture.componentRef.setInput('level', level);
    fixture.componentRef.setInput('state', state);
    fixture.detectChanges();
  };
  const update = (state: SokobanAttemptState): void => {
    fixture.componentRef.setInput('state', state);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  describe('grid', () => {
    it('draws one tile per cell and sizes the board from the grid', () => {
      render();
      const board = host().querySelector<HTMLElement>('.board')!;

      expect(host().querySelectorAll('.tile').length).toBe(16);
      expect(board.style.getPropertyValue('--cols')).toBe('4');
      expect(board.style.getPropertyValue('--rows')).toBe('4');
    });

    it('draws the walls, the gates and the goal', () => {
      render();

      expect(host().querySelectorAll('.tile-wall').length).toBe(8);
      expect(host().querySelectorAll('.gate').length).toBe(2);
      expect(host().querySelectorAll('.goal').length).toBe(1);
    });

    it('alternates two floor shades to make the checkered pattern', () => {
      render();

      expect(host().querySelectorAll('.tile-floor-a').length).toBeGreaterThan(0);
      expect(host().querySelectorAll('.tile-floor-b').length).toBeGreaterThan(0);
    });

    it('marks a gate as locked or solved with its own shape, not only a color', () => {
      render(attempt({ unlockedGateIds: ['g2'], gatesResolved: 1 }));
      const locked = host().querySelectorAll('.gate-locked');
      const open = host().querySelectorAll('.gate-open');

      expect(locked.length).toBe(1);
      expect(open.length).toBe(1);
      expect(locked[0].querySelector('.lock-mark-dot')).not.toBeNull();
      expect(open[0].querySelector('.lock-mark-dot')).toBeNull();
      expect(open[0].querySelector('.lock-mark')).not.toBeNull();
    });
  });

  describe('sprites', () => {
    it('places the player and the box where the server says', () => {
      render(attempt({ player: { row: 2, col: 2 }, box: { row: 1, col: 3 } }));
      const player = host().querySelector<HTMLElement>('.sprite-player')!;
      const box = host().querySelector<HTMLElement>('.sprite-box')!;

      expect(player.style.getPropertyValue('--row')).toBe('2');
      expect(player.style.getPropertyValue('--col')).toBe('2');
      expect(box.style.getPropertyValue('--row')).toBe('1');
      expect(box.style.getPropertyValue('--col')).toBe('3');
    });

    it('turns the player to face the direction it moved, always the short way round', () => {
      render();
      const expected: [SokobanDirection, number][] = [
        ['left', 90],
        ['up', 180],
        ['right', 270],
        ['down', 360],
      ];

      for (const [direction, degrees] of expected) {
        update(attempt({ playerDir: direction }));
        expect(fixture.componentInstance.rotation()).toBe(degrees);
      }
    });

    it('does not spin back when it turns to the opposite side', () => {
      render(attempt({ playerDir: 'left' }));

      update(attempt({ playerDir: 'right' }));

      expect(Math.abs(fixture.componentInstance.rotation() - 90)).toBe(180);
    });

    describe('animations', () => {
      beforeEach(() => vi.useFakeTimers());
      afterEach(() => vi.useRealTimers());

      it('makes the player walk for a moment after a step, not on the first render', () => {
        render();
        expect(fixture.componentInstance.walking()).toBe(false);

        update(attempt({ player: { row: 1, col: 2 } }));
        expect(fixture.componentInstance.walking()).toBe(true);
        expect(host().querySelector('.sprite-walking')).not.toBeNull();

        vi.advanceTimersByTime(300);
        expect(fixture.componentInstance.walking()).toBe(false);
      });

      it('bumps the box when it is pushed', () => {
        render();

        update(attempt({ box: { row: 1, col: 3 } }));
        expect(fixture.componentInstance.bumped()).toBe(true);

        vi.advanceTimersByTime(300);
        expect(fixture.componentInstance.bumped()).toBe(false);
      });

      it('stays still when the state did not change position', () => {
        render();

        update(attempt({ playerDir: 'left' }));

        expect(fixture.componentInstance.walking()).toBe(false);
        expect(fixture.componentInstance.bumped()).toBe(false);
      });
    });
  });

  describe('accessibility', () => {
    it('is a labelled group described by a text that tells where everything is', () => {
      render();
      const board = host().querySelector('.board')!;
      const description = host().querySelector(`#${board.getAttribute('aria-describedby')}`)!;

      expect(board.getAttribute('role')).toBe('group');
      expect(board.getAttribute('aria-label')).toBe('Tablero del depósito');
      expect(description.textContent).toContain('fila 2, columna 2');
      expect(description.textContent).toContain('flechas del teclado');
      expect(description.textContent).toContain('0 de 2');
    });

    it('hides the drawing from assistive technology and announces the position politely', () => {
      render(attempt({ player: { row: 2, col: 2 } }));
      const live = host().querySelector('[aria-live="polite"]')!;

      expect(host().querySelector('.stage')!.getAttribute('aria-hidden')).toBe('true');
      expect(live.textContent).toContain('fila 3, columna 3');
    });

    it('describes the overlay slot outside the hidden drawing', () => {
      render();

      expect(host().querySelector('.overlay')!.closest('[aria-hidden="true"]')).toBeNull();
    });
  });
});
