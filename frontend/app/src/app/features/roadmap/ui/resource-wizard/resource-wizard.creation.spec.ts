import { describe, expect, it } from 'vitest';

import type { Activity, Section } from '../../data-access/roadmap/roadmap.models';
import { flatRule } from '../../domain/rule-tree';
import {
  previousPrerequisiteOf,
  readingNodeFor,
  requirementGroupsOf,
  requirementRuleOf,
} from './resource-wizard.creation';
import type { RequirementDraft } from './resource-wizard.state';

function node(id: string, overrides: Partial<Activity> = {}): Activity {
  return { id, name: `Nodo ${id}`, type: 'theory', isMandatory: true, ...overrides } as Activity;
}

function unit(id: string, activities: Activity[], overrides: Partial<Section> = {}): Section {
  return {
    id,
    name: `Unidad ${id}`,
    xpThreshold: 0,
    order: 1,
    activities,
    ...overrides,
  };
}

const pick = (ids: string[]): RequirementDraft => ({ kind: 'pick', picked: ids });

describe('previousPrerequisiteOf', () => {
  it('is the last mandatory node of the unit that can be a prerequisite', () => {
    const current = unit('u1', [
      node('a'),
      node('b', { isMandatory: false }),
      node('c'),
      node('boundary', { type: undefined, boundary: 'end' }),
    ]);

    expect(previousPrerequisiteOf(current)?.id).toBe('c');
  });

  it('is undefined for a unit without nodes that can be required', () => {
    expect(previousPrerequisiteOf(unit('u1', []))).toBeUndefined();
    expect(
      previousPrerequisiteOf(unit('u1', [node('x', { livesPolicy: 'RECOVERY' })])),
    ).toBeUndefined();
  });
});

describe('requirementRuleOf', () => {
  it('follows the order of the unit with the previous resource, as one prerequisite', () => {
    const rule = requirementRuleOf({ kind: 'order', picked: [] }, node('c'));

    expect(rule).toEqual(flatRule('AND', ['c']));
  });

  it('has no rule to follow the order when the unit has no previous resource', () => {
    expect(requirementRuleOf({ kind: 'order', picked: [] }, undefined)).toBeUndefined();
  });

  it('has no rule for «Nada», whatever the unit holds', () => {
    expect(requirementRuleOf({ kind: 'none', picked: [] }, node('c'))).toBeUndefined();
    expect(requirementRuleOf({ kind: 'none', picked: ['x'] }, node('c'))).toBeUndefined();
  });

  it('requires every resource picked', () => {
    expect(requirementRuleOf(pick(['a', 'b']), node('c'))).toEqual(flatRule('AND', ['a', 'b']));
    expect(requirementRuleOf(pick([]), node('c'))).toBeUndefined();
  });
});

describe('requirementGroupsOf', () => {
  const sections = [
    unit('u1', [node('a'), node('b', { isMandatory: false })]),
    unit('u2', [node('c')]),
    unit('u3', [node('d')]),
  ];

  it('lists the resources that can be required unit by unit, marking the later ones', () => {
    const groups = requirementGroupsOf(sections, 'u2', 'más adelante');

    expect(groups.map(group => group.id)).toEqual(['u1', 'u2', 'u3']);
    expect(groups[0].options).toEqual([{ id: 'a', title: 'Nodo a', disabledReason: null }]);
    expect(groups[1].options).toEqual([{ id: 'c', title: 'Nodo c', disabledReason: null }]);
    expect(groups[2].options).toEqual([
      { id: 'd', title: 'Nodo d', disabledReason: 'más adelante' },
    ]);
  });

  it('drops the units with nothing to require', () => {
    const groups = requirementGroupsOf(
      [unit('u1', [node('a', { isMandatory: false })])],
      'u1',
      'x',
    );

    expect(groups).toEqual([]);
  });
});

describe('readingNodeFor', () => {
  it('creates a mandatory reading that reads its content, with the window it was given', () => {
    const node = readingNodeFor({
      title: '  Guía  ',
      description: ' Para practicar ',
      contentId: 'content-1',
      resourceUrl: 'https://example.com/guia',
      window: { availableFrom: '2026-11-20T03:00:00.000Z' },
    });

    expect(node).toEqual({
      name: '  Guía  ',
      type: 'theory',
      isMandatory: true,
      available: true,
      contentId: 'content-1',
      description: 'Para practicar',
      resourceUrl: 'https://example.com/guia',
      availableFrom: '2026-11-20T03:00:00.000Z',
    });
  });

  it('leaves out the description and the address when there are none', () => {
    const node = readingNodeFor({
      title: 'Apunte',
      description: '   ',
      contentId: 'content-2',
      window: {},
    });

    expect(node).not.toHaveProperty('description');
    expect(node).not.toHaveProperty('resourceUrl');
    expect(node).not.toHaveProperty('availableFrom');
  });
});
