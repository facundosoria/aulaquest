import { describe, expect, it } from 'vitest';

import type { Activity, Section } from '../data-access/roadmap/roadmap.models';
import { hasRecoveryNode, isRecoveryNode, recoveryNodeOf } from './lives-recovery';

function node(id: string, livesPolicy?: Activity['livesPolicy']): Activity {
  return {
    id,
    name: id,
    type: 'theoretical-challenge',
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
    challengeId: 'challenge-1',
    livesPolicy,
  };
}

function unit(id: string, activities: Activity[]): Section {
  return { id, name: id, xpThreshold: 0, order: 1, activities };
}

describe('recoveryNodeOf', () => {
  it('answers nothing when the roadmap has no recovery node', () => {
    expect(recoveryNodeOf([unit('s-1', [node('a')])])).toBeNull();
    expect(hasRecoveryNode([unit('s-1', [node('a')])])).toBe(false);
  });

  it('prefers the recovery node of the unit the student is in', () => {
    const sections = [
      unit('s-1', [node('r-1', 'RECOVERY')]),
      unit('s-2', [node('r-2', 'RECOVERY')]),
    ];

    expect(recoveryNodeOf(sections, 's-2')).toEqual({ nodeId: 'r-2', sectionId: 's-2' });
    expect(recoveryNodeOf(sections, 's-1')).toEqual({ nodeId: 'r-1', sectionId: 's-1' });
    // Without a current unit, the roadmap order decides.
    expect(recoveryNodeOf(sections)).toEqual({ nodeId: 'r-1', sectionId: 's-1' });
  });

  it('ignores a recovery profile without a challenge: it cannot be taken', () => {
    const orphan: Activity = { ...node('r-1', 'RECOVERY'), challengeId: undefined };

    expect(recoveryNodeOf([unit('s-1', [orphan])])).toBeNull();
  });
});

describe('isRecoveryNode', () => {
  it('tells a recovery node from the others', () => {
    expect(isRecoveryNode(node('r', 'RECOVERY'))).toBe(true);
    expect(isRecoveryNode(node('a'))).toBe(false);
    expect(isRecoveryNode(node('s', 'STANDARD'))).toBe(false);
  });

  it('does not offer an empty recovery node as a way out', () => {
    const empty = { ...node('r', 'RECOVERY'), challengeId: undefined };
    expect(recoveryNodeOf([unit('s-1', [empty])])).toBeNull();
  });
});
