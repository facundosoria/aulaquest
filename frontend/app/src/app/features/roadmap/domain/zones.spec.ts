import { describe, expect, it } from 'vitest';
import {
  sectionPath,
  unitWithZoneNodes,
  withSubsections,
  zoneOfNode,
  zonesComplete,
  zonesOf,
  type Activity,
  type Section,
} from '../data-access/roadmap/roadmap.models';

function node(id: string): Activity {
  return {
    id,
    name: `Nodo ${id}`,
    type: 'theoretical-challenge',
    isMandatory: true,
    allowedRetries: 1,
    positionX: 0,
    positionY: 0,
  };
}

function zone(id: string, order: number, activities: Activity[]): Section {
  return { id, name: `Zona ${id}`, xpThreshold: 0, order, activities, parentSectionId: 'u1' };
}

/** A unit with its own node and two zones, the second one listed first to check the order. */
function unit(): Section {
  return {
    id: 'u1',
    name: 'Condicionales',
    xpThreshold: 0,
    order: 1,
    activities: [node('own')],
    subsections: [zone('z2', 2, [node('c1'), node('c2')]), zone('z1', 1, [node('b1')])],
  };
}

describe('zones of a unit (HU-58)', () => {
  it('lists the zones in their order among siblings', () => {
    expect(zonesOf(unit()).map(z => z.id)).toEqual(['z1', 'z2']);
  });

  it('has no zones when the backend sends none', () => {
    expect(zonesOf({ ...unit(), subsections: undefined })).toEqual([]);
  });

  it('counts the nodes of a unit with the ones of its zones, the unit first', () => {
    expect(unitWithZoneNodes(unit()).activities.map(a => a.id)).toEqual(['own', 'b1', 'c1', 'c2']);
  });

  it('gives back a unit without zones as it is', () => {
    const plain = { ...unit(), subsections: [] };

    expect(unitWithZoneNodes(plain)).toBe(plain);
  });

  it('finds the zone of a node and none for a node of the unit itself', () => {
    expect(zoneOfNode(unit(), 'c2')?.id).toBe('z2');
    expect(zoneOfNode(unit(), 'own')).toBeUndefined();
  });

  describe('zones inside zones', () => {
    /** The unit with a zone inside its zone z1: u1 › z1 › z1a. */
    function nested(): Section {
      const inner = { ...zone('z1a', 1, [node('d1')]), parentSectionId: 'z1' };
      const base = unit();
      return {
        ...base,
        subsections: base.subsections!.map(z =>
          z.id === 'z1' ? { ...z, subsections: [inner] } : z,
        ),
      };
    }

    it('lists every section at any depth, each one before its zones', () => {
      expect(withSubsections([nested()]).map(s => s.id)).toEqual(['u1', 'z2', 'z1', 'z1a']);
    });

    it('counts the nodes of the deep zones with the unit and with their zone', () => {
      expect(unitWithZoneNodes(nested()).activities.map(a => a.id)).toEqual([
        'own',
        'b1',
        'd1',
        'c1',
        'c2',
      ]);
      const z1 = nested().subsections!.find(z => z.id === 'z1')!;
      expect(unitWithZoneNodes(z1).activities.map(a => a.id)).toEqual(['b1', 'd1']);
    });

    it('gives the direct zone that holds a node of a deep zone', () => {
      expect(zoneOfNode(nested(), 'd1')?.id).toBe('z1');
    });

    it('walks the path from the unit down to a deep zone', () => {
      expect(sectionPath([nested()], 'z1a').map(s => s.id)).toEqual(['u1', 'z1', 'z1a']);
      expect(sectionPath([nested()], 'u1').map(s => s.id)).toEqual(['u1']);
      expect(sectionPath([nested()], 'missing')).toEqual([]);
    });

    it('counts the zones done only with every mandatory node inside them, at any depth', () => {
      expect(zonesComplete(nested(), new Set(['own', 'b1', 'c1', 'c2']))).toBe(false);
      expect(zonesComplete(nested(), new Set(['b1', 'd1', 'c1', 'c2']))).toBe(true);
    });
  });

  it('leaves out the optional nodes of a zone, and has nothing pending without zones', () => {
    const optional = {
      ...unit(),
      subsections: [zone('z1', 1, [{ ...node('b1'), isMandatory: false }])],
    };

    expect(zonesComplete(optional, new Set())).toBe(true);
    expect(zonesComplete({ ...unit(), subsections: [] }, new Set())).toBe(true);
  });
});
