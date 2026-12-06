import { describe, expect, it } from 'vitest';

import type { BackendGraphView } from './backend-graph-view.dto';
import { catalogRelationTypeOf } from '../roadmap/generic-graph.models';
import {
  backendGraphViewToRoadmapGraphView,
  backendRelationToRoadmapRelation,
} from './graph-view.mapper';

function graphView(overrides: Partial<BackendGraphView> = {}): BackendGraphView {
  return {
    roadmapId: 'r-1',
    courseId: 'c-1',
    nodes: [],
    edges: [],
    layout: { sections: [], hiddenTypes: [] },
    ...overrides,
  };
}

const translate = (key: string): string => `t:${key}`;

describe('graph-view.mapper', () => {
  it('maps the nodes with their saved position, keeping null when the teacher never moved them', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        nodes: [
          {
            id: 'n-1',
            sectionId: 's-1',
            type: 'PRACTICAL_CHALLENGE',
            name: 'Práctica 1',
            sortOrder: 2,
            mandatory: true,
            available: false,
            livesPolicy: 'RECOVERY',
            iconKey: 'GENERIC_SWORD',
            x: 120,
            y: 40,
          },
          {
            id: 'n-2',
            sectionId: 's-1',
            type: 'CONTENT',
            name: 'Lectura',
            sortOrder: 1,
            mandatory: false,
            available: true,
            iconKey: null,
            x: null,
            y: null,
          },
        ],
      }),
    );

    expect(view.nodes[0]).toMatchObject({
      id: 'n-1',
      label: 'Práctica 1',
      groupId: 's-1',
      type: 'practical-challenge',
      mandatory: true,
      available: false,
      sortOrder: 2,
      livesPolicy: 'RECOVERY',
      iconKey: 'generic_sword',
      x: 120,
      y: 40,
      disabled: true,
      variant: 'muted',
    });
    expect(view.nodes[1]).toMatchObject({ x: null, y: null, type: 'theory', variant: 'default' });
  });

  it('marks the start and end nodes as boundaries instead of activities of the catalog', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        nodes: [
          {
            id: 'start',
            sectionId: 's-1',
            type: 'START',
            name: 'Bienvenidos',
            sortOrder: 1,
            mandatory: true,
            available: true,
            x: null,
            y: null,
          },
          {
            id: 'end',
            sectionId: 's-1',
            type: 'END',
            name: 'Felicitaciones',
            sortOrder: 9,
            mandatory: true,
            available: false,
            x: null,
            y: null,
          },
        ],
      }),
    );

    expect(view.nodes[0]).toMatchObject({ boundary: 'start', label: 'Bienvenidos' });
    expect(view.nodes[0].type).toBeUndefined();
    expect(view.nodes[1]).toMatchObject({ boundary: 'end', disabled: true });
    expect(view.nodes[1].type).toBeUndefined();
  });

  it('maps the units of the layout into groups, with the visibility the API resolved', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        layout: {
          sections: [
            { id: 's-1', name: 'Unidad 1', sortOrder: 1, visible: true, biome: 'MEADOW' },
            { id: 's-2', name: 'Unidad 2', sortOrder: 2, visible: false, biome: null },
          ],
          hiddenTypes: [],
        },
      }),
    );

    expect(view.groups).toEqual([
      {
        id: 's-1',
        label: 'Unidad 1',
        parentId: null,
        collapsed: false,
        visible: true,
        sortOrder: 1,
      },
      {
        id: 's-2',
        label: 'Unidad 2',
        parentId: null,
        collapsed: false,
        visible: false,
        sortOrder: 2,
      },
    ]);
  });

  it('draws requires as a solid edge and only the informative relations dotted', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        edges: [
          {
            id: 'e-1',
            sourceId: 'n-1',
            targetId: 'n-2',
            relationType: 'requires',
            label: null,
            visible: true,
            affectsUnlock: true,
          },
          {
            id: 'e-2',
            sourceId: 'n-1',
            targetId: 'n-3',
            relationType: 'recommends',
            label: null,
            visible: true,
            affectsUnlock: false,
          },
          {
            id: 'e-3',
            sourceId: 'n-1',
            targetId: 'n-4',
            relationType: 'related_to',
            label: 'Mismo tema',
            visible: true,
            affectsUnlock: false,
          },
        ],
        layout: {
          sections: [],
          hiddenTypes: ['belongs_to'],
        },
      }),
      translate,
    );

    expect(view.edges[0]).toMatchObject({
      relationType: 'REQUIRES',
      lineStyle: 'solid',
      directed: true,
      affectsUnlock: true,
      label: 't:courseMap.edgeTypes.REQUIRES',
      variant: 'default',
    });
    expect(view.edges[1]).toMatchObject({ relationType: 'RECOMMENDS', lineStyle: 'dashed' });
    expect(view.edges[2]).toMatchObject({
      relationType: 'RELATED_TO',
      lineStyle: 'dotted',
      directed: false,
      label: 'Mismo tema',
    });
    expect(view.hiddenTypes).toEqual(['BELONGS_TO']);
  });

  it('keeps a relation the front does not know instead of dropping the edge', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        edges: [
          {
            id: 'e-1',
            sourceId: 'n-1',
            targetId: 'n-2',
            relationType: 'depends_on' as never,
            label: 'Depende de',
            visible: true,
            affectsUnlock: false,
          },
        ],
      }),
      translate,
    );

    expect(view.edges[0]).toMatchObject({ label: 'Depende de', lineStyle: 'solid' });
    expect(view.edges[0].relationType).toBeUndefined();
  });

  it('greys out a hidden relation and keeps it readable for the teacher', () => {
    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        edges: [
          {
            id: 'e-1',
            sourceId: 'n-1',
            targetId: 'n-2',
            relationType: 'recommends',
            label: null,
            visible: false,
            affectsUnlock: false,
          },
        ],
        layout: { sections: [], hiddenTypes: ['recommends'] },
      }),
      translate,
    );

    expect(view.edges[0]).toMatchObject({
      relationType: 'RECOMMENDS',
      variant: 'muted',
      label: 't:courseMap.edgeTypes.RECOMMENDS (t:courseMap.hiddenEdge)',
    });
  });

  it('draws each of the five catalog types with its own line style and direction', () => {
    const relationTypes = [
      'requires',
      'recommends',
      'belongs_to',
      'part_of',
      'related_to',
    ] as const;

    const view = backendGraphViewToRoadmapGraphView(
      graphView({
        edges: relationTypes.map((relationType, index) => ({
          id: `e-${index}`,
          sourceId: 'n-1',
          targetId: `n-${index + 2}`,
          relationType,
          label: null,
          visible: true,
          affectsUnlock: relationType === 'requires',
        })),
      }),
      translate,
    );

    expect(view.edges.map(edge => edge.relationType)).toEqual([
      'REQUIRES',
      'RECOMMENDS',
      'BELONGS_TO',
      'PART_OF',
      'RELATED_TO',
    ]);
    expect(view.edges.map(edge => edge.lineStyle)).toEqual([
      'solid',
      'dashed',
      'dotted',
      'dotted',
      'dotted',
    ]);
    // `related_to` is the only symmetric type: the map draws it without an arrow.
    expect(view.edges.map(edge => edge.directed)).toEqual([true, true, true, true, false]);
    expect(view.edges.map(edge => edge.affectsUnlock)).toEqual([true, false, false, false, false]);
  });

  describe('backendRelationToRoadmapRelation', () => {
    it('maps a created relation of every informative type', () => {
      const relationTypes = ['recommends', 'belongs_to', 'part_of', 'related_to'] as const;

      for (const relationType of relationTypes) {
        const relation = backendRelationToRoadmapRelation({
          id: `rel-${relationType}`,
          element: 'node',
          sourceId: 'n-1',
          targetId: 'n-2',
          relationType,
          label: null,
          visible: true,
          affectsUnlock: false,
        });

        expect(relation).toMatchObject({
          id: `rel-${relationType}`,
          sourceId: 'n-1',
          targetId: 'n-2',
          visible: true,
          affectsUnlock: false,
        });
        expect(relation?.relationType).toBe(catalogRelationTypeOf(relationType));
      }
    });

    it('keeps the own name of the edge when the API sends one', () => {
      const relation = backendRelationToRoadmapRelation({
        id: 'rel-1',
        sourceId: 'n-1',
        targetId: 'n-2',
        relationType: 'recommends',
        label: 'Conviene leerlo antes',
        visible: false,
        affectsUnlock: false,
      });

      expect(relation).toMatchObject({ label: 'Conviene leerlo antes', visible: false });
    });

    it('returns null for a type outside the catalog instead of guessing one', () => {
      const relation = backendRelationToRoadmapRelation({
        id: 'rel-1',
        sourceId: 'n-1',
        targetId: 'n-2',
        relationType: 'depends_on' as never,
        label: null,
        visible: true,
        affectsUnlock: false,
      });

      expect(relation).toBeNull();
    });
  });
});
