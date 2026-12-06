import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  RoscoAnswerState,
  RoscoLetterItem,
  RoscoLetterStatus,
  calculateRoscoNodePosition,
} from '../../data-access/rosco.models';

/**
 * Visual node representation for the circular wheel.
 */
export interface RoscoNodeView {
  readonly letter: string;
  readonly x: number;
  readonly y: number;
  readonly enabled: boolean;
  readonly status: RoscoLetterStatus;
  readonly isCurrent: boolean;
  readonly ariaLabel: string;
}

/**
 * Pure function computing positioned letter nodes for the rosco perimeter.
 */
export function computeRoscoNodes(
  letters: readonly RoscoLetterItem[],
  answers: Record<string, RoscoAnswerState>,
  currentIndex: number,
  finished: boolean,
  isTeacher: boolean,
): readonly RoscoNodeView[] {
  const total = letters.length;
  return letters.map((item, idx): RoscoNodeView => {
    const pos = calculateRoscoNodePosition(idx, total, 165, 200, 200);
    const isCurrent = idx === currentIndex && !finished;
    const ans = answers[item.letter];
    const status: RoscoLetterStatus = ans ? ans.status : 'PENDING';

    const statusDesc = isTeacher
      ? item.enabled
        ? 'Habilitada'
        : 'Excluida'
      : isCurrent
        ? 'En foco'
        : status === 'ANSWERED'
          ? 'Respondida'
          : status === 'PASSED'
            ? 'Pasapalabra'
            : 'Pendiente';

    return {
      letter: item.letter,
      x: pos.x,
      y: pos.y,
      enabled: item.enabled,
      status,
      isCurrent,
      ariaLabel: `Letra ${item.letter}, ${statusDesc}`,
    };
  });
}

/**
 * Presentational component rendering the 360-degree trigonometric wheel for El Rosco (HU75).
 * Operates in both student arena mode and teacher designer/preview mode.
 */
@Component({
  selector: 'app-rosco-wheel',
  imports: [],
  templateUrl: './rosco-wheel.component.html',
  styleUrl: './rosco-wheel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoscoWheelComponent {
  /** Active letters on the circular perimeter (typically 15 to 26). */
  readonly letters = input.required<readonly RoscoLetterItem[]>();

  /** Current student answer state by letter key. */
  readonly answers = input<Record<string, RoscoAnswerState>>({});

  /** Zero-based index of the currently active letter. */
  readonly currentIndex = input<number>(0);

  /** Whether the component is displayed inside the teacher editor/preview. */
  readonly isTeacher = input<boolean>(false);

  /** Visual layout format of the centerpiece. */
  readonly centerFormat = input<'hud-torneo' | 'radar-flotante'>('hud-torneo');

  /** Whether the challenge attempt is finalized. */
  readonly finished = input<boolean>(false);

  /** Emitted when a letter node is explicitly selected/clicked. */
  readonly letterSelected = output<number>();

  /** Currently selected letter item. */
  readonly currentLetter = computed<RoscoLetterItem | null>(() => {
    const list = this.letters();
    const idx = this.currentIndex();
    return list[idx] ?? null;
  });

  /** Mode label displayed inside the centerpiece HUD. */
  readonly modeLabel = computed<string>(() => {
    const item = this.currentLetter();
    if (!item) return '';
    return item.mode === 'STARTS_WITH' ? 'EMPIEZA CON' : 'CONTIENE';
  });

  /** Computed list of positioned nodes on the perimeter. */
  readonly nodes = computed<readonly RoscoNodeView[]>(() =>
    computeRoscoNodes(
      this.letters(),
      this.answers(),
      this.currentIndex(),
      this.finished(),
      this.isTeacher(),
    ),
  );

  /** Handles user click on a letter node. */
  onNodeClick(index: number): void {
    this.letterSelected.emit(index);
  }
}
