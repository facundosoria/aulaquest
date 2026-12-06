import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { COURSE_SEED_ID } from '../mocks/seed';
import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import type { NewActivity, Roadmap, RuleGroup } from './roadmap.models';

/** A challenge node of a draft challenge, created not startable as the creation page asks. */
const DRAFT_NODE: NewActivity = {
  name: 'Recursión',
  type: 'theoretical-challenge',
  isMandatory: true,
  challengeId: 'ch-9',
  available: false,
};

function prerequisitesOf(roadmap: Roadmap, nodeId: string): string[] {
  return roadmap.connections.filter(c => c.nodeDestinationId === nodeId).map(c => c.nodeOriginId);
}

function nodeIdsOf(roadmap: Roadmap): string[] {
  return roadmap.sections.flatMap(section => section.activities).map(activity => activity.id);
}

/**
 * The in-memory roadmap saves the rule of a create with the node, like `tpi-roadmap` does in one
 * transaction: the screens that test against it see the node born with its prerequisites, and a
 * refused rule leaves no node behind.
 */
describe('InMemoryRoadmapAdapter creating a node with its rule', () => {
  let adapter: InMemoryRoadmapAdapter;
  let seed: Roadmap;
  let unitId: string;
  let firstId: string;
  let secondId: string;
  let thirdId: string;

  beforeEach(async () => {
    localStorage.clear();
    adapter = new InMemoryRoadmapAdapter();
    seed = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
    unitId = seed.sections[0].id;
    [firstId, secondId, thirdId] = nodeIdsOf(seed);
  });

  afterEach(() => {
    localStorage.clear();
  });

  async function roadmap(): Promise<Roadmap> {
    return firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
  }

  describe('with a rule', () => {
    it('creates the node with its prerequisites in the same call', async () => {
      const rule: RuleGroup = {
        op: 'OR',
        operands: [{ elementId: firstId }, { elementId: secondId }],
      };

      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE, undefined, rule),
      );

      const after = await roadmap();
      expect(prerequisitesOf(after, created.id).sort()).toEqual([firstId, secondId].sort());
      expect(created.prerequisiteMode).toBe('OR');
    });

    it('keeps what the create asked for, like the node being not startable', async () => {
      const rule: RuleGroup = { op: 'AND', operands: [{ elementId: firstId }] };

      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE, undefined, rule),
      );

      expect(created).toMatchObject({ name: 'Recursión', available: false, sectionId: unitId });
    });

    it('keeps a rule with groups as a tree', async () => {
      const rule: RuleGroup = {
        op: 'AND',
        operands: [
          { elementId: firstId },
          { op: 'OR', operands: [{ elementId: secondId }, { elementId: thirdId }] },
        ],
        minXp: 100,
      };

      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE, undefined, rule),
      );

      expect(created.rule).toEqual(rule);
    });
  });

  describe('with a refused rule', () => {
    it('fails and leaves no node behind', async () => {
      const before = nodeIdsOf(await roadmap());
      const rule: RuleGroup = { op: 'AND', operands: [{ elementId: 'no-such-node' }] };

      await expect(
        firstValueFrom(adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE, undefined, rule)),
      ).rejects.toMatchObject({ status: 400 });

      expect(nodeIdsOf(await roadmap())).toEqual(before);
    });
  });

  describe('without a rule', () => {
    it('creates the node with no prerequisites', async () => {
      const created = await firstValueFrom(adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE));

      expect(prerequisitesOf(await roadmap(), created.id)).toEqual([]);
    });

    it('treats an empty rule like no rule at all', async () => {
      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, unitId, DRAFT_NODE, undefined, {
          op: 'AND',
          operands: [],
        }),
      );

      expect(prerequisitesOf(await roadmap(), created.id)).toEqual([]);
      expect(created.prerequisiteMode).toBe('AND');
    });
  });
});
