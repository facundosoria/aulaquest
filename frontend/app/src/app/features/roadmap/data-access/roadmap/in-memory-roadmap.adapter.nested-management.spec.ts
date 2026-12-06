import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import { withSubsections, type Activity, type Roadmap, type Section } from './roadmap.models';

const COURSE = '33333333-3333-4333-8333-333333333333';

describe('InMemoryRoadmapAdapter nested management', () => {
  let adapter: InMemoryRoadmapAdapter;
  let root: Section;
  let outer: Section;
  let inner: Section;
  let destination: Section;

  beforeEach(async () => {
    localStorage.clear();
    adapter = new InMemoryRoadmapAdapter();
    root = await firstValueFrom(adapter.addSection(COURSE, { name: 'Root', xpThreshold: 0 }));
    outer = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Outer', xpThreshold: 0, parentSectionId: root.id }),
    );
    inner = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Inner', xpThreshold: 0, parentSectionId: outer.id }),
    );
    destination = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Destination', xpThreshold: 0 }),
    );
  });

  afterEach(() => localStorage.clear());

  async function roadmap(): Promise<Roadmap> {
    return firstValueFrom(adapter.getRoadmap(COURSE));
  }

  async function section(id: string): Promise<Section> {
    const found = withSubsections((await roadmap()).sections).find(item => item.id === id);
    if (!found) throw new Error(`Missing section ${id}`);
    return found;
  }

  async function add(owner: Section, name: string): Promise<Activity> {
    return firstValueFrom(
      adapter.addActivity(COURSE, owner.id, {
        name,
        type: 'theory',
        isMandatory: true,
      }),
    );
  }

  it('edits a deeply nested node and clears item overrides without changing its siblings', async () => {
    const created = await add(inner, 'Original');
    const sibling = await add(inner, 'Sibling');

    await firstValueFrom(
      adapter.updateActivity(COURSE, inner.id, created.id, {
        name: 'Edited',
        type: 'theory',
        isMandatory: false,
      }),
    );
    await firstValueFrom(adapter.updateAvailability(COURSE, created.id, false));
    await firstValueFrom(adapter.updateItemEffects(COURSE, created.id, ['XP_MULTIPLIER']));
    await firstValueFrom(adapter.updateItemEffects(COURSE, created.id, null));

    const nodes = (await section(inner.id)).activities;
    expect(nodes[0]).toMatchObject({ id: created.id, name: 'Edited', available: false });
    expect(nodes[0].allowedItemEffects).toBeUndefined();
    expect(nodes[1]).toMatchObject({ id: sibling.id, name: 'Sibling' });
  });

  it.each(['root', 'zone'] as const)(
    'moves a deep node to a %s without losing its identity',
    async targetKind => {
      const moving = await add(inner, 'Moving');
      const remaining = await add(inner, 'Remaining');
      const target = targetKind === 'root' ? destination : outer;
      const existing = await add(target, 'Existing');

      await firstValueFrom(adapter.moveActivityToSection(COURSE, moving.id, target.id));

      expect((await section(inner.id)).activities.map(node => node.id)).toEqual([remaining.id]);
      expect((await section(target.id)).activities.map(node => node.id)).toEqual([
        existing.id,
        moving.id,
      ]);
      expect((await section(target.id)).activities.map(node => node.sortOrder)).toEqual([1, 2]);
      expect((await section(inner.id)).activities[0].sortOrder).toBe(1);
      const copies = withSubsections((await roadmap()).sections)
        .flatMap(unit => unit.activities)
        .filter(node => node.id === moving.id);
      expect(copies).toHaveLength(1);
    },
  );

  it('keeps a move to the same nested section idempotent', async () => {
    const created = await add(inner, 'Stay');
    const before = await roadmap();
    await firstValueFrom(adapter.moveActivityToSection(COURSE, created.id, inner.id));
    expect(await roadmap()).toEqual(before);
  });

  it('does not detach a nested node when the destination is missing', async () => {
    const created = await add(inner, 'Stay');
    const before = await roadmap();
    await expect(
      firstValueFrom(adapter.moveActivityToSection(COURSE, created.id, 'missing')),
    ).rejects.toMatchObject({ status: 404 });
    expect(await roadmap()).toEqual(before);
  });

  it('reorders and swaps nested nodes with contiguous persisted order', async () => {
    const first = await add(inner, 'First');
    const second = await add(inner, 'Second');
    const third = await add(inner, 'Third');
    await firstValueFrom(adapter.moveActivity(COURSE, inner.id, third.id, 'up'));
    expect((await section(inner.id)).activities.map(node => node.id)).toEqual([
      first.id,
      third.id,
      second.id,
    ]);
    expect((await section(inner.id)).activities.map(node => node.sortOrder)).toEqual([1, 2, 3]);
    await firstValueFrom(adapter.swapActivityOrder(COURSE, inner.id, first.id, second.id));
    expect((await section(inner.id)).activities.map(node => node.id)).toEqual([
      second.id,
      third.id,
      first.id,
    ]);
    expect((await section(inner.id)).activities.map(node => node.sortOrder)).toEqual([1, 2, 3]);
  });

  it('accepts typed relations between deep nodes and between zones, keeping their level', async () => {
    const source = await add(inner, 'Source');
    const target = await add(destination, 'Target');
    const nodeRelation = await firstValueFrom(
      adapter.addRelation(COURSE, {
        sourceId: source.id,
        targetId: target.id,
        relationType: 'RECOMMENDS',
      }),
    );
    const zoneRelation = await firstValueFrom(
      adapter.addRelation(COURSE, {
        sourceId: inner.id,
        targetId: destination.id,
        relationType: 'RELATED_TO',
      }),
    );
    expect((await roadmap()).relations?.map(relation => relation.id)).toEqual([
      nodeRelation.id,
      zoneRelation.id,
    ]);
    await expect(
      firstValueFrom(
        adapter.addRelation(COURSE, {
          sourceId: source.id,
          targetId: inner.id,
          relationType: 'RECOMMENDS',
        }),
      ),
    ).rejects.toMatchObject({ status: 400 });
  });

  it('moves and reorders zones only among their own siblings', async () => {
    const other = await firstValueFrom(
      adapter.addSection(COURSE, {
        name: 'Other inner',
        xpThreshold: 0,
        parentSectionId: outer.id,
      }),
    );
    await firstValueFrom(adapter.moveSection(COURSE, other.id, 'up'));
    expect((await section(outer.id)).subsections?.map(zone => zone.id)).toEqual([
      other.id,
      inner.id,
    ]);
    await firstValueFrom(adapter.reorderSections(COURSE, [inner.id, other.id]));
    expect((await section(outer.id)).subsections?.map(zone => zone.id)).toEqual([
      inner.id,
      other.id,
    ]);
    expect((await section(outer.id)).subsections?.map(zone => zone.order)).toEqual([1, 2]);
    expect((await roadmap()).sections.map(unit => unit.id)).toEqual([root.id, destination.id]);
  });

  it('rejects an incomplete nested order without changing the tree', async () => {
    await firstValueFrom(
      adapter.addSection(COURSE, {
        name: 'Other inner',
        xpThreshold: 0,
        parentSectionId: outer.id,
      }),
    );
    const before = await roadmap();
    await expect(firstValueFrom(adapter.reorderSections(COURSE, [inner.id]))).rejects.toMatchObject(
      { status: 400 },
    );
    expect(await roadmap()).toEqual(before);
  });

  it('migrates missing coordinates at any depth and preserves existing positions after reload', async () => {
    const created = await add(inner, 'Legacy');
    // Old storage is raw JSON without coordinates, not an Activity with required fields deleted.
    const legacy = JSON.stringify(await roadmap(), (key, value: unknown) =>
      key === 'positionX' || key === 'positionY' ? undefined : value,
    );
    localStorage.setItem(`roadmap-mock-v3:${COURSE}`, legacy);
    adapter = new InMemoryRoadmapAdapter();

    const restored = (await section(inner.id)).activities[0];
    expect(Number.isFinite(restored.positionX)).toBe(true);
    expect(Number.isFinite(restored.positionY)).toBe(true);
    await firstValueFrom(adapter.moveNode(COURSE, inner.id, created.id, 321, 456));
    adapter = new InMemoryRoadmapAdapter();
    expect((await section(inner.id)).activities[0]).toMatchObject({
      positionX: 321,
      positionY: 456,
    });
  });

  it('removes a deep node and its prerequisite connections without touching other zones', async () => {
    const removed = await add(inner, 'Removed');
    const kept = await add(destination, 'Kept');
    await firstValueFrom(adapter.addConnection(COURSE, removed.id, kept.id));
    await firstValueFrom(adapter.removeActivity(COURSE, inner.id, removed.id));
    expect((await section(inner.id)).activities).toHaveLength(0);
    expect((await section(destination.id)).activities.map(node => node.id)).toEqual([kept.id]);
    expect((await roadmap()).connections).toHaveLength(0);
  });
});
