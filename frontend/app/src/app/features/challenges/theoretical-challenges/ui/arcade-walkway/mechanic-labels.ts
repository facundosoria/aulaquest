import { StudentQuestion } from '../../data-access/student-attempt.models';

import { stationOf } from './walkway-stations';

/**
 * The mechanics a question can get in the arcade scene, plus the dialog. The professor reads
 * `arcadeAssets.mechanic.<key>.label` and `.hint` for each one.
 */
export type MechanicKey =
  | 'DOORS'
  | 'BRIDGE'
  | 'SCROLLS'
  | 'DELIVERY'
  | 'TYPEWRITER'
  | 'CALCULATOR'
  | 'LECTERN'
  | 'CLOZE'
  | 'DIALOG';

/**
 * The mechanic a question gets in the arcade scene: the one its station
 * takes, or the dialog when no mechanic fits it.
 * @param question the question, with the payload it has
 * @returns the mechanic key
 */
export const mechanicOf = (question: StudentQuestion): MechanicKey =>
  stationOf(question)?.mechanic ?? 'DIALOG';
