import { describe, expect, it } from 'vitest';

import type { Activity, Connection, Section } from '../data-access/roadmap/roadmap.models';
import {
  canBePrerequisite,
  canHavePrerequisites,
  prerequisitePolicy,
  type PrerequisiteRef,
} from './prerequisite-policy';

const nodeRef = (id: string): PrerequisiteRef => ({ kind: 'node', id });
const sectionRef = (id: string): PrerequisiteRef => ({ kind: 'section', id });
const activity = (id: string, extra: Partial<Activity> = {}): Activity => ({
  id,
  name: id,
  type: 'theory',
  isMandatory: true,
  allowedRetries: 0,
  positionX: 0,
  positionY: 0,
  ...extra,
});
const unit = (id: string, activities: Activity[], extra: Partial<Section> = {}): Section => ({
  id,
  name: id,
  order: 1,
  xpThreshold: 0,
  activities,
  ...extra,
});
const edge = (from: string, to: string): Connection => ({
  id: `${from}-${to}`,
  nodeOriginId: from,
  nodeDestinationId: to,
});

describe('canBePrerequisite', () => {
  it('only lets a mandatory, non-recovery, editable node block another one', () => {
    expect(canBePrerequisite(activity('a'))).toBe(true);
    expect(canBePrerequisite(activity('optional', { isMandatory: false }))).toBe(false);
    expect(
      canBePrerequisite(
        activity('recovery', { type: 'practical-challenge', livesPolicy: 'RECOVERY' }),
      ),
    ).toBe(false);
    expect(canBePrerequisite(activity('start', { boundary: 'start' }))).toBe(false);
  });
});

describe('prerequisitePolicy', () => {
  it('allows later nodes and nodes in other units without treating order as eligibility', () => {
    const sections = [unit('u1', [activity('a')]), unit('u2', [activity('b'), activity('c')])];
    const validate = prerequisitePolicy(sections, []);
    expect(validate(nodeRef('a'), nodeRef('c')).allowed).toBe(true);
    expect(validate(sectionRef('u1'), sectionRef('u2')).allowed).toBe(true);
    expect(prerequisitePolicy([...sections].reverse(), [])(nodeRef('a'), nodeRef('c'))).toEqual(
      validate(nodeRef('a'), nodeRef('c')),
    );
  });

  it('rejects optional content but permits eligible content under DEC-023', () => {
    const validate = prerequisitePolicy(
      [
        unit('u', [
          activity('owner'),
          activity('content'),
          activity('optional', { isMandatory: false }),
        ]),
      ],
      [],
    );
    expect(validate(nodeRef('owner'), nodeRef('content')).allowed).toBe(true);
    expect(validate(nodeRef('owner'), nodeRef('optional')).reasons).toEqual(['optional']);
  });

  it('rejects a life-recovery node as a prerequisite', () => {
    const validate = prerequisitePolicy(
      [
        unit('u', [
          activity('owner'),
          activity('recovery', {
            type: 'practical-challenge',
            livesPolicy: 'RECOVERY',
          }),
        ]),
      ],
      [],
    );

    expect(validate(nodeRef('owner'), nodeRef('recovery')).reasons).toEqual(['recovery']);
  });

  it('lets a life-recovery node require nothing, neither a node nor a unit', () => {
    const validate = prerequisitePolicy(
      [
        unit('u1', [activity('a')]),
        unit('u2', [
          activity('recovery', { type: 'practical-challenge', livesPolicy: 'RECOVERY' }),
        ]),
      ],
      [],
    );

    expect(validate(nodeRef('recovery'), nodeRef('a')).reasons).toEqual(['recoveryOwner']);
    expect(validate(nodeRef('recovery'), sectionRef('u1')).reasons).toEqual(['recoveryOwner']);
    expect(canHavePrerequisites({ livesPolicy: 'RECOVERY' })).toBe(false);
    expect(canHavePrerequisites({ livesPolicy: 'STANDARD' })).toBe(true);
  });

  it('reports missing references and self-links without relying on a UI filter', () => {
    const validate = prerequisitePolicy([unit('u', [activity('a')])], []);
    expect(validate(nodeRef('a'), nodeRef('gone')).reasons).toEqual(['missing']);
    expect(validate(nodeRef('gone'), nodeRef('a')).reasons).toEqual(['missing']);
    expect(validate(nodeRef('a'), nodeRef('a')).reasons).toEqual(['self']);
  });

  it('does not conflate a node id with the same id in another section identity', () => {
    const validate = prerequisitePolicy([unit('same', []), unit('other', [activity('same')])], []);
    expect(validate(nodeRef('same'), sectionRef('same')).allowed).toBe(true);
  });

  it('rejects indirect node cycles even across units', () => {
    const validate = prerequisitePolicy(
      [unit('u1', [activity('a')]), unit('u2', [activity('b'), activity('c')])],
      [edge('a', 'b'), edge('b', 'c')],
    );
    expect(validate(nodeRef('a'), nodeRef('c')).reasons).toEqual(['cycle']);
    expect(validate(nodeRef('c'), nodeRef('a')).allowed).toBe(true);
  });

  it('reads nested rule leaves even when graph projection is absent', () => {
    const validate = prerequisitePolicy(
      [
        unit('u', [
          activity('a'),
          activity('b', {
            rule: {
              op: 'AND',
              operands: [{ op: 'OR', operands: [{ elementId: 'a' }], minXp: 200 }],
            },
          }),
        ]),
      ],
      [],
    );
    expect(validate(nodeRef('a'), nodeRef('b')).reasons).toEqual(['cycle']);
  });

  it('uses the saved AST instead of stale projected edges', () => {
    const validate = prerequisitePolicy(
      [
        unit('u', [
          activity('a'),
          activity('b', {
            rule: { op: 'AND', operands: [] },
          }),
        ]),
      ],
      [edge('a', 'b')],
    );
    expect(validate(nodeRef('a'), nodeRef('b')).allowed).toBe(true);
  });

  it('detects section cycles instead of preventing every forward section reference', () => {
    const validate = prerequisitePolicy(
      [unit('u1', []), unit('u2', [], { prerequisiteSectionIds: ['u1'] })],
      [],
    );
    expect(validate(sectionRef('u1'), sectionRef('u2')).reasons).toEqual(['cycle']);
    expect(validate(sectionRef('u2'), sectionRef('u1')).allowed).toBe(true);
  });

  it('rejects ancestors and descendants at any nesting depth', () => {
    const inner = unit('inner', [activity('n')]);
    const child = unit('child', [], { subsections: [inner] });
    const validate = prerequisitePolicy([unit('root', [], { subsections: [child] })], []);
    expect(validate(nodeRef('n'), sectionRef('root')).reasons).toContain('containment');
    expect(validate(sectionRef('root'), sectionRef('inner')).reasons).toContain('containment');
    expect(validate(sectionRef('inner'), sectionRef('root')).reasons).toContain('containment');
  });

  it('detects mixed cycles through mandatory section completion dependencies', () => {
    const validate = prerequisitePolicy(
      [unit('u1', [activity('a')]), unit('u2', [activity('b')])],
      [edge('a', 'b')],
    );
    expect(validate(nodeRef('a'), sectionRef('u2')).reasons).toContain('cycle');
  });

  it('does not make an optional descendant a section completion dependency', () => {
    const validate = prerequisitePolicy(
      [unit('u1', [activity('a')]), unit('u2', [activity('b', { isMandatory: false })])],
      [edge('a', 'b')],
    );
    expect(validate(nodeRef('a'), sectionRef('u2')).allowed).toBe(true);
  });

  /**
   * A course where unit u4 requires u5 (flat list) and u5 holds n8 and the zone z5, with the
   * mandatory n9 and the optional n9o. u1 is unrelated. Completing u5 needs n8 and n9, and
   * anything inside u5 opens only once u5's own prerequisites are met.
   */
  const deadlockCourse = (): Section[] => [
    unit('u1', [activity('n1')]),
    unit('u4', [activity('n7')], { prerequisiteSectionIds: ['u5'] }),
    unit('u5', [activity('n8')], {
      subsections: [
        unit('z5', [activity('n9'), activity('n9o', { isMandatory: false })], {
          parentSectionId: 'u5',
        }),
      ],
    }),
  ];

  // Rule: what a unit holds opens only after the unit's prerequisites (unit gate), so a zone
  // cannot require a unit that waits for the zone's own parent. Source: requirements picker probe
  // «deadlock through containment». Given z5 inside u5 and u4 requiring u5, flat or by rule tree,
  // at any depth. When z5 (or a zone nested in it) asks for u4. Then it is refused as a cycle:
  // u5 needs n9, n9 waits for z5 to open, z5 would wait for u4, and u4 waits for u5.
  it('refuses a zone requiring a unit that waits for the zone parent (deadlock)', () => {
    expect(prerequisitePolicy(deadlockCourse(), [])(sectionRef('z5'), sectionRef('u4'))).toEqual({
      allowed: false,
      reasons: ['cycle'],
    });

    const inner = unit('inner', [activity('n')], { parentSectionId: 'z5' });
    const nested = prerequisitePolicy(
      [
        unit('u4', [], { rule: { op: 'AND', operands: [{ elementId: 'u5' }] } }),
        unit('u5', [], {
          subsections: [unit('z5', [], { parentSectionId: 'u5', subsections: [inner] })],
        }),
      ],
      [],
    );
    expect(nested(sectionRef('inner'), sectionRef('u4')).reasons).toEqual(['cycle']);
  });

  // Rule: a node opens only inside an open unit, so a node cannot require something that waits for
  // the unit around it. Source: the node-level equivalent of the same probe. Given n8 (in u5) and
  // n9 (in u5's zone), and n7 in u4, which requires u5. When n8 or n9 asks for n7. Then both are
  // refused as a cycle: n7 opens after u5, and u5 cannot be completed without n8 and n9.
  it('refuses a node requiring a node that opens only after the unit holding it (deadlock)', () => {
    const validate = prerequisitePolicy(deadlockCourse(), []);

    expect(validate(nodeRef('n9'), nodeRef('n7')).reasons).toEqual(['cycle']);
    expect(validate(nodeRef('n8'), nodeRef('n7')).reasons).toEqual(['cycle']);
    expect(validate(nodeRef('n9'), sectionRef('u4')).reasons).toEqual(['cycle']);
  });

  // Rule: the unit gate only refuses real deadlocks; containment keeps its own single reason.
  // Source: prerequisite policy (DEC-023, containment). Given the same course. When the saved
  // direction, an optional zone node, an unrelated unit and a unit/zone pair are checked. Then the
  // first three are allowed and the pair is refused for containment alone, not also as a cycle.
  it('keeps non-deadlocks allowed and containment a single reason under the unit gate', () => {
    const validate = prerequisitePolicy(deadlockCourse(), []);

    expect(validate(nodeRef('n7'), nodeRef('n9')).allowed).toBe(true);
    expect(validate(sectionRef('u4'), sectionRef('z5')).allowed).toBe(true);
    expect(validate(nodeRef('n9o'), sectionRef('u4')).allowed).toBe(true);
    expect(validate(sectionRef('z5'), sectionRef('u1')).allowed).toBe(true);
    expect(validate(sectionRef('u5'), sectionRef('z5')).reasons).toEqual(['containment']);
    expect(validate(sectionRef('z5'), sectionRef('u5')).reasons).toEqual(['containment']);
  });

  it('terminates for malformed cyclic parent metadata', () => {
    const validate = prerequisitePolicy(
      [
        unit('a', [], { parentSectionId: 'b' }),
        unit('b', [activity('n')], { parentSectionId: 'a' }),
      ],
      [],
    );
    expect(validate(nodeRef('n'), sectionRef('a')).reasons).toContain('containment');
  });
});

describe('mixed rule identities', () => {
  it('detects a cycle through a section rule requiring a node', () => {
    const sections = [
      unit('u1', [activity('a')]),
      unit('u2', [activity('b')], {
        rule: { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] },
      }),
    ];
    expect(prerequisitePolicy(sections, [])(nodeRef('a'), nodeRef('b')).reasons).toContain('cycle');
  });

  it('detects a cycle through a node rule requiring a section', () => {
    const sections = [
      unit('u1', [
        activity('a', {
          rule: { op: 'AND', operands: [{ elementId: 'u2', elementType: 'SECTION' }] },
        }),
      ]),
      unit('u2', [activity('b')]),
    ];
    expect(prerequisitePolicy(sections, [])(nodeRef('b'), nodeRef('a')).reasons).toContain('cycle');
  });

  it('rejects containment in either direction', () => {
    const validate = prerequisitePolicy([unit('u', [activity('a')])], []);
    expect(validate(sectionRef('u'), nodeRef('a')).reasons).toContain('containment');
    expect(validate(nodeRef('a'), sectionRef('u')).reasons).toContain('containment');
  });
});
