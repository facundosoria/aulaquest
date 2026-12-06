import { describe, expect, it } from 'vitest';

import { CHECKLIST_CODES, levelFocusPath, setLevelOp } from './copilot.models';

describe('copilot levels (contract v1)', () => {
  it('writes one grade per set_levels operation, and leaves the other two out', () => {
    const op = setLevelOp('claridad', 'medium', {
      behavior: 'Explica algunos pasos.',
      example: 'Dice «el bucle recorre».',
    });
    expect(op).toEqual({
      op: 'set_levels',
      key: 'claridad',
      medium: { behavior: 'Explica algunos pasos.', example: 'Dice «el bucle recorre».' },
    });
    expect(op).not.toHaveProperty('low');
    expect(op).not.toHaveProperty('high');
  });

  it('names the focus path of a grade as the contract does', () => {
    expect(levelFocusPath('claridad', 'high')).toBe('dimensions[claridad].levels.high');
    expect(levelFocusPath('autonomia', 'low')).toBe('dimensions[autonomia].levels.low');
  });

  it('keeps LEVELS_ALL in the closed list of checklist codes, after CRITERIA_ALL', () => {
    expect(CHECKLIST_CODES.indexOf('LEVELS_ALL')).toBe(CHECKLIST_CODES.indexOf('CRITERIA_ALL') + 1);
  });
});
