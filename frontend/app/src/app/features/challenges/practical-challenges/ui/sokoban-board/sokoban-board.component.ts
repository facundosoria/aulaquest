import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  SokobanAttemptState,
  SokobanCell,
  SokobanDirection,
  SokobanGate,
  SokobanLevel,
} from '../../data-access/sokoban.models';

/** What a tile of the grid is. */
type TileKind = 'wall' | 'floor' | 'goal' | 'gate';

/** One tile of the grid, resolved once per level or state change. */
interface BoardTile {
  readonly key: string;
  readonly kind: TileKind;
  /** Alternating shade of the floor, which draws the checkered pattern. */
  readonly shade: 'a' | 'b';
  readonly gate?: SokobanGate;
  readonly unlocked: boolean;
}

/**
 * Degrees (clockwise, as CSS rotates) the player turns from facing down. Turning a quarter
 * clockwise from down points to the left, so "right" is the quarter anticlockwise.
 */
const DIRECTION_ANGLE: Record<SokobanDirection, number> = {
  down: 0,
  left: 90,
  up: 180,
  right: 270,
};

/** How long the step and push animations last, in milliseconds. */
const STEP_ANIMATION_MS = 280;

let nextBoardId = 0;

const cellKey = (cell: SokobanCell): string => `${cell.row}:${cell.col}`;

/**
 * Presentational board of the Sokoban minigame, seen from above. It draws the
 * level and the state it is given and nothing else: it never decides whether a
 * move is possible. The grid scales with its container, so every position is
 * expressed as a fraction of the board.
 *
 * Locked gates carry a lock and stripes, solved gates a check, so the state
 * never depends on color alone. The visual stage is hidden from assistive
 * technology and replaced by a text description plus a polite announcement of
 * the player position.
 */
@Component({
  selector: 'app-sokoban-board',
  imports: [TPipe],
  templateUrl: './sokoban-board.component.html',
  styleUrl: './sokoban-board.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SokobanBoardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  /** Level to draw. */
  readonly level = input.required<SokobanLevel>();
  /** State returned by the server. */
  readonly state = input.required<SokobanAttemptState>();

  readonly descriptionId = `sokoban-board-description-${nextBoardId++}`;

  /** Accumulated rotation of the player, so a turn always takes the short way round. */
  readonly rotation = signal(0);
  /** The player just stepped: legs move for a moment. */
  readonly walking = signal(false);
  /** The box just moved: it gives a small bump. */
  readonly bumped = signal(false);

  private previousPlayer: SokobanCell | null = null;
  private previousBox: SokobanCell | null = null;
  private timers: ReturnType<typeof setTimeout>[] = [];

  readonly tiles = computed<readonly BoardTile[]>(() => {
    const level = this.level();
    const walls = new Set(level.walls.map(cellKey));
    const gates = new Map(level.gates.map(gate => [cellKey(gate), gate]));
    const unlocked = new Set(this.state().unlockedGateIds);
    const goal = cellKey(level.goal);
    const tiles: BoardTile[] = [];
    for (let row = 0; row < level.gridHeight; row++) {
      for (let col = 0; col < level.gridWidth; col++) {
        const key = cellKey({ row, col });
        const gate = gates.get(key);
        const kind: TileKind = walls.has(key)
          ? 'wall'
          : gate
            ? 'gate'
            : key === goal
              ? 'goal'
              : 'floor';
        tiles.push({
          key,
          kind,
          shade: (row + col) % 2 === 0 ? 'a' : 'b',
          gate,
          unlocked: gate ? unlocked.has(gate.id) : false,
        });
      }
    }
    return tiles;
  });

  /** Text alternative of the whole board, read once when the screen reader reaches it. */
  readonly description = computed(() => {
    this.i18n.lang();
    const level = this.level();
    const state = this.state();
    return this.i18n.t('sokoban.board.description', {
      cols: level.gridWidth,
      rows: level.gridHeight,
      playerRow: state.player.row + 1,
      playerCol: state.player.col + 1,
      direction: this.i18n.t(`sokoban.directions.${state.playerDir}`),
      boxRow: state.box.row + 1,
      boxCol: state.box.col + 1,
      goalRow: level.goal.row + 1,
      goalCol: level.goal.col + 1,
      resolved: state.gatesResolved,
      total: state.totalGates,
    });
  });

  /** Short announcement after each step, so a screen reader user hears where they are. */
  readonly positionAnnouncement = computed(() => {
    this.i18n.lang();
    const { player } = this.state();
    return this.i18n.t('sokoban.board.playerAt', { row: player.row + 1, col: player.col + 1 });
  });

  constructor() {
    effect(() => {
      const state = this.state();
      untracked(() => this.follow(state));
    });
    this.destroyRef.onDestroy(() => this.timers.forEach(clearTimeout));
  }

  /** Turns the player the short way and triggers the step and push animations. */
  private follow(state: SokobanAttemptState): void {
    this.rotation.update(current => this.turnTowards(current, DIRECTION_ANGLE[state.playerDir]));
    if (this.previousPlayer && !this.sameCell(this.previousPlayer, state.player)) {
      this.pulse(this.walking);
    }
    if (this.previousBox && !this.sameCell(this.previousBox, state.box)) {
      this.pulse(this.bumped);
    }
    this.previousPlayer = state.player;
    this.previousBox = state.box;
  }

  private turnTowards(current: number, target: number): number {
    const delta = ((((target - current) % 360) + 540) % 360) - 180;
    return current + delta;
  }

  private pulse(flag: ReturnType<typeof signal<boolean>>): void {
    flag.set(true);
    this.timers.push(setTimeout(() => flag.set(false), STEP_ANIMATION_MS));
  }

  private sameCell(a: SokobanCell, b: SokobanCell): boolean {
    return a.row === b.row && a.col === b.col;
  }
}
