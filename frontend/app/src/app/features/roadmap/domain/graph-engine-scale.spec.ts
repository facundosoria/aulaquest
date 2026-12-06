import { describe, expect, it } from 'vitest';

import type {
  Activity,
  Connection,
  RoadmapRelation,
  RuleGroup,
  Section,
} from '../data-access/roadmap/roadmap.models';
import { isEditableActivity, withSubsections } from '../data-access/roadmap/roadmap.models';
import {
  editorGraphEdgesOf,
  editorNodesOf,
  editorRelationsOf,
  savedNodeRuleOf,
} from './graph-editor-projection';
import { prerequisitePolicy } from './prerequisite-policy';
import {
  applyCandidateBatch,
  canvasVerdictOf,
  emptyRequirementDraft,
  requirementCanvasOf,
  requirementItemsOf,
} from './requirement-picker';
import { ruleLeaves } from './rule-tree';
import { nodeMoveViolations } from './semantic-move';

/**
 * Scale evidence for the shared prerequisite engine (graph-editor-requirements.md: "150-node graphs
 * must remain operable"). A synthetic course of 10 units × 15 editable nodes exercises every shape
 * the engine reads: optional nodes, nested AND/OR trees with a minimum XP, legacy edges, a long
 * dependency chain across every unit, nested subsections, unit rules, boundaries and informational
 * relations. Correctness is asserted first; the time budgets come after.
 *
 * Budgets are deliberately generous (6-90× what a Windows developer laptop measures, shown in
 * brackets) so a slow, shared CI runner does not flake, while a regression to one depth-first
 * search per candidate (≈0.5 s for the 150-owner sweep before the policy memoized reachability)
 * eats most of the margin and anything worse fails:
 * - one full node canvas < 50 ms (one picker open, cold) [≈8 ms];
 * - the canvas of all 150 owners < 2 s (150 picker opens back to back) [≈120 ms];
 * - the canvas of all 14 units and subsections < 250 ms [≈12 ms];
 * - one semantic move preflight < 200 ms (two policies plus every saved dependency) [≈2.5 ms];
 * - the editor projection (nodes, relations, drawable edges) < 50 ms [≈0.6 ms].
 */

const UNITS = 10;
const NODES_PER_UNIT = 15;
/** Nodes of a unit that live in its nested subsection (zone) for every third unit. */
const ZONED_FROM = 10;
/** Indexes of the optional nodes of each unit: never used as a prerequisite by the generator. */
const OPTIONAL = new Set([7, 13]);
/** Indexes that form the long chain: u0-0 → … → u0-4 → u1-0 → … → u9-4 (50 nodes). */
const CHAIN_LENGTH = 5;

const BUDGET_ONE_CANVAS_MS = 50;
const BUDGET_ALL_CANVASES_MS = 2000;
const BUDGET_UNIT_CANVASES_MS = 250;
const BUDGET_MOVE_MS = 200;
const BUDGET_PROJECTION_MS = 50;

interface ScaleGraph {
  readonly sections: Section[];
  readonly connections: Connection[];
  readonly relations: RoadmapRelation[];
  /** Ids of the long chain, prerequisite first. */
  readonly chain: string[];
  /** Every saved node dependency the generator wrote, as `prerequisite->owner`. */
  readonly requires: Set<string>;
}

const id = (unit: number, index: number): string => `n${unit}-${index}`;

function scaleGraph(): ScaleGraph {
  const connections: Connection[] = [];
  const relations: RoadmapRelation[] = [];
  const requires = new Set<string>();
  const chain: string[] = [];
  const edge = (from: string, to: string): void => {
    connections.push({ id: `${from}->${to}`, nodeOriginId: from, nodeDestinationId: to });
    requires.add(`${from}->${to}`);
  };
  const tree = (owner: string, rule: RuleGroup): RuleGroup => {
    ruleLeaves(rule).forEach(leaf => requires.add(`${leaf}->${owner}`));
    return rule;
  };
  const sections: Section[] = [];
  for (let u = 0; u < UNITS; u++) {
    const activities: Activity[] = [];
    for (let i = 0; i < NODES_PER_UNIT; i++) {
      const nodeId = id(u, i);
      const node: Activity = {
        id: nodeId,
        name: `Node ${u}.${i}`,
        type: i % 5 === 4 ? 'practical-challenge' : 'theory',
        isMandatory: !OPTIONAL.has(i),
        positionX: i * 10,
        positionY: u * 10,
      };
      if (i < CHAIN_LENGTH) {
        // Every dependency points from a lower (unit, index) to a higher one: the data is a DAG.
        const previous = chain.at(-1);
        if (previous) edge(previous, nodeId);
        chain.push(nodeId);
      } else if (i === 8) {
        node.rule = tree(nodeId, {
          op: 'AND',
          minXp: 50,
          operands: [
            { elementId: id(u, 5) },
            {
              op: 'OR',
              operands: [{ elementId: id(u, 6) }, { elementId: id(Math.max(0, u - 1), 9) }],
            },
          ],
        });
      } else if (i === 9) {
        node.rule = tree(nodeId, {
          op: 'OR',
          operands: [
            { elementId: id(u, 0) },
            { op: 'AND', operands: [{ elementId: id(u, 1) }, { elementId: id(u, 2) }] },
          ],
        });
      } else if (!OPTIONAL.has(i) && i > CHAIN_LENGTH) {
        edge(id(u, i - 1 === 7 ? 6 : i - 1), nodeId);
      }
      activities.push(node);
    }
    relations.push(
      {
        id: `rel-${u}`,
        sourceId: id(u, 3),
        targetId: id(u, 12),
        relationType: 'RELATED_TO',
        visible: true,
        affectsUnlock: false,
        element: 'node',
      },
      {
        // Parallel to a chain edge: the drawable edges collapse it, the relation list keeps it.
        id: `rec-${u}`,
        sourceId: id(u, 0),
        targetId: id(u, 1),
        relationType: 'RECOMMENDS',
        label: 'warm-up',
        visible: u % 2 === 0,
        affectsUnlock: false,
        element: 'node',
      },
    );
    const boundaries: Activity[] = [
      {
        id: `start-${u}`,
        name: 'Start',
        isMandatory: true,
        boundary: 'start',
        positionX: 0,
        positionY: 0,
      },
      {
        id: `end-${u}`,
        name: 'End',
        isMandatory: true,
        boundary: 'end',
        positionX: 0,
        positionY: 0,
      },
    ];
    const zoned = u % 3 === 0;
    const own = zoned ? activities.slice(0, ZONED_FROM) : activities;
    const section: Section = {
      id: `u${u}`,
      name: `Unit ${u}`,
      order: u,
      xpThreshold: 0,
      activities: [boundaries[0], ...own, boundaries[1]],
      ...(u > 0 ? { prerequisiteSectionIds: [`u${u - 1}`] } : {}),
      ...(zoned
        ? {
            subsections: [
              {
                id: `z${u}`,
                name: `Zone ${u}`,
                order: 0,
                xpThreshold: 0,
                parentSectionId: `u${u}`,
                activities: activities.slice(ZONED_FROM),
              },
            ],
          }
        : {}),
    };
    sections.push(section);
  }
  relations.push({
    id: 'rel-section',
    sourceId: 'u0',
    targetId: 'u1',
    relationType: 'RELATED_TO',
    visible: true,
    affectsUnlock: false,
    element: 'section',
  });
  return { sections, connections, relations, chain, requires };
}

function elapsed<T>(run: () => T): { value: T; ms: number } {
  const started = performance.now();
  const value = run();
  const ms = performance.now() - started;
  return { value, ms };
}

const editableIdsOf = (sections: readonly Section[]): string[] =>
  withSubsections(sections)
    .flatMap(section => section.activities)
    .filter(isEditableActivity)
    .map(node => node.id);

describe('graph engine at 150 nodes', () => {
  const graph = scaleGraph();
  const ids = editableIdsOf(graph.sections);

  it('generates 150 editable nodes in 10 units, with subsections and boundaries', () => {
    expect(ids).toHaveLength(UNITS * NODES_PER_UNIT);
    expect(new Set(ids).size).toBe(ids.length);
    expect(withSubsections(graph.sections)).toHaveLength(UNITS + 4);
    expect(graph.chain).toHaveLength(UNITS * CHAIN_LENGTH);
  });

  describe('correctness', () => {
    it('never offers the owner as its own candidate, for any of the 150 owners', () => {
      for (const ownerId of ids) {
        const canvas = requirementCanvasOf(graph.sections, 'node', ownerId, graph.connections)!;
        const items = requirementItemsOf(canvas);
        expect(items).toHaveLength(ids.length);
        const self = items.filter(item => item.id === ownerId);
        expect(self).toEqual([expect.objectContaining({ self: true, eligible: false })]);
        expect(items.some(item => item.eligible && item.id === ownerId)).toBe(false);
        expect(items.filter(item => item.self)).toHaveLength(1);
      }
    });

    it('refuses any later member of the chain as a prerequisite of an earlier one (cycle)', () => {
      const validate = prerequisitePolicy(graph.sections, graph.connections);
      const { chain } = graph;
      for (let earlier = 0; earlier < chain.length; earlier += 7) {
        for (let later = earlier + 1; later < chain.length; later++) {
          const verdict = validate(
            { kind: 'node', id: chain[earlier] },
            { kind: 'node', id: chain[later] },
          );
          expect(verdict.allowed).toBe(false);
          expect(verdict.reasons).toContain('cycle');
        }
      }
      // The other direction is the saved one: the head of the chain stays a valid prerequisite.
      expect(
        validate({ kind: 'node', id: chain.at(-1)! }, { kind: 'node', id: chain[0] }).allowed,
      ).toBe(true);
    });

    it('refuses optional nodes with their reason and accepts unrelated mandatory ones', () => {
      const canvas = requirementCanvasOf(graph.sections, 'node', id(9, 14), graph.connections)!;
      const verdictOf = canvasVerdictOf(canvas, 'node');
      expect(verdictOf(id(4, 7)).reasons).toContain('optional');
      expect(verdictOf(id(0, 13)).reasons).toContain('optional');
      expect(verdictOf(id(0, 14)).allowed).toBe(true);
      expect(verdictOf('ghost').reasons).toEqual(['missing']);
    });

    it('applies a batch of every eligible candidate at once and rejects a cyclic one', () => {
      const owner = graph.chain[20];
      const canvas = requirementCanvasOf(graph.sections, 'node', owner, graph.connections)!;
      const verdictOf = canvasVerdictOf(canvas, 'node');
      const eligible = requirementItemsOf(canvas)
        .filter(item => item.eligible)
        .map(item => item.id);
      expect(eligible.length).toBeGreaterThan(50);

      const { value: applied, ms } = elapsed(() =>
        applyCandidateBatch(emptyRequirementDraft(), eligible, 0, 'and', verdictOf),
      );
      expect(applied.ok && applied.added).toEqual(eligible);
      expect(ms).toBeLessThan(BUDGET_ONE_CANVAS_MS);

      const cyclic = applyCandidateBatch(
        emptyRequirementDraft(),
        [...eligible, graph.chain[21]],
        0,
        'or',
        verdictOf,
      );
      expect(cyclic).toEqual({
        ok: false,
        cause: 'rejected',
        rejected: [{ id: graph.chain[21], reasons: ['cycle'] }],
      });
    });

    it('lays nodes out deterministically, unaffected by unrelated data changes', () => {
      const layout = (sections: readonly Section[]): Map<string, string> =>
        new Map(editorNodesOf(sections).map(node => [node.id, `${node.x},${node.y}`]));
      const first = layout(graph.sections);
      expect(first.size).toBe(ids.length);
      expect(layout(scaleGraph().sections)).toEqual(first);
      expect(new Set(first.values()).size).toBe(first.size);

      const unrelated = graph.sections.map(section => ({
        ...section,
        name: `${section.name} renamed`,
        prerequisiteSectionIds: [],
        activities: section.activities.map(node => ({
          ...node,
          description: 'changed',
          positionX: node.positionX + 999,
          positionY: -node.positionY,
          rule: undefined,
        })),
      }));
      expect(layout(unrelated)).toEqual(first);
    });

    it('projects one requires edge per saved rule leaf, plus the informational relations', () => {
      const nodes = withSubsections(graph.sections)
        .flatMap(section => section.activities)
        .filter(isEditableActivity);
      const leaves = nodes.reduce(
        (sum, node) => sum + ruleLeaves(savedNodeRuleOf(node, graph.connections)).length,
        0,
      );
      const projected = editorRelationsOf(graph.sections, graph.connections, graph.relations);
      const requires = projected.filter(
        relation => relation.kind === 'requires' && relation.targetKind === 'node',
      );
      expect(requires).toHaveLength(leaves);
      expect(new Set(requires.map(r => `${r.sourceId}->${r.targetId}`))).toEqual(graph.requires);

      // Node informational relations only: the section-level one belongs to the unit editor.
      const info = projected.filter(relation => relation.kind === 'info');
      expect(info).toHaveLength(UNITS * 2);
      expect(new Set(projected.map(relation => relation.key)).size).toBe(projected.length);
      // The RECOMMENDS relations run parallel to a chain edge and collapse into it when drawn.
      expect(editorGraphEdgesOf(projected)).toHaveLength(
        leaves +
          UNITS +
          projected.filter(
            relation => relation.kind === 'requires' && relation.targetKind === 'section',
          ).length,
      );
    });

    it('keeps every saved dependency valid when nodes move across units and into zones', () => {
      // Rule: a move is valid when no saved dependency ends up waiting for itself.
      // Given: a loose node (index 14, outside the chain) of the first unit.
      // When: it moves into the zone of the last unit, or a loose node moves to the next unit.
      // Then: no saved dependency breaks.
      expect(nodeMoveViolations(graph.sections, graph.connections, id(0, 14), 'z9')).toEqual([]);
      expect(nodeMoveViolations(graph.sections, graph.connections, id(5, 14), 'u6')).toEqual([]);
      expect(nodeMoveViolations(graph.sections, graph.connections, id(6, 3), 'ghost')).toBeNull();
    });

    it('refuses a move that makes a unit wait for one of its own mandatory nodes', () => {
      // Rule: every node opens only after its unit opens, and a unit completes only after its
      // mandatory nodes (prerequisite policy, section gates).
      // Given: n6-3 requires n6-2, which opens only after u6, and u6 requires unit u5.
      // When: n6-3 moves into u5 as a mandatory node.
      // Then: u5 would wait for n6-3, which waits for u6, which waits for u5: a deadlock.
      const violations = nodeMoveViolations(graph.sections, graph.connections, id(6, 3), 'u5');
      expect(violations).not.toBeNull();
      expect(violations!.length).toBeGreaterThan(0);
    });
  });

  describe('time budgets', () => {
    it(`builds one full node canvas in under ${BUDGET_ONE_CANVAS_MS} ms`, () => {
      const { value, ms } = elapsed(() =>
        requirementCanvasOf(graph.sections, 'node', graph.chain.at(-1)!, graph.connections),
      );
      expect(value).not.toBeNull();
      expect(ms).toBeLessThan(BUDGET_ONE_CANVAS_MS);
    });

    it(`builds the canvas of all 150 owners in under ${BUDGET_ALL_CANVASES_MS} ms`, () => {
      const { value, ms } = elapsed(() =>
        ids.map(ownerId => requirementCanvasOf(graph.sections, 'node', ownerId, graph.connections)),
      );
      expect(value.every(canvas => canvas !== null)).toBe(true);
      expect(ms).toBeLessThan(BUDGET_ALL_CANVASES_MS);
    });

    it(`builds every unit canvas in under ${BUDGET_UNIT_CANVASES_MS} ms`, () => {
      const units = withSubsections(graph.sections).map(section => section.id);
      const { value, ms } = elapsed(() =>
        units.map(unitId =>
          requirementCanvasOf(graph.sections, 'section', unitId, graph.connections),
        ),
      );
      expect(value.every(canvas => canvas !== null)).toBe(true);
      expect(ms).toBeLessThan(BUDGET_UNIT_CANVASES_MS);
    });

    it(`preflights a semantic move in under ${BUDGET_MOVE_MS} ms`, () => {
      const { value, ms } = elapsed(() =>
        // A loose node: moving a chain node backwards into a later zone is a deadlock now.
        nodeMoveViolations(graph.sections, graph.connections, id(4, 14), 'z9'),
      );
      expect(value).toEqual([]);
      expect(ms).toBeLessThan(BUDGET_MOVE_MS);
    });

    it(`projects the editor graph in under ${BUDGET_PROJECTION_MS} ms`, () => {
      const { value, ms } = elapsed(() => {
        const nodes = editorNodesOf(graph.sections);
        const relations = editorRelationsOf(graph.sections, graph.connections, graph.relations);
        return { nodes, edges: editorGraphEdgesOf(relations) };
      });
      expect(value.nodes).toHaveLength(ids.length);
      expect(value.edges.length).toBeGreaterThan(0);
      expect(ms).toBeLessThan(BUDGET_PROJECTION_MS);
    });
  });
});
