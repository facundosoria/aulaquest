import { describe, expect, it } from 'vitest';

import type { Activity, Connection, Section } from './roadmap.models';
import {
  CATALOG_TO_WIRE_RELATION,
  type CatalogEdgeMetadata,
  catalogRelationTypeOf,
  closesRequiresCycle,
  CREATEABLE_RELATION_TYPES,
  DEFAULT_RELATION_TYPE,
  isCatalogRelationType,
  mapActivitiesToGraphNodes,
  mapConnectionsToGraphEdges,
  mapSectionsToGraphGroups,
  RELATION_LINE_STYLE,
  resolveNodeVariant,
  validateGraphConnection,
} from './generic-graph.models';

describe('generic-graph.models', () => {
  const dummySections: Section[] = [
    {
      id: 'sec-1',
      name: 'Unidad 1: Introducción',
      order: 1,
      xpThreshold: 0,
      activities: [
        {
          id: 'act-1',
          name: 'Conceptos Básicos',
          type: 'theory',
          available: true,
          positionX: 0,
          positionY: 0,
          isMandatory: true,
          allowedRetries: 3,
        },
        {
          id: 'act-2',
          name: 'Práctica Inicial',
          type: 'practical-challenge',
          available: true,
          positionX: 100,
          positionY: 0,
          isMandatory: false,
          allowedRetries: 3,
        },
      ],
    },
    {
      id: 'sec-2',
      name: 'Unidad 2: Avanzado',
      order: 2,
      xpThreshold: 100,
      activities: [
        {
          id: 'act-3',
          name: 'Jefe Final',
          type: 'boss',
          available: true,
          positionX: 200,
          positionY: 0,
          isMandatory: true,
          allowedRetries: 3,
        },
        {
          id: 'act-4',
          name: 'Nodo Bloqueado',
          type: 'theory',
          available: false,
          positionX: 300,
          positionY: 0,
          isMandatory: true,
          allowedRetries: 3,
        },
      ],
    },
  ];

  describe('mapSectionsToGraphGroups', () => {
    it('maps sections to generic groups and flags collapsed status', () => {
      const groups = mapSectionsToGraphGroups(dummySections, ['sec-2']);
      expect(groups).toEqual([
        {
          id: 'sec-1',
          label: 'Unidad 1: Introducción',
          parentId: null,
          collapsed: false,
        },
        {
          id: 'sec-2',
          label: 'Unidad 2: Avanzado',
          parentId: null,
          collapsed: true,
        },
      ]);
    });
  });

  describe('resolveNodeVariant', () => {
    const baseAct: Activity = {
      id: 'act-test',
      name: 'Test',
      type: 'theory',
      available: true,
      positionX: 0,
      positionY: 0,
      isMandatory: true,
      allowedRetries: 3,
    };

    it('returns success for passed activities', () => {
      expect(resolveNodeVariant(baseAct, ['act-test'], [])).toBe('success');
    });

    it('returns muted for unavailable activities', () => {
      expect(resolveNodeVariant({ ...baseAct, available: false }, [], [])).toBe('muted');
      expect(resolveNodeVariant({ ...baseAct, challengeUnavailable: true }, [], [])).toBe('muted');
      expect(resolveNodeVariant({ ...baseAct, challengePublished: false }, [], [])).toBe('muted');
    });

    it('returns accent for visited activities', () => {
      expect(resolveNodeVariant(baseAct, [], ['act-test'])).toBe('accent');
    });

    it('returns danger for boss activities', () => {
      expect(resolveNodeVariant({ ...baseAct, type: 'boss' }, [], [])).toBe('danger');
    });

    it('returns default for standard activities', () => {
      expect(resolveNodeVariant(baseAct, [], [])).toBe('default');
    });
  });

  describe('mapActivitiesToGraphNodes', () => {
    it('transforms course activities into GenericGraphNode items', () => {
      const nodes = mapActivitiesToGraphNodes(dummySections, ['act-1'], ['act-1']);
      expect(nodes).toHaveLength(4);

      const node1 = nodes.find(n => n.id === 'act-1')!;
      expect(node1.label).toBe('Conceptos Básicos');
      expect(node1.groupId).toBe('sec-1');
      expect(node1.variant).toBe('success');
      expect(node1.disabled).toBe(false);

      const node4 = nodes.find(n => n.id === 'act-4')!;
      expect(node4.disabled).toBe(true);
      expect(node4.variant).toBe('muted');
    });
  });

  describe('mapConnectionsToGraphEdges', () => {
    const connections: Connection[] = [
      { id: 'conn-1', nodeOriginId: 'act-1', nodeDestinationId: 'act-2' },
    ];

    it('maps roadmap connections to REQUIRES edges with solid line', () => {
      const edges = mapConnectionsToGraphEdges(
        connections,
        undefined,
        undefined,
        key => `T:${key}`,
      );
      expect(edges).toHaveLength(1);
      expect(edges[0]).toEqual({
        id: 'conn-1',
        source: 'act-1',
        target: 'act-2',
        label: 'T:courseMap.edgeTypes.REQUIRES',
        lineStyle: 'solid',
        directed: true,
        variant: 'default',
        relationType: 'REQUIRES',
      });
    });

    it('maps custom catalog relations with proper lineStyle, direction, and muted variant when hidden', () => {
      const customEdges: CatalogEdgeMetadata[] = [
        {
          id: 'custom-rec',
          source: 'act-1',
          target: 'act-3',
          relationType: 'RECOMMENDS',
          visible: true,
        },
        {
          id: 'custom-rel',
          source: 'act-2',
          target: 'act-3',
          relationType: 'RELATED_TO',
          visible: false,
          label: 'Mismo tema',
        },
      ];

      const edges = mapConnectionsToGraphEdges(connections, customEdges, ['REQUIRES'], k =>
        k === 'courseMap.hiddenEdge' ? 'oculta' : k,
      );

      // conn-1 is in hiddenTypes so it gets muted
      expect(edges[0].variant).toBe('muted');
      expect(edges[0].label).toContain('(oculta)');

      // custom-rec is RECOMMENDS -> dashed, directed
      const recEdge = edges.find(e => e.id === 'custom-rec')!;
      expect(recEdge.lineStyle).toBe('dashed');
      expect(recEdge.directed).toBe(true);

      // custom-rel is RELATED_TO -> dotted, undirected, visible=false -> muted
      const relEdge = edges.find(e => e.id === 'custom-rel')!;
      expect(relEdge.lineStyle).toBe('dotted');
      expect(relEdge.directed).toBe(false);
      expect(relEdge.variant).toBe('muted');
      expect(relEdge.label).toBe('Mismo tema (oculta)');
    });
  });

  describe('validateGraphConnection', () => {
    const nodes = [
      { id: 'n1', kind: 'node' },
      { id: 'n2', kind: 'node' },
      { id: 'n3', kind: 'node' },
      { id: 's1', kind: 'section' },
    ];

    it('rejects empty or self connections', () => {
      expect(validateGraphConnection('', 'n2', nodes, [])).toBe(false);
      expect(validateGraphConnection('n1', 'n1', nodes, [])).toBe(false);
    });

    it('rejects connections with non-existent nodes', () => {
      expect(validateGraphConnection('n1', 'unknown', nodes, [])).toBe(false);
    });

    it('rejects cross-level connections (e.g. section to node)', () => {
      expect(validateGraphConnection('s1', 'n1', nodes, [])).toBe(false);
    });

    it('rejects duplicate connections', () => {
      const existing: Connection[] = [{ id: 'c1', nodeOriginId: 'n1', nodeDestinationId: 'n2' }];
      expect(validateGraphConnection('n1', 'n2', nodes, existing)).toBe(false);
    });

    it('detects and rejects cycles', () => {
      // Chain: n1 -> n2 -> n3
      const existing: Connection[] = [
        { id: 'c1', nodeOriginId: 'n1', nodeDestinationId: 'n2' },
        { id: 'c2', nodeOriginId: 'n2', nodeDestinationId: 'n3' },
      ];
      // Connecting n3 -> n1 would create a cycle (n1 -> n2 -> n3 -> n1)
      expect(validateGraphConnection('n3', 'n1', nodes, existing)).toBe(false);
      // But connecting n1 -> n3 is a transitive shortcut, not a cycle
      expect(validateGraphConnection('n1', 'n3', nodes, existing)).toBe(true);
    });

    it('rejects a second relation of the same type but allows another type on the same pair', () => {
      const existing = [
        { nodeOriginId: 'n1', nodeDestinationId: 'n2', relationType: 'RECOMMENDS' as const },
      ];

      expect(validateGraphConnection('n1', 'n2', nodes, existing, 'RECOMMENDS')).toBe(false);
      expect(validateGraphConnection('n1', 'n2', nodes, existing, 'RELATED_TO')).toBe(true);
    });

    it('keeps the requires cycle rule: an informative type may close a loop', () => {
      const chain = [
        { nodeOriginId: 'n1', nodeDestinationId: 'n2', relationType: 'REQUIRES' as const },
        { nodeOriginId: 'n2', nodeDestinationId: 'n3', relationType: 'REQUIRES' as const },
      ];

      expect(validateGraphConnection('n3', 'n1', nodes, chain, 'REQUIRES')).toBe(false);
      // A `recommends` back to the start does not block anything, so the backend stores it.
      expect(validateGraphConnection('n3', 'n1', nodes, chain, 'RECOMMENDS')).toBe(true);
    });

    it('ignores informative links when it checks a requires cycle', () => {
      const links = [
        { nodeOriginId: 'n1', nodeDestinationId: 'n2', relationType: 'RECOMMENDS' as const },
      ];

      expect(validateGraphConnection('n2', 'n1', nodes, links, 'REQUIRES')).toBe(true);
      expect(closesRequiresCycle('n2', 'n1', links)).toBe(false);
    });

    it('detects a requires cycle through closesRequiresCycle', () => {
      const links = [{ nodeOriginId: 'n1', nodeDestinationId: 'n2' }];

      expect(closesRequiresCycle('n2', 'n1', links)).toBe(true);
      expect(closesRequiresCycle('n1', 'n2', links)).toBe(false);
    });
  });

  describe('relation catalog', () => {
    it('offers exactly the five closed types, requires first', () => {
      expect(CREATEABLE_RELATION_TYPES).toEqual([
        'REQUIRES',
        'RECOMMENDS',
        'BELONGS_TO',
        'PART_OF',
        'RELATED_TO',
      ]);
      expect(DEFAULT_RELATION_TYPE).toBe('REQUIRES');
    });

    it('maps every catalog type to its wire value and back', () => {
      for (const type of CREATEABLE_RELATION_TYPES) {
        const wireValue = CATALOG_TO_WIRE_RELATION[type];

        expect(catalogRelationTypeOf(wireValue)).toBe(type);
        expect(isCatalogRelationType(wireValue)).toBe(true);
      }
    });

    it('rejects a type outside the catalog', () => {
      expect(catalogRelationTypeOf('depends_on')).toBeUndefined();
      expect(isCatalogRelationType('depends_on')).toBe(false);
      expect(isCatalogRelationType('')).toBe(false);
    });

    it('draws only requires as a solid line', () => {
      expect(RELATION_LINE_STYLE.REQUIRES).toBe('solid');
      expect(RELATION_LINE_STYLE.RECOMMENDS).toBe('dashed');
      expect(RELATION_LINE_STYLE.BELONGS_TO).toBe('dotted');
      expect(RELATION_LINE_STYLE.PART_OF).toBe('dotted');
      expect(RELATION_LINE_STYLE.RELATED_TO).toBe('dotted');
    });
  });
});
