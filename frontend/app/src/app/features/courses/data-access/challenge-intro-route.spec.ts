import { describe, expect, it } from 'vitest';

import type { Activity, Section } from '../../roadmap/data-access/roadmap/roadmap.models';
import { challengeIntroQueryParams, introNodeOf, isChallengeNode } from './challenge-intro-route';

/** A challenge node of the course map. */
const node = (overrides: Partial<Activity> = {}): Activity =>
  ({
    id: 'node-1',
    name: 'Búsqueda binaria',
    type: 'practical-challenge',
    challengeId: 'challenge-1',
    ...overrides,
  }) as Activity;

/** A unit of the course map, with its zones. */
const unit = (id: string, activities: Activity[], subsections: Section[] = []): Section =>
  ({ id, name: id, order: 0, activities, subsections }) as unknown as Section;

describe('challengeIntroQueryParams', () => {
  it('carries the node, its unit and its lives policy', () => {
    expect(challengeIntroQueryParams(node({ livesPolicy: 'STANDARD' }), 'unit-1')).toMatchObject({
      nodeId: 'node-1',
      nodeType: 'practical-challenge',
      sectionId: 'unit-1',
      livesPolicy: 'STANDARD',
    });
  });

  it('keeps an override of zero: no free attempts is a real setting of the node', () => {
    const params = challengeIntroQueryParams(
      node({ allowedRetries: 0, timeLimitMinutes: 0, usesAi: false, aiRoles: [] }),
      'unit-1',
    );

    expect(params).toMatchObject({
      nodeAllowedRetries: 0,
      nodeTimeLimitMinutes: 0,
      nodeUsesAi: false,
      nodeAiRoles: '',
    });
  });

  it('sends null for every setting the node does not override, so a merge clears an old copy', () => {
    expect(challengeIntroQueryParams(node(), 'unit-1')).toEqual({
      nodeId: 'node-1',
      nodeType: 'practical-challenge',
      sectionId: 'unit-1',
      livesPolicy: null,
      nodeAllowedRetries: null,
      nodeTimeLimitMinutes: null,
      nodeUsesAi: null,
      nodeAiRoles: null,
      nodeAiMode: null,
      nodeAgentLevel: null,
      nodeDifficulty: null,
      itemEffects: null,
    });
  });

  it('carries the AI mode and agent level of the node, which the intro reads for its AI line', () => {
    expect(
      challengeIntroQueryParams(node({ aiMode: 'AGENT', agentLevel: 'AGENTIC' }), 'unit-1'),
    ).toMatchObject({ nodeAiMode: 'AGENT', nodeAgentLevel: 'AGENTIC' });
  });

  it('tells a node that allows no item effect apart from one that does not restrict them', () => {
    expect(challengeIntroQueryParams(node({ allowedItemEffects: [] }), 'unit-1')).toMatchObject({
      itemEffects: '',
    });
    expect(
      challengeIntroQueryParams(
        node({ allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'] }),
        'u',
      ),
    ).toMatchObject({ itemEffects: 'ABSORB_FAILURE,XP_MULTIPLIER' });
  });
});

describe('isChallengeNode', () => {
  it('takes the challenge and exam nodes that name a challenge', () => {
    expect(isChallengeNode(node())).toBe(true);
    expect(isChallengeNode(node({ type: 'theoretical-challenge' }))).toBe(true);
    expect(isChallengeNode(node({ type: 'boss' }))).toBe(true);
  });

  it('leaves out other nodes and a challenge node without its challenge', () => {
    expect(isChallengeNode(node({ type: 'theory' }))).toBe(false);
    expect(isChallengeNode(node({ challengeId: undefined }))).toBe(false);
  });
});

describe('introNodeOf', () => {
  it('finds the only node that opens the challenge, with the unit that holds it', () => {
    const found = node({ id: 'node-7' });
    const sections = [
      unit('unit-1', [node({ id: 'other', challengeId: 'challenge-2' })]),
      unit('unit-2', [found]),
    ];

    expect(introNodeOf(sections, 'challenge-1')).toEqual({ node: found, sectionId: 'unit-2' });
  });

  it('looks inside the zones of a unit, and names the zone', () => {
    const found = node({ id: 'node-7' });
    const sections = [unit('unit-1', [], [unit('zone-1', [found])])];

    expect(introNodeOf(sections, 'challenge-1')).toEqual({ node: found, sectionId: 'zone-1' });
  });

  it('answers null when the same challenge is in two units: it cannot tell which rules apply', () => {
    const sections = [
      unit('unit-1', [node({ id: 'node-1' })]),
      unit('unit-2', [node({ id: 'node-2' })]),
    ];

    expect(introNodeOf(sections, 'challenge-1')).toBeNull();
  });

  it('ignores the nodes hidden from the student, so a visible one is still found', () => {
    const visible = node({ id: 'visible' });
    const sections = [
      unit('unit-1', [
        node({ id: 'switched-off', available: false }),
        node({ id: 'archived', challengeUnavailable: true }),
        visible,
      ]),
    ];

    expect(introNodeOf(sections, 'challenge-1')).toEqual({ node: visible, sectionId: 'unit-1' });
  });

  it('answers null when the only node is hidden, or when no node opens the challenge', () => {
    expect(introNodeOf([unit('unit-1', [node({ available: false })])], 'challenge-1')).toBeNull();
    expect(introNodeOf([unit('unit-1', [node({ type: 'theory' })])], 'challenge-1')).toBeNull();
    expect(introNodeOf([], 'challenge-1')).toBeNull();
  });
});
