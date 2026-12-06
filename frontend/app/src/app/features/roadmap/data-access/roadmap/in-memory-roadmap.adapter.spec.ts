import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import { missingRuleOf } from '../../domain/missing-rule';
import { Activity, Roadmap, RuleGroup } from './roadmap.models';
import { COURSE_SEED_ID, DEMO_STUDENT_ID } from '../mocks/seed';

const OTHER_COURSE = '22222222-2222-2222-2222-222222222222';

/** Error thrown by the mock, with the HTTP status the backend would answer. */
async function failure(promise: Promise<unknown>): Promise<{ status?: number; message: string }> {
  try {
    await promise;
  } catch (err) {
    return err as { status?: number; message: string };
  }
  throw new Error('Expected the call to fail');
}

function prerequisitesOf(roadmap: Roadmap, nodeId: string): string[] {
  return roadmap.connections.filter(c => c.nodeDestinationId === nodeId).map(c => c.nodeOriginId);
}

function node(roadmap: Roadmap, nodeId: string): Activity | undefined {
  return roadmap.sections.flatMap(s => s.activities).find(a => a.id === nodeId);
}

describe('InMemoryRoadmapAdapter', () => {
  let adapter: InMemoryRoadmapAdapter;
  let seed: Roadmap;
  let nodeIds: string[];

  beforeEach(async () => {
    localStorage.clear();
    adapter = new InMemoryRoadmapAdapter();
    seed = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
    nodeIds = seed.sections.flatMap(s => s.activities).map(a => a.id);
  });

  afterEach(() => {
    localStorage.clear();
  });

  it.each([5, 7])(
    'keeps an authoritative life balance of %s without imposing a maximum of three',
    async lives => {
      const progress = await firstValueFrom(
        adapter.registerProgress('stu-01', COURSE_SEED_ID, 0, undefined, lives),
      );
      expect(progress.currentLives).toBe(lives);
    },
  );

  describe('one roadmap per course', () => {
    it('keeps serving the seed course as before', () => {
      expect(seed.courseCohortId).toBe(COURSE_SEED_ID);
      expect(seed.sections.length).toBeGreaterThan(0);
    });

    it('fails for a course that has no roadmap yet, like the backend (404)', async () => {
      const err = await failure(firstValueFrom(adapter.getRoadmap(OTHER_COURSE)));
      expect(err.message).toContain(OTHER_COURSE);
    });

    it('creates the roadmap of a new course when its first section is added', async () => {
      await firstValueFrom(adapter.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

      const other = await firstValueFrom(adapter.getRoadmap(OTHER_COURSE));
      expect(other.courseCohortId).toBe(OTHER_COURSE);
      expect(other.sections.map(s => s.name)).toEqual(['Intro']);
      // The seed course is untouched.
      const again = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(again.sections).toHaveLength(seed.sections.length);
    });

    it('keeps the seed course under the frozen storage key', async () => {
      await firstValueFrom(adapter.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

      const stored = JSON.parse(localStorage.getItem('roadmap-mock-v3')!) as Roadmap;
      expect(stored.courseCohortId).toBe(COURSE_SEED_ID);
      expect(localStorage.getItem(`roadmap-mock-v3:${OTHER_COURSE}`)).toBeTruthy();
    });

    it('reads what another tab writes straight into localStorage', async () => {
      const rewritten: Roadmap = { ...seed, name: 'Reescrito por otra pestaña' };
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(rewritten));

      const read = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(read.name).toBe('Reescrito por otra pestaña');
    });

    it('lists the seed course and every course with a roadmap', async () => {
      expect(await firstValueFrom(adapter.listCourses())).toEqual([
        { courseCohortId: COURSE_SEED_ID, name: seed.name },
      ]);

      await firstValueFrom(adapter.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));
      const ids = (await firstValueFrom(adapter.listCourses())).map(c => c.courseCohortId);
      expect(ids).toEqual([COURSE_SEED_ID, OTHER_COURSE]);
    });

    it('survives a new instance (refresh) for a non-seed course', async () => {
      await firstValueFrom(adapter.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

      const fresh = new InMemoryRoadmapAdapter();
      const other = await firstValueFrom(fresh.getRoadmap(OTHER_COURSE));
      expect(other.sections.map(s => s.name)).toEqual(['Intro']);
    });
  });

  describe('courses (mock only: in production they come from Courses)', () => {
    it('creates a course with its name and an empty roadmap, and lists it', async () => {
      const course = await firstValueFrom(adapter.createCourse('  Álgebra  '));

      expect(course.name).toBe('Álgebra');
      const roadmap = await firstValueFrom(adapter.getRoadmap(course.courseCohortId));
      expect(roadmap.sections).toEqual([]);
      expect(await firstValueFrom(adapter.listCourses())).toContainEqual(course);
    });

    it('keeps a created course after a refresh', async () => {
      const course = await firstValueFrom(adapter.createCourse('Álgebra'));

      const fresh = new InMemoryRoadmapAdapter();
      expect(await firstValueFrom(fresh.listCourses())).toContainEqual(course);
    });

    it('removes a course and its roadmap', async () => {
      const course = await firstValueFrom(adapter.createCourse('Álgebra'));

      await firstValueFrom(adapter.removeCourse(course.courseCohortId));

      const ids = (await firstValueFrom(adapter.listCourses())).map(c => c.courseCohortId);
      expect(ids).not.toContain(course.courseCohortId);
      const err = await failure(firstValueFrom(adapter.getRoadmap(course.courseCohortId)));
      expect(err.message).toContain(course.courseCohortId);
    });

    it('refuses to remove the seed course (it would come back from the seed)', async () => {
      const err = await failure(firstValueFrom(adapter.removeCourse(COURSE_SEED_ID)));

      expect(err.status).toBe(409);
      expect(await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).toEqual(seed);
    });
  });

  describe('getMyLevel (HU-38, mirror of GET /courses/{id}/students/me/level)', () => {
    it('derives the level of the logged-in student from their live XP', async () => {
      const progress = await firstValueFrom(adapter.getProgress('stu-01', COURSE_SEED_ID));

      const level = await firstValueFrom(adapter.getMyLevel(COURSE_SEED_ID));

      expect(level.totalXp).toBe(progress.xpTotal);
      expect(level.level).toBeGreaterThanOrEqual(1);
      expect(level.maxLevel).toBe(false);
      expect(level.xpToNextLevel).toBe((level.nextLevelXp ?? 0) - progress.xpTotal);
    });
  });

  describe('updateRules (HU-13, mirror of PATCH /nodes/{id}/rules)', () => {
    it('saves OR over two prerequisites and returns the effective rule', async () => {
      const [a, b, target] = nodeIds.slice(-3);

      const rules = await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'OR', [a, b]));

      expect(rules).toEqual({ nodeId: target, mode: 'OR', prerequisiteNodeIds: [a, b] });
      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(saved, target)?.prerequisiteMode).toBe('OR');
      expect(prerequisitesOf(saved, target).sort()).toEqual([a, b].sort());
    });

    it('replaces the previous prerequisites and keeps the id of the ones that stay', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', [a, b]));
      const before = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      const keptId = before.connections.find(
        x => x.nodeOriginId === b && x.nodeDestinationId === target,
      )?.id;

      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', [b, c]));

      const after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(prerequisitesOf(after, target).sort()).toEqual([b, c].sort());
      expect(
        after.connections.find(x => x.nodeOriginId === b && x.nodeDestinationId === target)?.id,
      ).toBe(keptId);
    });

    it('does not touch the edges that point to other nodes', async () => {
      const target = nodeIds[nodeIds.length - 1];
      const others = seed.connections.filter(c => c.nodeDestinationId !== target);

      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', []));

      const after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(after.connections).toEqual(others);
    });

    it('ignores repeated prerequisites', async () => {
      const [a, target] = nodeIds.slice(-2);
      const rules = await firstValueFrom(
        adapter.updateRules(COURSE_SEED_ID, target, 'AND', [a, a]),
      );
      expect(rules.prerequisiteNodeIds).toEqual([a]);
    });

    it('rejects with 409 a prerequisite that closes a cycle and saves nothing', async () => {
      const [a, b] = nodeIds.slice(-2);
      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, b, 'AND', [a]));
      const before = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));

      const err = await failure(firstValueFrom(adapter.updateRules(COURSE_SEED_ID, a, 'OR', [b])));

      expect(err.status).toBe(409);
      expect(err.message).toContain('ciclo');
      expect(await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).toEqual(before);
    });

    it('rejects a node as its own prerequisite (409)', async () => {
      const target = nodeIds[0];
      const err = await failure(
        firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', [target])),
      );
      expect(err.status).toBe(409);
    });

    it('rejects with 400 a prerequisite that is not in the roadmap and saves nothing', async () => {
      const target = nodeIds[0];

      const err = await failure(
        firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'OR', ['no-existe'])),
      );

      expect(err.status).toBe(400);
      expect(await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).toEqual(seed);
    });

    it('rejects with 404 a node that does not exist', async () => {
      const err = await failure(
        firstValueFrom(adapter.updateRules(COURSE_SEED_ID, 'no-existe', 'AND', [])),
      );
      expect(err.status).toBe(404);
    });
  });

  describe('updateSectionRuleTree (HU-58, mirror of PATCH /sections/{id}/rules with { rule })', () => {
    const unitRule = (op: 'AND' | 'OR', ids: string[], minXp?: number): RuleGroup => ({
      op,
      operands: ids.map(elementId => ({ elementId })),
      ...(minXp === undefined ? {} : { minXp }),
    });
    const save = (sectionId: string, rule: RuleGroup): Promise<void> =>
      firstValueFrom(adapter.updateSectionRuleTree(COURSE_SEED_ID, sectionId, rule));
    const unit = async (sectionId: string) =>
      (await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).sections.find(
        s => s.id === sectionId,
      )!;

    it('builds the example of the teachers: 3 needs 1 and 2, 4 needs 2 and XP, 5 needs all before', async () => {
      await firstValueFrom(
        adapter.addSection(COURSE_SEED_ID, { name: 'Unidad 5', xpThreshold: 0 }),
      );
      const ids = (await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).sections.map(
        s => s.id,
      );
      const [s1, s2, s3, s4, s5] = ids;

      await save(s3, unitRule('AND', [s1, s2]));
      await save(s4, unitRule('AND', [s2], 500));
      await save(s5, unitRule('AND', [s1, s2, s3, s4]));

      expect((await unit(s3)).prerequisiteSectionIds).toEqual([s1, s2]);
      expect((await unit(s3)).rule).toBeUndefined();
      expect((await unit(s4)).rule).toEqual(unitRule('AND', [s2], 500));
      expect((await unit(s4)).prerequisiteSectionIds).toEqual([s2]);
      expect((await unit(s5)).prerequisiteSectionIds).toEqual([s1, s2, s3, s4]);
      expect((await unit(s5)).prerequisiteMode).toBe('AND');
    });

    it('keeps a rule that only asks for XP, and a zero minimum', async () => {
      const s2 = seed.sections[1].id;

      await save(s2, unitRule('AND', [], 300));
      expect((await unit(s2)).rule).toEqual(unitRule('AND', [], 300));
      expect((await unit(s2)).prerequisiteSectionIds).toEqual([]);

      await save(s2, unitRule('AND', [], 0));
      expect((await unit(s2)).rule?.minXp).toBe(0);
    });

    it('drops the XP when the unit is saved again without it, in either form', async () => {
      const [s1, s2, s3] = seed.sections.map(s => s.id);
      await save(s3, unitRule('OR', [s1, s2], 100));

      await save(s3, unitRule('OR', [s1, s2]));
      expect((await unit(s3)).rule).toBeUndefined();
      expect((await unit(s3)).prerequisiteMode).toBe('OR');

      await save(s3, unitRule('AND', [s1], 50));
      await firstValueFrom(adapter.updateSectionRules(COURSE_SEED_ID, s3, 'AND', [s1]));
      expect((await unit(s3)).rule).toBeUndefined();
    });

    it('clears the rules of a unit with an empty root and no XP', async () => {
      const [s1, s2] = seed.sections.map(s => s.id);
      await save(s2, unitRule('AND', [s1], 200));

      await save(s2, unitRule('AND', []));

      const cleared = await unit(s2);
      expect(cleared.rule).toBeUndefined();
      expect(cleared.prerequisiteSectionIds).toEqual([]);
    });

    it('rejects a minimum XP that is negative or has decimals with 400, without saving', async () => {
      const [s1, s2] = seed.sections.map(s => s.id);

      for (const minXp of [-1, 2.5]) {
        const err = await failure(save(s2, unitRule('AND', [s1], minXp)));
        expect(err.status).toBe(400);
        expect(err.message).toContain('invalid-min-xp');
      }
      expect((await unit(s2)).rule).toBeUndefined();
    });

    it('rejects an unknown or own unit with 400, a cycle with 409 and a missing unit with 404', async () => {
      const [s1, s2] = seed.sections.map(s => s.id);
      await save(s2, unitRule('AND', [s1], 100));

      expect((await failure(save(s2, unitRule('AND', [s2])))).status).toBe(400);
      expect((await failure(save(s2, unitRule('AND', ['no-existe'])))).status).toBe(400);
      expect((await failure(save(s1, unitRule('AND', [s2], 10)))).status).toBe(409);
      expect((await failure(save('no-existe', unitRule('AND', [s1])))).status).toBe(404);
      expect((await unit(s2)).rule).toEqual(unitRule('AND', [s1], 100));
    });
  });

  describe('a node rule that asks for XP (backend accepts min_xp on nodes too)', () => {
    it('keeps the flat rule with XP as a tree and reports it, and drops it when saved without XP', async () => {
      const [a, b, target] = nodeIds.slice(-3);
      const withXp: RuleGroup = {
        op: 'AND',
        operands: [{ elementId: a }, { elementId: b }],
        minXp: 200,
      };

      const saved = await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, withXp));
      expect(saved.rule).toEqual(withXp);
      const after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(after, target)?.rule).toEqual(withXp);

      await firstValueFrom(
        adapter.updateRuleTree(COURSE_SEED_ID, target, { op: 'AND', operands: [{ elementId: a }] }),
      );
      expect(
        node(await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID)), target)?.rule,
      ).toBeUndefined();
    });

    it('does not rewrite it flat when an edge is added, and keeps the XP when a node goes away', async () => {
      const [a, b, target] = nodeIds.slice(-3);
      await firstValueFrom(
        adapter.updateRuleTree(COURSE_SEED_ID, target, {
          op: 'AND',
          operands: [{ elementId: a }, { elementId: b }],
          minXp: 200,
        }),
      );
      const sectionOf = (id: string): string =>
        seed.sections.find(s => s.activities.some(x => x.id === id))!.id;

      await firstValueFrom(adapter.removeActivity(COURSE_SEED_ID, sectionOf(b), b));

      const after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(after, target)?.rule).toEqual({
        op: 'AND',
        operands: [{ elementId: a }],
        minXp: 200,
      });
    });
  });

  describe('updateRuleTree (HU-59, mirror of PATCH /nodes/{id}/rules with { rule })', () => {
    const combined = (a: string, b: string, c: string): RuleGroup => ({
      op: 'AND',
      operands: [{ elementId: a }, { op: 'OR', operands: [{ elementId: b }, { elementId: c }] }],
    });

    it('saves A y (B o C), keeps the tree and draws an edge per node of it', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      const rule = combined(a, b, c);

      const rules = await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, rule));

      expect(rules).toEqual({ nodeId: target, mode: 'AND', prerequisiteNodeIds: [a, b, c], rule });
      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(saved, target)?.rule).toEqual(rule);
      expect(prerequisitesOf(saved, target).sort()).toEqual([a, b, c].sort());
    });

    it('drops the tree when the rule is saved flat afterwards', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, b, c)));

      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', [a]));

      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(saved, target)?.rule).toBeUndefined();
      expect(prerequisitesOf(saved, target)).toEqual([a]);
    });

    it('clears the rules with an empty root', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, b, c)));

      await firstValueFrom(
        adapter.updateRuleTree(COURSE_SEED_ID, target, { op: 'AND', operands: [] }),
      );

      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(prerequisitesOf(saved, target)).toEqual([]);
      expect(node(saved, target)?.rule).toBeUndefined();
    });

    it('rejects with 400 an empty group, a repeated node and too much nesting, saving nothing', async () => {
      const [a, b, target] = nodeIds.slice(-3);
      const invalid: RuleGroup[] = [
        { op: 'AND', operands: [{ elementId: a }, { op: 'OR', operands: [] }] },
        { op: 'AND', operands: [{ elementId: a }, { elementId: a }] },
        {
          op: 'AND',
          operands: [
            { op: 'OR', operands: [{ elementId: a }, { op: 'AND', operands: [{ elementId: b }] }] },
          ],
        },
      ];

      for (const rule of invalid) {
        const err = await failure(
          firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, rule)),
        );
        expect(err.status).toBe(400);
      }
      expect(await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).toEqual(seed);
    });

    it('rejects with 400 a node that is not in the roadmap and with 409 a cycle', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      const unknown = await failure(
        firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, 'no-existe', c))),
      );
      await firstValueFrom(adapter.updateRules(COURSE_SEED_ID, target, 'AND', [a]));
      const cycle = await failure(
        firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, a, combined(b, c, target))),
      );

      expect(unknown.status).toBe(400);
      expect(cycle.status).toBe(409);
    });

    it('does not flatten the groups when an edge is added or removed', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, b, c)));
      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      const edge = saved.connections.find(x => x.nodeDestinationId === target)!;

      const added = await failure(
        firstValueFrom(adapter.addConnection(COURSE_SEED_ID, nodeIds[0], target)),
      );
      const removed = await failure(
        firstValueFrom(adapter.removeConnection(COURSE_SEED_ID, edge.id)),
      );

      expect([added.status, removed.status]).toEqual([409, 409]);
      expect(node(saved, target)?.rule).toEqual(combined(a, b, c));
    });

    it('takes a deleted node out of the groups, and drops the tree once nothing is nested', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, b, c)));
      const sectionOf = (id: string): string =>
        seed.sections.find(s => s.activities.some(x => x.id === id))!.id;

      await firstValueFrom(adapter.removeActivity(COURSE_SEED_ID, sectionOf(b), b));
      let after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(after, target)?.rule).toEqual({
        op: 'AND',
        operands: [{ elementId: a }, { op: 'OR', operands: [{ elementId: c }] }],
      });

      await firstValueFrom(adapter.removeActivity(COURSE_SEED_ID, sectionOf(c), c));
      after = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(node(after, target)?.rule).toBeUndefined();
      expect(prerequisitesOf(after, target)).toEqual([a]);
    });
  });

  describe('getNodeDetail (HU-05)', () => {
    /** First theory node of each seed section: the first one is unlocked, the rest are not. */
    function theoryNodeOf(sectionIndex: number): Activity {
      const theory = seed.sections[sectionIndex].activities.find(a => a.type === 'theory');
      if (!theory) throw new Error('The seed section has no theory node');
      return theory;
    }

    it('shows title, type and pending status in an unlocked unit (CA1, CA3)', async () => {
      const theory = theoryNodeOf(0);

      const detail = await firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, theory.id));

      expect(detail).toEqual({
        id: theory.id,
        status: 'unlocked',
        title: theory.name,
        type: 'theory',
        isMandatory: theory.isMandatory,
        readByMe: false,
        material: detail.status === 'unlocked' ? detail.material : undefined,
      });
      expect(detail.status === 'unlocked' && detail.material?.status).toBe('published');
    });

    it('serves the example link of the seed as a published material (T-42.3)', async () => {
      const withLink = seed.sections[0].activities.find(a => a.type === 'theory' && a.resourceUrl);
      if (!withLink) throw new Error('The seed has no unlocked theory node with a link');

      const detail = await firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, withLink.id));

      expect(detail.status === 'unlocked' && detail.material).toMatchObject({
        status: 'published',
        title: withLink.name,
        accessUrl: withLink.resourceUrl,
      });
    });

    it('has no material when the node has no link', async () => {
      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, seed.sections[0].id, {
          name: 'Sin enlace',
          type: 'theory',
          isMandatory: false,
          allowedRetries: 0,
        }),
      );

      const detail = await firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, created.id));

      expect(detail.status).toBe('unlocked');
      expect(detail.status === 'unlocked' && detail.material).toBeFalsy();
    });

    it('reports the node as read once the student marked it', async () => {
      const theory = theoryNodeOf(0);
      await firstValueFrom(adapter.markContentRead(DEMO_STUDENT_ID, COURSE_SEED_ID, theory.id));

      const detail = await firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, theory.id));

      expect(detail.status === 'unlocked' && detail.readByMe).toBe(true);
    });

    it('only reveals that the node exists in a locked unit, never its title (CA2)', async () => {
      const theory = theoryNodeOf(1);

      const detail = await firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, theory.id));

      expect(detail).toEqual({ id: theory.id, status: 'locked' });
    });

    it('rejects with 403 a node of another course', async () => {
      await firstValueFrom(adapter.addSection(OTHER_COURSE, { name: 'Intro', xpThreshold: 0 }));

      const err = await failure(
        firstValueFrom(adapter.getNodeDetail(OTHER_COURSE, theoryNodeOf(0).id)),
      );

      expect(err.status).toBe(403);
    });

    it('rejects with 409 a node that is not content', async () => {
      const challenge = seed.sections[0].activities.find(a => a.type !== 'theory');

      const err = await failure(
        firstValueFrom(adapter.getNodeDetail(COURSE_SEED_ID, challenge?.id ?? '')),
      );

      expect(err.status).toBe(409);
    });
  });

  describe('getUnitMaterials (T-46.2, mirror of GET /courses/{id}/materials)', () => {
    it('serves example materials grouped by unit that cover the four statuses', async () => {
      const materials = await firstValueFrom(adapter.getUnitMaterials(COURSE_SEED_ID));

      expect(materials.courseCohortId).toBe(COURSE_SEED_ID);
      expect(materials.units.length).toBeGreaterThan(1);
      const statuses = new Set(materials.units.flatMap(u => u.materials.map(m => m.status)));
      expect(statuses).toEqual(new Set(['published', 'draft', 'not-available', 'locked']));
    });

    it('gives access data only to published materials and nothing to locked ones', async () => {
      const { units } = await firstValueFrom(adapter.getUnitMaterials(COURSE_SEED_ID));
      const all = units.flatMap(u => u.materials);

      for (const material of all.filter(m => m.status === 'published')) {
        expect(material.title).toBeTruthy();
        expect(material.accessUrl).toBeTruthy();
      }
      for (const material of all.filter(
        m => m.status === 'locked' || m.status === 'not-available',
      )) {
        expect(Object.keys(material).sort()).toEqual(['contentId', 'nodeId', 'status']);
      }
    });

    it('fails with 404 for a course that has no roadmap', async () => {
      const err = await failure(firstValueFrom(adapter.getUnitMaterials(OTHER_COURSE)));
      expect(err.status).toBe(404);
    });
  });

  describe('updateAvailability (T-41.3, mirror of PATCH /nodes/{id}/availability)', () => {
    it('marks the node unavailable and keeps it after a refresh', async () => {
      const target = nodeIds[0];

      const saved = await firstValueFrom(adapter.updateAvailability(COURSE_SEED_ID, target, false));
      expect(saved.available).toBe(false);

      const fresh = new InMemoryRoadmapAdapter();
      const reloaded = await firstValueFrom(fresh.getRoadmap(COURSE_SEED_ID));
      expect(node(reloaded, target)?.available).toBe(false);
    });

    it('rejects with 404 a node that does not exist', async () => {
      const err = await failure(
        firstValueFrom(adapter.updateAvailability(COURSE_SEED_ID, 'no-existe', false)),
      );

      expect(err.status).toBe(404);
    });
  });

  describe('iconKey (HU-43, T-43.3)', () => {
    it('saves the chosen icon on a new challenge node and keeps it after a refresh', async () => {
      const sectionId = seed.sections[0].id;

      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, sectionId, {
          name: 'Desafío con ícono',
          type: 'practical-challenge',
          isMandatory: true,
          allowedRetries: 1,
          challengeId: 'desafio-ext-1',
          iconKey: 'generic_sword',
        }),
      );
      expect(created.iconKey).toBe('generic_sword');

      const fresh = new InMemoryRoadmapAdapter();
      const reloaded = await firstValueFrom(fresh.getRoadmap(COURSE_SEED_ID));
      expect(node(reloaded, created.id)?.iconKey).toBe('generic_sword');
    });

    it('keeps the previous icon when editing other fields without choosing a new one', async () => {
      const sectionId = seed.sections[0].id;
      const created = await firstValueFrom(
        adapter.addActivity(COURSE_SEED_ID, sectionId, {
          name: 'Desafío con ícono',
          type: 'practical-challenge',
          isMandatory: true,
          allowedRetries: 1,
          challengeId: 'desafio-ext-1',
          iconKey: 'generic_gem',
        }),
      );

      const updated = await firstValueFrom(
        adapter.updateActivity(COURSE_SEED_ID, sectionId, created.id, {
          name: 'Nuevo nombre',
          type: 'practical-challenge',
          isMandatory: true,
          allowedRetries: 1,
          challengeId: 'desafio-ext-1',
        }),
      );

      expect(updated.iconKey).toBe('generic_gem');
    });
  });

  describe('getProgress block reasons (HU-14)', () => {
    it('gives every locked node a reason and none to enabled or completed ones', async () => {
      const progress = await firstValueFrom(adapter.getProgress('stu-01', COURSE_SEED_ID));

      const locked = progress.nodes.filter(n => n.status === 'locked');
      expect(locked.length).toBeGreaterThan(0);
      expect(locked.every(n => n.blockReason !== undefined)).toBe(true);
      expect(
        progress.nodes.filter(n => n.status !== 'locked').every(n => n.blockReason === undefined),
      ).toBe(true);
    });

    it('explains the nodes of a locked unit by their pending prerequisites', async () => {
      const progress = await firstValueFrom(adapter.getProgress('stu-01', COURSE_SEED_ID));
      const lockedUnit = new Set(seed.sections[1].activities.map(a => a.id));

      const reasons = progress.nodes.filter(n => lockedUnit.has(n.nodeId)).map(n => n.blockReason);

      expect(reasons.every(r => r === 'prerequisite_pending')).toBe(true);
    });

    it('reports a node the teacher switched off as unavailable', async () => {
      const target = seed.sections[1].activities[0];
      const raw = JSON.parse(localStorage.getItem('roadmap-mock-v3') ?? '{}') as Roadmap;
      raw.sections[1].activities[0].available = false;
      localStorage.setItem('roadmap-mock-v3', JSON.stringify(raw));
      const fresh = new InMemoryRoadmapAdapter();

      const progress = await firstValueFrom(fresh.getProgress('stu-01', COURSE_SEED_ID));

      expect(progress.nodes.find(n => n.nodeId === target.id)?.blockReason).toBe(
        'node_unavailable',
      );
    });
  });

  describe('getProgress missing rule (HU-59 CA4, mirror of T-59.5)', () => {
    const combined = (a: string, b: string, c: string): RuleGroup => ({
      op: 'AND',
      operands: [{ elementId: a }, { op: 'OR', operands: [{ elementId: b }, { elementId: c }] }],
    });

    it('tells what is left of a combined rule on a node waiting for its prerequisites', async () => {
      const [a, b, c, target] = nodeIds.slice(-4);
      await firstValueFrom(adapter.updateRuleTree(COURSE_SEED_ID, target, combined(a, b, c)));

      const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));

      const row = progress.nodes.find(n => n.nodeId === target)!;
      expect(row.blockReason).toBe('prerequisite_pending');
      expect(row.missing).toEqual(
        missingRuleOf(
          combined(a, b, c),
          id => progress.nodes.some(n => n.nodeId === id && n.status === 'completed'),
          progress.xpTotal,
        ),
      );
      expect(row.missing?.missingGroups).toHaveLength(1);
    });

    it('sends nothing for a node without a tree rule or with another reason', async () => {
      const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));

      expect(progress.nodes.some(n => n.missing !== undefined)).toBe(false);
    });
  });

  it('offers sample materials for every unit (T-04.3)', async () => {
    const section = seed.sections[0];

    const materials = await firstValueFrom(
      adapter.listSectionMaterials(COURSE_SEED_ID, [{ id: section.id, name: section.name }]),
    );

    expect(materials[section.id].matched).toBe(true);
    expect(materials[section.id].materials.map(m => m.contentId)).toEqual([
      `mat-${section.id}-1`,
      `mat-${section.id}-2`,
    ]);
  });

  it('links, keeps and unlinks the material of a theory node (T-04.3)', async () => {
    const section = seed.sections[0];
    const draft = {
      name: 'Lectura',
      type: 'theory',
      isMandatory: true,
      allowedRetries: 0,
    } as const;

    const created = await firstValueFrom(
      adapter.addActivity(COURSE_SEED_ID, section.id, { ...draft, contentId: 'mat-1' }),
    );
    const kept = await firstValueFrom(
      adapter.updateActivity(COURSE_SEED_ID, section.id, created.id, draft),
    );
    const unlinked = await firstValueFrom(
      adapter.updateActivity(COURSE_SEED_ID, section.id, created.id, { ...draft, contentId: null }),
    );

    expect(created.contentId).toBe('mat-1');
    expect(kept.contentId).toBe('mat-1');
    expect(unlinked.contentId).toBeUndefined();
  });

  describe('drag and drop of the map', () => {
    it('exchanges the place of two siblings and keeps the rest of the unit', async () => {
      const section = seed.sections.find(candidate => candidate.activities.length >= 2);
      if (!section) throw new Error('seed without a unit of two nodes');
      const [first, second, third] = section.activities;
      const before = section.activities.map(activity => activity.id);

      await firstValueFrom(
        adapter.swapActivityOrder(COURSE_SEED_ID, section.id, first.id, second.id),
      );

      const after = (await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID))).sections.find(
        candidate => candidate.id === section.id,
      );
      const ids = after?.activities.map(activity => activity.id) ?? [];
      expect(ids.slice(0, 2)).toEqual([second.id, first.id]);
      if (third) expect(ids.slice(2)).toEqual(before.slice(2));
      expect(after?.activities.map(activity => activity.sortOrder)).toEqual(
        ids.map((_, index) => index + 1),
      );
    });

    it('moves a node to the end of another unit and renumbers both', async () => {
      const [origin, target] = seed.sections;
      const moving = origin.activities[0];
      if (!moving) throw new Error('seed without nodes');

      await firstValueFrom(adapter.moveActivityToSection(COURSE_SEED_ID, moving.id, target.id));

      const roadmap = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      const from = roadmap.sections.find(section => section.id === origin.id);
      const to = roadmap.sections.find(section => section.id === target.id);
      expect(from?.activities.some(activity => activity.id === moving.id)).toBe(false);
      expect(to?.activities.at(-1)?.id).toBe(moving.id);
      expect(to?.activities.map(activity => activity.sortOrder)).toEqual(
        to?.activities.map((_, index) => index + 1),
      );
    });

    it('rejects a node moved to a unit of another roadmap', async () => {
      const moving = seed.sections[0].activities[0];
      if (!moving) throw new Error('seed without nodes');

      const err = await failure(
        firstValueFrom(adapter.moveActivityToSection(COURSE_SEED_ID, moving.id, 'missing-unit')),
      );

      expect(err.status).toBe(404);
    });

    it('edits the type, label and visibility of a typed relation', async () => {
      const [source, target] = nodeIds;
      const created = await firstValueFrom(
        adapter.addRelation(COURSE_SEED_ID, {
          sourceId: source,
          targetId: target,
          relationType: 'RECOMMENDS',
        }),
      );

      const updated = await firstValueFrom(
        adapter.updateRelation(COURSE_SEED_ID, created.id, {
          relationType: 'RELATED_TO',
          label: 'Se lee junto',
          visible: false,
        }),
      );

      expect(updated).toMatchObject({
        relationType: 'RELATED_TO',
        label: 'Se lee junto',
        visible: false,
      });
    });

    it('refuses to turn a relation into a requires: it belongs to the rules', async () => {
      const [source, target] = nodeIds;
      const created = await firstValueFrom(
        adapter.addRelation(COURSE_SEED_ID, {
          sourceId: source,
          targetId: target,
          relationType: 'RECOMMENDS',
        }),
      );

      const err = await failure(
        firstValueFrom(
          adapter.updateRelation(COURSE_SEED_ID, created.id, { relationType: 'REQUIRES' }),
        ),
      );

      expect(err.status).toBe(400);
    });
  });

  describe('typed relations (HU-65)', () => {
    const informativeTypes = ['RECOMMENDS', 'BELONGS_TO', 'PART_OF', 'RELATED_TO'] as const;

    it('creates and removes a relation of each informative type', async () => {
      const [origin, target] = nodeIds;

      for (const relationType of informativeTypes) {
        const created = await firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: origin,
            targetId: target,
            relationType,
          }),
        );

        expect(created).toMatchObject({
          sourceId: origin,
          targetId: target,
          relationType,
          visible: true,
          affectsUnlock: false,
        });

        const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
        expect(saved.relations?.map(relation => relation.id)).toContain(created.id);

        await firstValueFrom(adapter.removeRelation(COURSE_SEED_ID, created.id));

        const afterRemoval = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
        expect(afterRemoval.relations?.map(relation => relation.id)).not.toContain(created.id);
      }
    });

    it('keeps the same pair once per type', async () => {
      const [origin, target] = nodeIds;

      await firstValueFrom(
        adapter.addRelation(COURSE_SEED_ID, {
          sourceId: origin,
          targetId: target,
          relationType: 'RECOMMENDS',
        }),
      );
      // A different type between the same pair is a different edge.
      await firstValueFrom(
        adapter.addRelation(COURSE_SEED_ID, {
          sourceId: origin,
          targetId: target,
          relationType: 'RELATED_TO',
        }),
      );

      const err = await failure(
        firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: origin,
            targetId: target,
            relationType: 'RECOMMENDS',
          }),
        ),
      );

      expect(err.status).toBe(409);
      const saved = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
      expect(
        saved.relations?.filter(
          relation => relation.sourceId === origin && relation.targetId === target,
        ),
      ).toHaveLength(2);
    });

    it('refuses requires: it is created from the node rules, not as a relation', async () => {
      const [origin, target] = nodeIds;

      const err = await failure(
        firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: origin,
            targetId: target,
            relationType: 'REQUIRES',
          }),
        ),
      );

      expect(err.status).toBe(400);
    });

    it('rejects a type outside the catalog', async () => {
      const [origin, target] = nodeIds;

      const err = await failure(
        firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: origin,
            targetId: target,
            relationType: 'depends_on' as never,
          }),
        ),
      );

      expect(err.status).toBe(400);
    });

    it('rejects a self loop and endpoints of another level', async () => {
      const [origin, target] = nodeIds;
      const sectionId = seed.sections[0].id;

      const self = await failure(
        firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: origin,
            targetId: origin,
            relationType: 'RECOMMENDS',
          }),
        ),
      );
      const crossLevel = await failure(
        firstValueFrom(
          adapter.addRelation(COURSE_SEED_ID, {
            sourceId: sectionId,
            targetId: target,
            relationType: 'PART_OF',
          }),
        ),
      );

      expect(self.status).toBe(400);
      expect(crossLevel.status).toBe(400);
    });

    it('answers 404 when removing a relation that does not exist', async () => {
      const err = await failure(
        firstValueFrom(adapter.removeRelation(COURSE_SEED_ID, 'rel-does-not-exist')),
      );

      expect(err.status).toBe(404);
    });

    it('persists the relations with the roadmap, so they survive a reload', async () => {
      const [origin, target] = nodeIds;
      const created = await firstValueFrom(
        adapter.addRelation(COURSE_SEED_ID, {
          sourceId: origin,
          targetId: target,
          relationType: 'BELONGS_TO',
        }),
      );

      const reloaded = await firstValueFrom(
        new InMemoryRoadmapAdapter().getRoadmap(COURSE_SEED_ID),
      );

      expect(reloaded.relations?.map(relation => relation.id)).toEqual([created.id]);
    });
  });
});
