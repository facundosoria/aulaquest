import { describe, expect, it } from 'vitest';
import type {
  Activity,
  Connection,
  RuleGroup,
  Section,
} from '../data-access/roadmap/roadmap.models';
import { dependentsOf, requirersOf, ruleWithoutRequirement } from './node-requirers';

const node = (id: string, extra: Partial<Activity> = {}): Activity =>
  ({ id, name: `Nodo ${id}`, type: 'theoretical-challenge', ...extra }) as unknown as Activity;

const unit = (activities: Activity[], subsections: Section[] = []): Section =>
  ({ id: 'u1', name: 'Unidad 1', activities, subsections }) as unknown as Section;

const edge = (from: string, to: string): Connection => ({
  id: `${from}-${to}`,
  nodeOriginId: from,
  nodeDestinationId: to,
});

describe('ruleWithoutRequirement', () => {
  it('drops the node from the simple prerequisites and keeps the mode', () => {
    const b = node('b', { prerequisiteMode: 'OR' });

    const rule = ruleWithoutRequirement(b, [edge('a', 'b'), edge('c', 'b')], 'a');

    expect(rule).toEqual({ op: 'OR', operands: [{ elementId: 'c' }] });
  });

  it('leaves a rule with no requirements when the node was the only one', () => {
    const rule = ruleWithoutRequirement(node('b'), [edge('a', 'b')], 'a');

    expect(rule).toEqual({ op: 'AND', operands: [] });
  });

  it('takes the leaf out of a group of the rule and drops the group left empty', () => {
    const tree: RuleGroup = {
      op: 'AND',
      operands: [
        { elementId: 'c' },
        { op: 'OR', operands: [{ elementId: 'a' }] },
        { op: 'OR', operands: [{ elementId: 'a' }, { elementId: 'd' }] },
      ],
      minXp: 50,
    };
    const b = node('b', { rule: tree });

    const rule = ruleWithoutRequirement(b, [], 'a');

    // the XP the rule also asks for stays, and so does the group that still has a leaf
    expect(rule).toEqual({
      op: 'AND',
      operands: [{ elementId: 'c' }, { op: 'OR', operands: [{ elementId: 'd' }] }],
      minXp: 50,
    });
  });

  it('answers null when the node does not require it, so there is nothing to rewrite', () => {
    expect(ruleWithoutRequirement(node('b'), [edge('c', 'b')], 'a')).toBeNull();
    const grouped = node('b', {
      rule: { op: 'AND', operands: [{ op: 'OR', operands: [{ elementId: 'c' }] }] },
    });
    expect(ruleWithoutRequirement(grouped, [], 'a')).toBeNull();
  });
});

describe('requirersOf', () => {
  it('lists, in course order, who requires the node by a simple prerequisite or inside a group', () => {
    const grouped = node('d', {
      rule: { op: 'AND', operands: [{ op: 'OR', operands: [{ elementId: 'a' }] }] },
    });
    const sections = [unit([node('a'), node('b'), node('c'), grouped])];

    const found = requirersOf(sections, [edge('a', 'b'), edge('c', 'b')], 'a');

    expect(found.map(activity => activity.id)).toEqual(['b', 'd']);
  });

  it('also looks into the zones of a unit', () => {
    const zone = {
      id: 'z1',
      name: 'Zona',
      activities: [node('z')],
      subsections: [],
    } as unknown as Section;
    const sections = [unit([node('a')], [zone])];

    const found = requirersOf(sections, [edge('a', 'z')], 'a');

    expect(found.map(activity => activity.id)).toEqual(['z']);
  });

  it('does not count the wiring of the unit: START and END are never a requirement', () => {
    const start = { id: '__start', name: 'Inicio', type: undefined, activities: [] } as unknown;
    const sections = [
      unit([
        { ...(start as Activity), id: '__start' },
        node('a'),
        { ...(start as Activity), id: '__end' },
      ]),
    ];

    const found = requirersOf(sections, [edge('a', '__end'), edge('__start', 'a')], 'a');

    expect(found).toEqual([]);
  });

  it('is empty for a node nobody requires', () => {
    const sections = [unit([node('a'), node('b')])];

    expect(requirersOf(sections, [edge('b', 'a')], 'a')).toEqual([]);
  });
});

describe('dependentsOf', () => {
  const ruleUnit = (id: string, name: string, rule: RuleGroup): Section =>
    ({ id, name, activities: [], subsections: [], rule }) as unknown as Section;

  it('lists the nodes that require it, then the units whose rule names it as a node leaf', () => {
    const grouped = node('c', {
      rule: { op: 'AND', operands: [{ op: 'OR', operands: [{ elementId: 'a' }] }] },
    });
    const sections = [
      unit([node('a'), node('b'), grouped]),
      ruleUnit('u2', 'Unidad 2', {
        op: 'AND',
        operands: [{ elementId: 'a', elementType: 'NODE' }],
      }),
    ];

    const found = dependentsOf(sections, [edge('a', 'b')], 'a');

    expect(found).toEqual([
      { owner: 'node', id: 'b', name: 'Nodo b' },
      { owner: 'node', id: 'c', name: 'Nodo c' },
      { owner: 'section', id: 'u2', name: 'Unidad 2' },
    ]);
  });

  it('leaves out a unit whose rule names another unit, even with the same id as the node', () => {
    const sections = [
      unit([node('a')]),
      ruleUnit('u2', 'Unidad 2', { op: 'AND', operands: [{ elementId: 'a' }] }),
    ];

    const found = dependentsOf(sections, [], 'a');

    expect(found).toEqual([]);
  });

  it('is empty for a node nobody requires', () => {
    const sections = [unit([node('a'), node('b')])];

    expect(dependentsOf(sections, [edge('b', 'a')], 'a')).toEqual([]);
  });
});
