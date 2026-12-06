import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { backendSectionToSection, toBackendSectionBody } from '../roadmap-http/roadmap-mapper';
import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import { loadUnitContent } from './unit-content';

const COURSE = 'zones-course';

describe('zones on the wire (HU-58)', () => {
  it('sends the unit of a new zone only when there is one', () => {
    expect(toBackendSectionBody('Bosque', 1, undefined, {}, 'u2')).toEqual({
      name: 'Bosque',
      sortOrder: 1,
      biome: null,
      parentSectionId: 'u2',
    });
    expect(toBackendSectionBody('Unidad', 2, undefined)).not.toHaveProperty('parentSectionId');
  });

  it('reads the unit of a zone and nests the zones of a unit', () => {
    const unit = backendSectionToSection({
      id: 'u2',
      name: 'Condicionales',
      sortOrder: 2,
      nodes: [],
      subsections: [{ id: 'z1', name: 'Bosque', sortOrder: 1, nodes: [], parentSectionId: 'u2' }],
    });

    expect(unit.parentSectionId).toBeUndefined();
    expect(unit.subsections?.[0].parentSectionId).toBe('u2');
  });

  it('reads the Courses section a unit or a zone mirrors, and none for the roadmap own', () => {
    const unit = backendSectionToSection({
      id: 'u2',
      name: 'Condicionales',
      sortOrder: 2,
      nodes: [],
      courseSectionId: 'courses-u2',
      subsections: [
        {
          id: 'z1',
          name: 'Bosque',
          sortOrder: 1,
          nodes: [],
          parentSectionId: 'u2',
          courseSectionId: 'courses-z1',
        },
        { id: 'z2', name: 'Cueva', sortOrder: 2, nodes: [], parentSectionId: 'u2' },
      ],
    });

    expect(unit.courseSectionId).toBe('courses-u2');
    expect(unit.subsections?.map(zone => zone.courseSectionId)).toEqual(['courses-z1', undefined]);
  });
});

describe('InMemoryRoadmapAdapter zones (HU-58)', () => {
  let adapter: InMemoryRoadmapAdapter;

  beforeEach(() => {
    localStorage.clear();
    adapter = new InMemoryRoadmapAdapter();
  });

  afterEach(() => {
    localStorage.clear();
  });

  it('puts a new zone inside its unit, after its last zone, and not as another unit', async () => {
    const unit = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Unidad', xpThreshold: 0 }),
    );
    await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Bosque', xpThreshold: 0, parentSectionId: unit.id }),
    );
    const cave = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Cueva', xpThreshold: 0, parentSectionId: unit.id }),
    );

    const roadmap = await firstValueFrom(adapter.getRoadmap(COURSE));
    expect(roadmap.sections.map(s => s.name)).toEqual(['Unidad']);
    expect(roadmap.sections[0].subsections?.map(z => [z.name, z.order])).toEqual([
      ['Bosque', 1],
      ['Cueva', 2],
    ]);
    expect(cave.parentSectionId).toBe(unit.id);
  });

  it('loads the contents of a zone like the ones of a unit, for its own island', async () => {
    const unit = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Unidad', xpThreshold: 0 }),
    );
    const zone = await firstValueFrom(
      adapter.addSection(COURSE, { name: 'Bosque', xpThreshold: 0, parentSectionId: unit.id }),
    );

    const content = await firstValueFrom(loadUnitContent(adapter, COURSE, zone.id));

    expect(content).toEqual({ unitId: zone.id, unitName: 'Bosque', nodes: [] });
  });

  it('refuses a zone of a unit that does not exist', async () => {
    await firstValueFrom(adapter.addSection(COURSE, { name: 'Unidad', xpThreshold: 0 }));

    await expect(
      firstValueFrom(
        adapter.addSection(COURSE, { name: 'Bosque', xpThreshold: 0, parentSectionId: 'nope' }),
      ),
    ).rejects.toThrow('nope');
  });

  it('removes a zone inside a zone from its own zone, with its zones, nodes and connections', async () => {
    const add = (name: string, parentSectionId?: string) =>
      firstValueFrom(adapter.addSection(COURSE, { name, xpThreshold: 0, parentSectionId }));
    const node = (sectionId: string, name: string) =>
      firstValueFrom(
        adapter.addActivity(COURSE, sectionId, { name, type: 'theory', isMandatory: true }),
      );
    const unit = await add('Unidad');
    const forest = await add('Bosque', unit.id);
    const clearing = await add('Claro', forest.id);
    const pond = await add('Estanque', forest.id);
    const cabin = await add('Cabaña', clearing.id);
    const own = await node(unit.id, 'Intro');
    const deep = await node(cabin.id, 'Lectura de la cabaña');
    await firstValueFrom(adapter.addConnection(COURSE, own.id, deep.id));

    await firstValueFrom(adapter.removeSection(COURSE, clearing.id));

    const roadmap = await firstValueFrom(adapter.getRoadmap(COURSE));
    expect(roadmap.sections.map(s => s.id)).toEqual([unit.id]);
    expect(roadmap.sections[0].subsections?.map(z => z.id)).toEqual([forest.id]);
    expect(roadmap.sections[0].subsections?.[0].subsections?.map(z => z.id)).toEqual([pond.id]);
    expect(roadmap.connections).toEqual([]);
  });
});
