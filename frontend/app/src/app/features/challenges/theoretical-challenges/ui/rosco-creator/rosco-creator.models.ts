import { RoscoLetterMode } from '../../data-access/rosco.models';

/** The unsaved form fields for one letter of the Rosco. */
export interface RoscoLetterDraft {
  readonly letter: string;
  readonly enabled: boolean;
  readonly mode: RoscoLetterMode;
  readonly statement: string;
  readonly answersText: string;
}

/** Precomputed state and position for one letter on the Rosco wheel. */
export interface RoscoCreatorNodeView {
  readonly letter: string;
  readonly x: number;
  readonly y: number;
  readonly enabled: boolean;
  readonly isComplete: boolean;
  readonly isSelected: boolean;
}
