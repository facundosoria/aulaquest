import { describe, expect, it } from 'vitest';

import {
  backendCourseMaterialsToCourseMaterials,
  backendIconKeyToFront,
  backendMaterialToUnitMaterial,
  backendNodeDetailToNodeDetail,
  backendNodeToActivity,
  backendProgressToProgress,
  backendRoadmapToRoadmap,
  backendSectionToSection,
  backendRulesToNodeRules,
  backendNodeTypeToFront,
  backendNodeTypeToBoundary,
  frontIconKeyToBackend,
  frontNodeTypeToBackend,
  fromBackendBiome,
  fromBackendRule,
  toBackendNodeBody,
  toBackendNodePatchBody,
  toBackendRulesBody,
  toBackendRuleTreeBody,
  toBackendBiome,
  toBackendSectionBody,
  toMaterialStatus,
  toNodeBlockReason,
} from './roadmap-mapper';
import type { NodeBlockReason } from '../roadmap/roadmap.models';
import { NODE_TYPES } from '../roadmap/roadmap.models';
import {
  BackendBiome,
  BackendMissingRule,
  BackendNodeProgressView,
  BackendRoadmapResponse,
} from './backend-roadmap.dto';

describe('roadmap-mapper', () => {
  it('reads the rules of a unit, and leaves a unit without them open', () => {
    const withRules = backendSectionToSection({
      id: 's-2',
      name: 'Unidad 2',
      sortOrder: 2,
      prerequisiteMode: 'OR',
      prerequisiteSectionIds: ['s-1'],
      nodes: [],
    });
    const open = backendSectionToSection({ id: 's-1', name: 'Unidad 1', sortOrder: 1, nodes: [] });

    expect(withRules.prerequisiteMode).toBe('OR');
    expect(withRules.prerequisiteSectionIds).toEqual(['s-1']);
    expect(open.prerequisiteSectionIds).toBeUndefined();
    expect(open.prerequisiteMode).toBeUndefined();
  });

  it('keeps the subsections a unit nests, with their own nodes (HU-58)', () => {
    const unit = backendSectionToSection({
      id: 's-2',
      name: 'Unidad 2',
      sortOrder: 2,
      nodes: [],
      subsections: [{ id: 's-3', name: 'Bosque', sortOrder: 1, nodes: [] }],
    });
    const plain = backendSectionToSection({ id: 's-1', name: 'Unidad 1', sortOrder: 1, nodes: [] });

    expect(unit.subsections?.map(s => s.name)).toEqual(['Bosque']);
    expect(plain.subsections).toBeUndefined();
  });

  it('translates every front node type to its backend counterpart', () => {
    expect(frontNodeTypeToBackend('theory')).toBe('CONTENT');
    expect(frontNodeTypeToBackend('theoretical-challenge')).toBe('THEORETICAL_CHALLENGE');
    expect(frontNodeTypeToBackend('practical-challenge')).toBe('PRACTICAL_CHALLENGE');
    expect(frontNodeTypeToBackend('boss')).toBe('EXAM');
    expect(frontNodeTypeToBackend('milestone')).toBe('UNIT');
  });

  it('translates every backend node type back to its front counterpart', () => {
    expect(backendNodeTypeToFront('CONTENT')).toBe('theory');
    expect(backendNodeTypeToFront('THEORETICAL_CHALLENGE')).toBe('theoretical-challenge');
    expect(backendNodeTypeToFront('PRACTICAL_CHALLENGE')).toBe('practical-challenge');
    expect(backendNodeTypeToFront('EXAM')).toBe('boss');
    expect(backendNodeTypeToFront('UNIT')).toBe('milestone');
  });

  it('reads the unit boundaries of the wire as boundaries, never as activities (HU-64)', () => {
    const start = backendNodeToActivity({
      id: 'start-1',
      type: 'START',
      name: 'Bienvenidos',
      sortOrder: 0,
      mandatory: true,
    });
    const end = backendNodeToActivity({
      id: 'end-1',
      type: 'END',
      name: 'Fin de la unidad',
      sortOrder: 9,
      mandatory: true,
      available: false,
    });

    expect(start).toMatchObject({
      id: 'start-1',
      name: 'Bienvenidos',
      boundary: 'start',
      positionX: 0,
      positionY: 0,
      sortOrder: 0,
    });
    expect(end).toMatchObject({ boundary: 'end', available: false });

    // A boundary is not an activity: no catalog type, no rule, no challenge, no retries.
    expect(start.type).toBeUndefined();
    expect(end.type).toBeUndefined();
    expect(start.prerequisiteMode).toBeUndefined();
    expect(start.challengeId).toBeUndefined();
  });

  it('keeps the text of a unit boundary, its only content (HU-64)', () => {
    const start = backendNodeToActivity({
      id: 'start-1',
      type: 'START',
      name: 'Bienvenidos',
      description: 'En esta unidad vas a ver amenazas.',
      sortOrder: 0,
      mandatory: false,
    });
    const end = backendNodeToActivity({
      id: 'end-1',
      type: 'END',
      name: 'Felicitaciones',
      sortOrder: 0,
      mandatory: false,
    });

    expect(start.description).toBe('En esta unidad vas a ver amenazas.');
    expect(end).not.toHaveProperty('description');
  });

  it('keeps the editable types free of boundaries in both directions', () => {
    for (const type of NODE_TYPES) {
      expect(frontNodeTypeToBackend(type)).not.toBe('START');
      expect(frontNodeTypeToBackend(type)).not.toBe('END');
    }
    expect(backendNodeTypeToFront('START')).toBeUndefined();
    expect(backendNodeTypeToFront('END')).toBeUndefined();
    expect(backendNodeTypeToBoundary('START')).toBe('start');
    expect(backendNodeTypeToBoundary('END')).toBe('end');
    expect(backendNodeTypeToBoundary('CONTENT')).toBeUndefined();
  });

  it('maps a backend node to a front activity with backend defaults', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'THEORETICAL_CHALLENGE',
      name: 'Quiz',
      sortOrder: 1,
      mandatory: true,
      challengeId: 'ch-1',
      livesPolicy: 'RECOVERY',
    });

    expect(activity).toEqual({
      id: 'n-1',
      name: 'Quiz',
      type: 'theoretical-challenge',
      isMandatory: true,
      challengeId: 'ch-1',
      positionX: 0,
      positionY: 0,
      sortOrder: 1,
      prerequisiteMode: 'AND',
      livesPolicy: 'RECOVERY',
      available: true,
      challengePublished: true,
    });
    // An editable node is never a boundary (HU-64).
    expect(activity.boundary).toBeUndefined();
  });

  it('keeps the backend availability flag when present', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 1,
      mandatory: false,
      available: false,
    });

    expect(activity.available).toBe(false);
  });

  it('carries the mark of a challenge the Motor archived (T-32.1, T-32.2)', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'PRACTICAL_CHALLENGE',
      name: 'Desafío de Funciones',
      sortOrder: 3,
      mandatory: false,
      challengeId: 'ch-old',
      available: false,
      challengeUnavailable: true,
    });

    expect(activity.challengeUnavailable).toBe(true);
    expect(activity.available).toBe(false);
  });

  it('keeps a node that is on but whose challenge is not published apart from `available`', () => {
    const base = {
      id: 'n-1',
      type: 'PRACTICAL_CHALLENGE' as const,
      name: 'Desafío de Funciones',
      sortOrder: 3,
      mandatory: false,
      challengeId: 'ch-1',
    };

    const waiting = backendNodeToActivity({ ...base, available: true, challengePublished: false });
    expect(waiting.available).toBe(true);
    expect(waiting.challengePublished).toBe(false);
    // A backend that does not send the flag yet reads as published.
    expect(backendNodeToActivity(base).challengePublished).toBe(true);
  });

  it('carries whether the node uses the AI, and adds no key when the backend omits it', () => {
    const withAi = backendNodeToActivity({
      id: 'n-1',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 1,
      mandatory: true,
      usesAi: true,
    });
    const withoutAi = backendNodeToActivity({
      id: 'n-2',
      type: 'CONTENT',
      name: 'Intro 2',
      sortOrder: 2,
      mandatory: true,
    });

    expect(withAi.usesAi).toBe(true);
    // Absent means off, but the key stays out so older nodes keep their shape.
    expect('usesAi' in withoutAi).toBe(false);
  });

  it('reads ai_mode and agent_level, and shows an old node that uses the AI as the tutor', () => {
    const node = {
      id: 'n-1',
      type: 'CONTENT' as const,
      name: 'Intro',
      sortOrder: 1,
      mandatory: true,
    };

    const agent = backendNodeToActivity({
      ...node,
      usesAi: true,
      aiMode: 'AGENT',
      agentLevel: 'ASSISTED',
    });
    const backfilled = backendNodeToActivity({ ...node, usesAi: true });
    const tutor = backendNodeToActivity({
      ...node,
      usesAi: true,
      aiMode: 'TUTOR',
      agentLevel: 'AGENTIC',
    });
    const unknown = backendNodeToActivity({ ...node, usesAi: true, aiMode: 'COPILOT' });
    const off = backendNodeToActivity({ ...node, usesAi: false, aiMode: 'TUTOR' });

    expect(agent).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' });
    expect(backfilled).toMatchObject({ usesAi: true, aiMode: 'TUTOR' });
    // A level only means something for the agent.
    expect('agentLevel' in tutor).toBe(false);
    expect(unknown.aiMode).toBe('TUTOR');
    expect('aiMode' in off).toBe(false);
  });

  it('reads the read-only AI lock, and treats an absent or false one as unlocked', () => {
    const node = {
      id: 'n-1',
      type: 'PRACTICAL_CHALLENGE' as const,
      name: 'Exam',
      sortOrder: 1,
      mandatory: true,
    };

    expect(backendNodeToActivity({ ...node, aiLocked: true }).aiLocked).toBe(true);
    expect('aiLocked' in backendNodeToActivity({ ...node, aiLocked: false })).toBe(false);
    expect('aiLocked' in backendNodeToActivity({ ...node, aiLocked: null })).toBe(false);
    expect('aiLocked' in backendNodeToActivity(node)).toBe(false);
  });

  it('carries the linked Courses material of a content node (HU-04)', () => {
    const linked = backendNodeToActivity({
      id: 'n-1',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 1,
      mandatory: true,
      contentId: 'mat-1',
    });
    const unlinked = backendNodeToActivity({
      id: 'n-2',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 2,
      mandatory: true,
      contentId: null,
    });

    expect(linked.contentId).toBe('mat-1');
    expect(unlinked.contentId).toBeUndefined();
  });

  it('translates every front icon key to its backend counterpart and back (HU-43)', () => {
    expect(frontIconKeyToBackend('generic_sword')).toBe('GENERIC_SWORD');
    expect(backendIconKeyToFront('GENERIC_SWORD')).toBe('generic_sword');
    expect(backendIconKeyToFront(undefined)).toBeUndefined();
  });

  it('maps the backend icon key onto the front activity (HU-43, T-43.2)', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'PRACTICAL_CHALLENGE',
      name: 'Lab',
      sortOrder: 1,
      mandatory: true,
      iconKey: 'GENERIC_GEM',
    });

    expect(activity.iconKey).toBe('generic_gem');
  });

  it('keeps the backend prerequisite mode when present', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 0,
      mandatory: false,
      prerequisiteMode: 'OR',
    });

    expect(activity.prerequisiteMode).toBe('OR');
  });

  it('rebuilds sections and connections from a backend roadmap', () => {
    const dto: BackendRoadmapResponse = {
      id: 'r-1',
      courseId: 'c-1',
      archived: false,
      sections: [
        {
          id: 's-1',
          name: 'Unit',
          sortOrder: 1,
          nodes: [
            {
              id: 'n-1',
              type: 'CONTENT',
              name: 'Intro',
              sortOrder: 1,
              mandatory: false,
            },
            {
              id: 'n-2',
              type: 'EXAM',
              name: 'Final',
              sortOrder: 2,
              mandatory: true,
              prerequisiteMode: 'OR',
              prerequisiteNodeIds: ['n-1'],
            },
          ],
        },
      ],
    };

    const roadmap = backendRoadmapToRoadmap('c-1', dto);

    expect(roadmap.courseCohortId).toBe('c-1');
    expect(roadmap.name).toBe('c-1');
    expect(roadmap.sections[0]?.order).toBe(1);
    expect(roadmap.sections[0]?.activities.map(activity => activity.id)).toEqual(['n-1', 'n-2']);
    expect(roadmap.connections).toEqual([
      { id: 'n-1->n-2', nodeOriginId: 'n-1', nodeDestinationId: 'n-2' },
    ]);
    expect(roadmap.archived).toBe(false);
  });

  it('arrives without edges while the backend omits prerequisiteNodeIds', () => {
    const roadmap = backendRoadmapToRoadmap('c-1', {
      id: 'r-1',
      courseId: 'c-1',
      archived: false,
      sections: [
        {
          id: 's-1',
          name: 'Unit',
          sortOrder: 1,
          nodes: [{ id: 'n-1', type: 'CONTENT', name: 'Intro', sortOrder: 1, mandatory: false }],
        },
      ],
    });

    expect(roadmap.connections).toEqual([]);
  });

  it('round-trips every biome the editor produces, and none = meadow (null)', () => {
    for (const biome of [
      'Forest',
      'Desert',
      'Snow',
      'Nether',
      'Space',
      'Japan',
      'Cyberpunk',
      'Cemetery',
      'pirate',
    ] as const) {
      expect(fromBackendBiome(toBackendBiome(biome))).toBe(biome);
    }
    expect(toBackendBiome('Nether')).toBe('LAVA');
    expect(toBackendBiome('Space')).toBe('SPACE');
    expect(toBackendBiome('Japan')).toBe('JAPAN');
    expect(toBackendBiome('Cyberpunk')).toBe('CYBERPUNK');
    expect(toBackendBiome('Forest')).toBe('MEADOW');
    // Mock-only biome with no map of its own: drawn and saved as meadow
    expect(toBackendBiome('Sandstone')).toBe('MEADOW');
    expect(toBackendBiome('Zombie')).toBe('ZOMBIE');
    expect(fromBackendBiome('ZOMBIE')).toBe('Zombie');
    expect(toBackendBiome('Cemetery')).toBe('CEMETERY');
    expect(fromBackendBiome('CEMETERY')).toBe('Cemetery');
    expect(toBackendBiome(undefined)).toBeNull();
    expect(fromBackendBiome(null)).toBeUndefined();
    expect(fromBackendBiome(undefined)).toBeUndefined();
    // A biome the front does not know yet (the backend enum can grow first) draws as meadow
    expect(fromBackendBiome('ATLANTIS' as BackendBiome)).toBeUndefined();
  });

  it('reads backend PIRATE_ISLAND as front pirate instead of meadow', () => {
    expect(fromBackendBiome('PIRATE_ISLAND')).toBe('pirate');
    expect(toBackendBiome('pirate')).toBe('PIRATE_ISLAND');
  });

  it('builds backend section and node bodies with known fields only', () => {
    // The biome always goes (null when none is chosen): the PUT is a full replacement
    expect(toBackendSectionBody('Unit', 2, undefined)).toEqual({
      name: 'Unit',
      sortOrder: 2,
      biome: null,
    });
    expect(toBackendSectionBody('Moon', 3, 'Space')).toEqual({
      name: 'Moon',
      sortOrder: 3,
      biome: 'SPACE',
    });
    expect(
      toBackendNodeBody(
        { name: 'Lab', type: 'practical-challenge', isMandatory: true, allowedRetries: 2 },
        1,
      ),
    ).toEqual({
      type: 'PRACTICAL_CHALLENGE',
      name: 'Lab',
      sortOrder: 1,
      mandatory: true,
      allowedRetries: 2,
    });
    expect(toBackendRulesBody('OR', ['n-1'])).toEqual({ mode: 'OR', prerequisiteNodeIds: ['n-1'] });
  });

  it('maps backend editor fields into the activity (T-41.2)', () => {
    const activity = backendNodeToActivity({
      id: 'n-1',
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 1,
      mandatory: false,
      description: 'What is a roadmap',
      difficulty: 'BASIC',
      resourceUrl: 'https://example.test/m.pdf',
      resourceType: 'pdf',
      positionX: 3,
      positionY: 7,
      biome: 'Desert',
    });

    expect(activity.description).toBe('What is a roadmap');
    expect(activity.difficulty).toBe('BASIC');
    expect(activity.resourceUrl).toBe('https://example.test/m.pdf');
    expect(activity.resourceType).toBe('pdf');
    expect(activity.positionX).toBe(3);
    expect(activity.positionY).toBe(7);
    expect(activity.biome).toBe('Desert');
  });

  it('builds the node body with the backend icon key when chosen (HU-43)', () => {
    expect(
      toBackendNodeBody(
        {
          name: 'Lab',
          type: 'practical-challenge',
          isMandatory: true,
          allowedRetries: 2,
          iconKey: 'generic_sword',
        },
        1,
      ),
    ).toEqual({
      type: 'PRACTICAL_CHALLENGE',
      name: 'Lab',
      sortOrder: 1,
      mandatory: true,
      iconKey: 'GENERIC_SWORD',
      allowedRetries: 2,
    });
  });

  it('builds a partial PATCH body omitting undefined fields (T-41.1)', () => {
    expect(toBackendNodePatchBody({ name: 'Quiz' })).toEqual({ name: 'Quiz' });
    expect(toBackendNodePatchBody({ livesPolicy: 'RECOVERY' })).toEqual({
      livesPolicy: 'RECOVERY',
    });
    expect(toBackendNodePatchBody({ sortOrder: 2 })).toEqual({ sortOrder: 2 });
    expect(toBackendNodePatchBody({})).toEqual({});
    expect(toBackendNodePatchBody({ iconKey: 'generic_medal' })).toEqual({
      iconKey: 'GENERIC_MEDAL',
    });
    // The assistants of a node travel in the same PATCH: an empty list is «none» and `null` gives
    // the challenge's own back, so both have to reach the body.
    expect(toBackendNodePatchBody({ aiRoles: ['TUTOR'] })).toEqual({ aiRoles: ['TUTOR'] });
    expect(toBackendNodePatchBody({ aiRoles: [] })).toEqual({ aiRoles: [] });
    expect(toBackendNodePatchBody({ aiRoles: null })).toEqual({ aiRoles: null });
  });

  it('builds create and PATCH bodies with the editor fields (T-41.2)', () => {
    expect(
      toBackendNodeBody(
        {
          name: 'Intro',
          type: 'theory',
          isMandatory: false,
          allowedRetries: 0,
          description: 'What is a roadmap',
          difficulty: 'BASIC',
          resourceUrl: 'https://example.test/m.pdf',
          resourceType: 'pdf',
          positionX: 3,
          positionY: 7,
          biome: 'Desert',
        },
        1,
      ),
    ).toEqual({
      type: 'CONTENT',
      name: 'Intro',
      sortOrder: 1,
      mandatory: false,
      allowedRetries: 0,
      description: 'What is a roadmap',
      difficulty: 'BASIC',
      resourceUrl: 'https://example.test/m.pdf',
      resourceType: 'pdf',
      positionX: 3,
      positionY: 7,
      biome: 'Desert',
    });
    expect(
      toBackendNodePatchBody({ description: 'Other text', difficulty: 'ADVANCED', positionX: 4 }),
    ).toEqual({ description: 'Other text', difficulty: 'ADVANCED', positionX: 4 });
  });

  describe('availability window and challenge parameters (backend NodeRequest/SectionRequest)', () => {
    it('reads the window and the challenge parameters the backend sends', () => {
      const activity = backendNodeToActivity({
        id: 'n-1',
        type: 'PRACTICAL_CHALLENGE',
        name: 'Lab',
        sortOrder: 1,
        mandatory: true,
        availableFrom: '2026-01-10T10:00:00Z',
        availableUntil: '2026-02-10T10:00:00Z',
        allowedRetries: 2,
        timeLimitMinutes: 45,
      });

      expect(activity.availableFrom).toBe('2026-01-10T10:00:00Z');
      expect(activity.availableUntil).toBe('2026-02-10T10:00:00Z');
      expect(activity.allowedRetries).toBe(2);
      expect(activity.timeLimitMinutes).toBe(45);
    });

    it('keeps zero and drops null, because "no attempt" and "no override" are different answers', () => {
      const zero = backendNodeToActivity({
        id: 'n-1',
        type: 'PRACTICAL_CHALLENGE',
        name: 'Lab',
        sortOrder: 1,
        mandatory: true,
        availableFrom: '2026-01-10T10:00:00Z',
        availableUntil: null,
        allowedRetries: 0,
        timeLimitMinutes: null,
      });
      const unset = backendNodeToActivity({
        id: 'n-2',
        type: 'PRACTICAL_CHALLENGE',
        name: 'Quiz',
        sortOrder: 2,
        mandatory: true,
      });

      expect(zero.allowedRetries).toBe(0);
      expect(zero.availableUntil).toBeUndefined();
      expect(zero.timeLimitMinutes).toBeUndefined();
      expect('allowedRetries' in unset).toBe(false);
      expect('timeLimitMinutes' in unset).toBe(false);
      expect('availableFrom' in unset).toBe(false);
      expect('availableUntil' in unset).toBe(false);
    });

    it('reads the window of a unit, and leaves a unit without it as before', () => {
      const unit = backendSectionToSection({
        id: 's-1',
        name: 'Unidad 1',
        sortOrder: 1,
        availableFrom: '2026-01-10T10:00:00Z',
        availableUntil: '2026-02-10T10:00:00Z',
        nodes: [],
      });
      const open = backendSectionToSection({
        id: 's-2',
        name: 'Unidad 2',
        sortOrder: 2,
        nodes: [],
      });

      expect(unit.availableFrom).toBe('2026-01-10T10:00:00Z');
      expect(unit.availableUntil).toBe('2026-02-10T10:00:00Z');
      expect('availableFrom' in open).toBe(false);
      expect('availableUntil' in open).toBe(false);
    });

    it('sends the window and the challenge parameters on create', () => {
      const body = toBackendNodeBody(
        {
          name: 'Lab',
          type: 'practical-challenge',
          isMandatory: true,
          allowedRetries: 2,
          timeLimitMinutes: 45,
          availableFrom: '2026-01-10T10:00:00Z',
          availableUntil: '2026-02-10T10:00:00Z',
        },
        1,
      );

      expect(body).toEqual({
        type: 'PRACTICAL_CHALLENGE',
        name: 'Lab',
        sortOrder: 1,
        mandatory: true,
        allowedRetries: 2,
        timeLimitMinutes: 45,
        availableFrom: '2026-01-10T10:00:00Z',
        availableUntil: '2026-02-10T10:00:00Z',
      });
    });

    it('sends zero attempts, and omits what the front does not know', () => {
      const zero = toBackendNodeBody(
        { name: 'Lab', type: 'practical-challenge', isMandatory: true, allowedRetries: 0 },
        1,
      );
      const unknown = toBackendNodeBody(
        { name: 'Quiz', type: 'practical-challenge', isMandatory: true },
        2,
      );

      expect(zero.allowedRetries).toBe(0);
      expect('allowedRetries' in unknown).toBe(false);
      expect('timeLimitMinutes' in unknown).toBe(false);
      expect('availableFrom' in unknown).toBe(false);
      expect('availableUntil' in unknown).toBe(false);
    });

    it('sends the unit window with the body, because the PUT replaces the whole section', () => {
      expect(
        toBackendSectionBody('Unidad 1', 1, 'Desert', {
          availableFrom: '2026-01-10T10:00:00Z',
          availableUntil: '2026-02-10T10:00:00Z',
        }),
      ).toEqual({
        name: 'Unidad 1',
        sortOrder: 1,
        biome: 'DESERT',
        availableFrom: '2026-01-10T10:00:00Z',
        availableUntil: '2026-02-10T10:00:00Z',
      });
      // A unit without a window still sends the meaning "no bound" (absent on the wire), like the biome.
      const open = toBackendSectionBody('Unidad 2', 2, undefined);
      expect('availableFrom' in open).toBe(false);
      expect('availableUntil' in open).toBe(false);
    });
  });

  it('falls back to the requested ids when the rules response omits them', () => {
    expect(
      backendRulesToNodeRules(
        'n-2',
        { mode: 'AND', prerequisiteNodeIds: undefined as unknown as string[] },
        ['n-1'],
      ),
    ).toEqual({
      nodeId: 'n-2',
      mode: 'AND',
      prerequisiteNodeIds: ['n-1'],
    });
  });

  it('keeps the streak fields of the progress for the screen model (HU-73, T-73.3)', () => {
    const progress = backendProgressToProgress({
      studentId: 'stu-1',
      courseId: 'c-1',
      xpTotal: 120,
      currentLives: 2,
      currentStreak: 4,
      maxStreak: 9,
      nodes: [],
    });

    expect(progress.currentStreak).toBe(4);
    expect(progress.maxStreak).toBe(9);
  });

  it('falls back to 0 when the backend omits the streak fields, instead of leaking undefined (T-73.3)', () => {
    // An older backend (or the streak flag off) may not send them: the screen must never print
    // "undefined".
    const progress = backendProgressToProgress({
      studentId: 'stu-1',
      courseId: 'c-1',
      xpTotal: 120,
      currentLives: 2,
      nodes: [],
    });

    expect(progress.currentStreak).toBe(0);
    expect(progress.maxStreak).toBe(0);
  });

  describe('progress block reason (HU-14)', () => {
    const progressWith = (
      node: BackendNodeProgressView,
    ): ReturnType<typeof backendProgressToProgress> =>
      backendProgressToProgress({
        studentId: 'stu-1',
        courseId: 'c-1',
        xpTotal: 0,
        currentLives: 3,
        currentStreak: 0,
        maxStreak: 0,
        nodes: [node],
      });

    const known: NodeBlockReason[] = [
      'not_enrolled',
      'course_archived',
      'content_not_read',
      'prerequisite_pending',
      'unit_prerequisite_pending',
      'no_lives',
      'node_unavailable',
      'origin_unavailable',
      'challenge_unavailable',
      'challenge_not_published',
      'date_restricted',
      'exam_date_restricted',
      'group_restricted',
    ];
    for (const reason of known) {
      it(`keeps the known reason ${reason} on a locked node`, () => {
        expect(
          progressWith({ nodeId: 'n-1', status: 'locked', blockReason: reason }).nodes,
        ).toEqual([{ nodeId: 'n-1', status: 'locked', blockReason: reason }]);
      });
    }

    it('maps an unrecognized reason to unknown instead of breaking', () => {
      expect(
        progressWith({ nodeId: 'n-1', status: 'locked', blockReason: 'other_group' }).nodes,
      ).toEqual([{ nodeId: 'n-1', status: 'locked', blockReason: 'unknown' }]);
    });

    it('leaves the reason absent when the backend sends null or omits it', () => {
      expect(progressWith({ nodeId: 'n-1', status: 'locked', blockReason: null }).nodes[0]).toEqual(
        { nodeId: 'n-1', status: 'locked' },
      );
      expect(progressWith({ nodeId: 'n-1', status: 'locked' }).nodes[0]).toEqual({
        nodeId: 'n-1',
        status: 'locked',
      });
    });

    it('preserves the backend completion-countability decision', () => {
      expect(
        progressWith({
          nodeId: 'recovery',
          status: 'locked',
          completionCountable: false,
        }).nodes[0]?.completionCountable,
      ).toBe(false);
    });

    it('maps the enrollment recovery-pending flag and leaves it absent when omitted', () => {
      const base = {
        studentId: 'stu-1',
        courseId: 'c-1',
        xpTotal: 0,
        currentLives: 0,
        nodes: [],
      };

      expect(backendProgressToProgress({ ...base, recoveryPending: true }).recoveryPending).toBe(
        true,
      );
      expect('recoveryPending' in backendProgressToProgress(base)).toBe(false);
    });

    it('maps what is missing of the node rule and of its unit rule (T-59.5)', () => {
      const mapped = progressWith({
        nodeId: 'n-1',
        status: 'locked',
        blockReason: 'prerequisite_pending',
        missing: {
          op: 'AND',
          missingXp: 200,
          missingElements: ['a'],
          missingGroups: [
            { op: 'OR', missingXp: 0, missingElements: ['b', 'c'], missingGroups: [] },
          ],
        },
      }).nodes[0];

      expect(mapped.missing).toEqual({
        op: 'AND',
        missingXp: 200,
        missingElements: ['a'],
        missingGroups: [{ op: 'OR', missingXp: 0, missingElements: ['b', 'c'], missingGroups: [] }],
      });
      expect(mapped.unitMissing).toBeUndefined();

      const unit = progressWith({
        nodeId: 'n-2',
        status: 'locked',
        blockReason: 'unit_prerequisite_pending',
        unitMissing: { op: 'AND', missingXp: 0, missingElements: ['u1'], missingGroups: [] },
      }).nodes[0];
      expect(unit.unitMissing?.missingElements).toEqual(['u1']);
      expect('missing' in unit).toBe(false);
    });

    it('reads a missing rule with omitted lists as empty, and keeps a node without it as before', () => {
      const mapped = progressWith({
        nodeId: 'n-1',
        status: 'locked',
        blockReason: 'prerequisite_pending',
        missing: { op: 'OR', missingXp: 50 } as BackendMissingRule,
      }).nodes[0];

      expect(mapped.missing).toEqual({
        op: 'OR',
        missingXp: 50,
        missingElements: [],
        missingGroups: [],
      });
      expect(
        progressWith({
          nodeId: 'n-1',
          status: 'locked',
          blockReason: 'prerequisite_pending',
          missing: null,
        }).nodes[0],
      ).toEqual({ nodeId: 'n-1', status: 'locked', blockReason: 'prerequisite_pending' });
    });

    it('drops the reason on enabled and completed nodes', () => {
      expect(
        progressWith({ nodeId: 'n-1', status: 'enabled', blockReason: 'no_lives' }).nodes[0],
      ).toEqual({ nodeId: 'n-1', status: 'enabled' });
      expect(progressWith({ nodeId: 'n-2', status: 'completed' }).nodes[0]).toEqual({
        nodeId: 'n-2',
        status: 'completed',
      });
    });

    it('maps availableAt and hidden from backend payload (T-49.10, T-49.12)', () => {
      const mapped = progressWith({
        nodeId: 'n-1',
        status: 'locked',
        blockReason: 'date_restricted',
        availableAt: '2026-10-24T14:30:00Z',
        hidden: true,
      });
      expect(mapped.nodes[0]).toEqual({
        nodeId: 'n-1',
        status: 'locked',
        blockReason: 'date_restricted',
        availableAt: '2026-10-24T14:30:00Z',
        hidden: true,
      });
    });

    it('translates single values', () => {
      expect(toNodeBlockReason(undefined)).toBeUndefined();
      expect(toNodeBlockReason(null)).toBeUndefined();
      expect(toNodeBlockReason('no_lives')).toBe('no_lives');
      // The recovery challenge is refused while the student still has lives.
      expect(toNodeBlockReason('lives_available')).toBe('lives_available');
      // HT-31 T-31.1: a source that does not answer is a reason of its own, not `unknown`.
      expect(toNodeBlockReason('origin_unavailable')).toBe('origin_unavailable');
      // HT-32 T-32.1: the Motor archived the challenge; also its own reason.
      expect(toNodeBlockReason('challenge_unavailable')).toBe('challenge_unavailable');
      expect(toNodeBlockReason('challenge_not_published')).toBe('challenge_not_published');
      expect(toNodeBlockReason('')).toBe('unknown');
    });
  });

  describe('material of the node detail (T-42.3)', () => {
    const base = { id: 'n-1', status: 'UNLOCKED' as const, title: 'Intro', mandatory: true };

    function materialOf(
      material: Parameters<typeof backendNodeDetailToNodeDetail>[0]['material'],
    ): unknown {
      const detail = backendNodeDetailToNodeDetail({ ...base, material });
      return detail.status === 'unlocked' ? detail.material : 'locked';
    }

    it('keeps title, type, access URL and expiry of a published material', () => {
      expect(
        materialOf({
          contentId: 'c-1',
          status: 'PUBLISHED',
          title: 'Guide',
          type: 'FILE',
          accessUrl: 'https://files.example/guide',
          accessUrlExpiresAt: '2026-12-31T23:59:59Z',
        }),
      ).toEqual({
        contentId: 'c-1',
        status: 'published',
        title: 'Guide',
        type: 'FILE',
        accessUrl: 'https://files.example/guide',
        accessUrlExpiresAt: '2026-12-31T23:59:59Z',
      });
    });

    it('keeps title and type of a draft but never an access URL', () => {
      expect(
        materialOf({
          contentId: 'c-1',
          status: 'DRAFT',
          title: 'Notes',
          type: 'LINK',
          accessUrl: 'https://files.example/leak',
        }),
      ).toEqual({ contentId: 'c-1', status: 'draft', title: 'Notes', type: 'LINK' });
    });

    it.each(['NOT_AVAILABLE', 'SOMETHING_NEW', ''])(
      'reveals only the id and a not-available status for %j',
      status => {
        expect(
          materialOf({
            contentId: 'c-1',
            status,
            title: 'Secret',
            accessUrl: 'https://files.example/secret',
          }),
        ).toEqual({ contentId: 'c-1', status: 'not-available' });
      },
    );

    it.each([undefined, null])('has no material when the block is %s', block => {
      const detail = backendNodeDetailToNodeDetail({ ...base, material: block });

      expect(detail).toEqual({
        id: 'n-1',
        status: 'unlocked',
        title: 'Intro',
        type: 'theory',
        isMandatory: true,
        readByMe: false,
      });
      expect('material' in detail).toBe(false);
    });

    it('drops the material of a locked node', () => {
      const detail = backendNodeDetailToNodeDetail({
        id: 'n-1',
        status: 'LOCKED',
        material: { contentId: 'c-1', status: 'PUBLISHED', accessUrl: 'https://x.example/a' },
      });

      expect(detail).toEqual({ id: 'n-1', status: 'locked' });
    });
  });

  describe('course materials (T-46.2)', () => {
    it('maps the four statuses and degrades an unknown one to not-available', () => {
      expect(toMaterialStatus('PUBLISHED')).toBe('published');
      expect(toMaterialStatus('DRAFT')).toBe('draft');
      expect(toMaterialStatus('NOT_AVAILABLE')).toBe('not-available');
      expect(toMaterialStatus('LOCKED')).toBe('locked');
      expect(toMaterialStatus('ARCHIVED')).toBe('not-available');
      expect(toMaterialStatus(undefined)).toBe('not-available');
      expect(toMaterialStatus(null)).toBe('not-available');
    });

    it('keeps title, type and access URL of a published material', () => {
      expect(
        backendMaterialToUnitMaterial({
          nodeId: 'n-1',
          contentId: 'c-1',
          status: 'PUBLISHED',
          title: 'Guide',
          type: 'FILE',
          accessUrl: 'https://files.example/guide',
          accessUrlExpiresAt: '2026-12-31T23:59:59Z',
        }),
      ).toEqual({
        nodeId: 'n-1',
        contentId: 'c-1',
        status: 'published',
        title: 'Guide',
        type: 'FILE',
        accessUrl: 'https://files.example/guide',
        accessUrlExpiresAt: '2026-12-31T23:59:59Z',
      });
    });

    it('keeps title and type of a draft but never an access URL', () => {
      const material = backendMaterialToUnitMaterial({
        nodeId: 'n-1',
        contentId: 'c-1',
        status: 'DRAFT',
        title: 'Notes',
        type: 'LINK',
        accessUrl: 'https://files.example/leak',
      });

      expect(material).toEqual({
        nodeId: 'n-1',
        contentId: 'c-1',
        status: 'draft',
        title: 'Notes',
        type: 'LINK',
      });
    });

    it.each(['LOCKED', 'NOT_AVAILABLE', 'SOMETHING_NEW'])(
      'reveals only ids and status for %s even if the payload carries more',
      status => {
        const material = backendMaterialToUnitMaterial({
          nodeId: 'n-1',
          contentId: 'c-1',
          status,
          title: 'Secret',
          type: 'FILE',
          accessUrl: 'https://files.example/secret',
        });

        expect(Object.keys(material).sort()).toEqual(['contentId', 'nodeId', 'status']);
      },
    );

    it('maps units in the backend order and tolerates missing lists', () => {
      const materials = backendCourseMaterialsToCourseMaterials('course-1', {
        courseId: 'ignored',
        units: [
          {
            sectionId: 's-2',
            name: 'Unidad 2',
            materials: [{ nodeId: 'n-2', contentId: 'c-2', status: 'LOCKED' }],
          },
          { sectionId: 's-1', name: 'Unidad 1' },
        ],
      });

      expect(materials.courseCohortId).toBe('course-1');
      expect(materials.units.map(unit => unit.sectionId)).toEqual(['s-2', 's-1']);
      expect(materials.units[0].materials[0].status).toBe('locked');
      expect(materials.units[1].materials).toEqual([]);
      expect(backendCourseMaterialsToCourseMaterials('course-1', { courseId: 'x' }).units).toEqual(
        [],
      );
    });
  });
});

describe('rule trees (HU-59)', () => {
  const tree = {
    op: 'AND' as const,
    operands: [
      { elementId: 'a' },
      { op: 'OR' as const, operands: [{ elementId: 'b' }, { elementId: 'c' }] },
    ],
  };

  it('builds the body of a rule tree as { rule }, a copy of the front tree', () => {
    const body = toBackendRuleTreeBody(tree);

    expect(body).toEqual({ rule: tree });
    expect(body.rule).not.toBe(tree);
    expect(toBackendRuleTreeBody({ op: 'AND', operands: [] })).toEqual({
      rule: { op: 'AND', operands: [] },
    });
  });

  it('reads a backend tree, and a flat rule read as a one-level group', () => {
    expect(fromBackendRule(tree)).toEqual(tree);
    expect(
      fromBackendRule({ op: 'OR', operands: [{ elementId: 'a' }, { elementId: 'b' }] }),
    ).toEqual({ op: 'OR', operands: [{ elementId: 'a' }, { elementId: 'b' }] });
  });

  it('reads nothing when the rule is absent or has a shape this editor does not know', () => {
    expect(fromBackendRule(undefined)).toBeUndefined();
    expect(fromBackendRule(null)).toBeUndefined();
    // A leaf asking for XP belongs to unit rules (T-58.3): not shown as half a rule.
    expect(
      fromBackendRule({
        op: 'AND',
        operands: [{ elementId: 'a' }, { minXp: 100 } as unknown as { elementId: string }],
      }),
    ).toBeUndefined();
    expect(fromBackendRule({ op: 'XOR', operands: [] } as never)).toBeUndefined();
    expect(fromBackendRule({ elementId: 'a' })).toBeUndefined();
  });

  it('keeps the rule on the activity, and leaves it out when the node has none', () => {
    const base = { id: 'n-1', type: 'EXAM' as const, name: 'Final', sortOrder: 1, mandatory: true };

    expect(backendNodeToActivity({ ...base, rule: tree }).rule).toEqual(tree);
    expect('rule' in backendNodeToActivity(base)).toBe(false);
    expect('rule' in backendNodeToActivity({ ...base, rule: null })).toBe(false);
  });

  it('draws one edge per node of the tree, even when the flat field lists only some', () => {
    const roadmap = backendRoadmapToRoadmap('c-1', {
      id: 'r-1',
      courseId: 'c-1',
      archived: false,
      sections: [
        {
          id: 's-1',
          name: 'Unidad',
          sortOrder: 1,
          nodes: [
            { id: 'a', type: 'CONTENT', name: 'A', sortOrder: 1, mandatory: true },
            { id: 'b', type: 'CONTENT', name: 'B', sortOrder: 2, mandatory: true },
            { id: 'c', type: 'CONTENT', name: 'C', sortOrder: 3, mandatory: true },
            {
              id: 'd',
              type: 'EXAM',
              name: 'D',
              sortOrder: 4,
              mandatory: true,
              prerequisiteNodeIds: ['a'],
              rule: tree,
            },
          ],
        },
      ],
    } satisfies BackendRoadmapResponse);

    expect(roadmap.connections.map(connection => connection.id)).toEqual(['a->d', 'b->d', 'c->d']);
  });

  it('carries the tree of the saved rules back to the editor', () => {
    const saved = backendRulesToNodeRules(
      'd',
      { mode: 'AND', prerequisiteNodeIds: ['a', 'b', 'c'], rule: tree },
      ['a', 'b', 'c'],
    );

    expect(saved.rule).toEqual(tree);
    expect(
      'rule' in backendRulesToNodeRules('d', { mode: 'OR', prerequisiteNodeIds: ['a'] }, ['a']),
    ).toBe(false);
  });
});

describe('unit rules with a minimum XP (HU-58)', () => {
  const unit = { id: 's-4', name: 'Unidad 4', sortOrder: 4, nodes: [] };
  const withXp = { op: 'AND' as const, operands: [{ elementId: 's-2' }], minXp: 500 };

  it('sends min_xp on the group, and only when there is one', () => {
    expect(toBackendRuleTreeBody(withXp)).toEqual({ rule: withXp });
    expect(toBackendRuleTreeBody({ op: 'AND', operands: [], minXp: 0 }).rule).toEqual({
      op: 'AND',
      operands: [],
      minXp: 0,
    });
    expect(
      'minXp' in toBackendRuleTreeBody({ op: 'OR', operands: [{ elementId: 'a' }] }).rule,
    ).toBe(false);
  });

  it('reads min_xp, even a zero one, and drops a rule whose minimum is not a whole number >= 0', () => {
    expect(fromBackendRule(withXp)).toEqual(withXp);
    expect(fromBackendRule({ op: 'AND', operands: [], minXp: 0 })).toEqual({
      op: 'AND',
      operands: [],
      minXp: 0,
    });
    expect(fromBackendRule({ op: 'AND', operands: [], minXp: null } as never)).toEqual({
      op: 'AND',
      operands: [],
    });
    for (const minXp of [-1, 2.5, '500']) {
      expect(fromBackendRule({ ...withXp, minXp } as never)).toBeUndefined();
    }
  });

  it('keeps the rule on the unit and the units it names when the backend sends both', () => {
    const section = backendSectionToSection({
      ...unit,
      prerequisiteMode: 'AND',
      prerequisiteSectionIds: ['s-2'],
      rule: withXp,
    });

    expect(section.rule).toEqual(withXp);
    expect(section.prerequisiteSectionIds).toEqual(['s-2']);
    expect(section.prerequisiteMode).toBe('AND');
  });

  it('builds mode and units from the rule when the backend sends only the rule', () => {
    const section = backendSectionToSection({
      ...unit,
      rule: { op: 'OR', operands: [{ elementId: 's-1' }, { elementId: 's-2' }], minXp: 100 },
    });

    expect(section.prerequisiteMode).toBe('OR');
    expect(section.prerequisiteSectionIds).toEqual(['s-1', 's-2']);
    expect(section.rule?.minXp).toBe(100);
  });

  it('reads a XP-only rule: no units, but the rule is there', () => {
    const section = backendSectionToSection({
      ...unit,
      rule: { op: 'AND', operands: [], minXp: 300 },
    });

    expect(section.rule).toEqual({ op: 'AND', operands: [], minXp: 300 });
    expect(section.prerequisiteSectionIds).toBeUndefined();
  });

  it('retains typed node leaves in a flat section rule after reload', () => {
    const rule = {
      op: 'OR' as const,
      operands: [
        { elementId: 'n-1', elementType: 'NODE' as const },
        { elementId: 's-1', elementType: 'SECTION' as const },
      ],
    };
    const section = backendSectionToSection({ ...unit, rule });
    expect(section.rule).toEqual(rule);
    expect(section.prerequisiteSectionIds).toEqual(['s-1']);
  });

  it('keeps a flat rule as mode + units only, without a tree', () => {
    const section = backendSectionToSection({
      ...unit,
      rule: { op: 'AND', operands: [{ elementId: 's-1' }, { elementId: 's-2' }] },
    });

    expect(section.rule).toBeUndefined();
    expect(section.prerequisiteSectionIds).toEqual(['s-1', 's-2']);
  });

  it('leaves a unit with no rules, or an unreadable one, as it was', () => {
    expect(backendSectionToSection({ ...unit, rule: null }).rule).toBeUndefined();
    expect(backendSectionToSection({ ...unit, rule: { op: 'XOR' } as never }).rule).toBeUndefined();
  });
});

describe('rule shapes that carry XP where it does not belong (HU-58 review)', () => {
  it('reads nothing from a leaf that asks for XP, so the XP is never dropped silently', () => {
    expect(
      fromBackendRule({
        op: 'AND',
        operands: [{ elementId: 'a', minXp: 100 }],
      }),
    ).toBeUndefined();
    expect(fromBackendRule({ elementId: 'a', minXp: 100 })).toBeUndefined();
  });

  it('keeps the XP of a nested group', () => {
    const nested = {
      op: 'AND' as const,
      operands: [
        { elementId: 'a' },
        { op: 'OR' as const, operands: [{ elementId: 'b' }], minXp: 10 },
      ],
    };

    expect(fromBackendRule(nested)).toEqual(nested);
  });
});
