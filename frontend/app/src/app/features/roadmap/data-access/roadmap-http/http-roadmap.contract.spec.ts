import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  type TestRequest,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import type { Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { editedNodeFromEditor, editedNodeWith } from '../../ui/entity-editor-dialog/editor-mappers';
import { RoadmapSelection } from '../roadmap/roadmap-selection';
import {
  activitiesOf,
  isEditableActivity,
  type Activity,
  type CatalogRelationType,
  type EditableActivity,
  type NewActivity,
  type NodeRules,
  type Roadmap,
  type RoadmapRelation,
  type RuleGroup,
} from '../roadmap/roadmap.models';
import type {
  BackendRelationType,
  BackendTypedRelationPatch,
  BackendTypedRelationRequest,
  BackendTypedRelationResponse,
} from './backend-graph-view.dto';
import type {
  BackendContentLinkRequest,
  BackendNodePatch,
  BackendNodeRequest,
  BackendNodeResponse,
  BackendRoadmapResponse,
  BackendRuleTreeRequest,
  BackendRulesResponse,
  BackendSectionRulesRequest,
} from './backend-roadmap.dto';
import { HttpRoadmapAdapter, RoadmapApiError } from './http-roadmap.adapter';
import {
  API_ROADMAP,
  WIRE_ROADMAP,
  envelope,
  sentJson,
  serviceProblem,
  type Wire,
} from './roadmap-wire.testing';

/** Fixture E of the audit: A AND (B OR C) with 200 XP on the root group. */
const FIXTURE_E: RuleGroup = {
  op: 'AND',
  operands: [
    { elementId: 'n-1' },
    { op: 'OR', operands: [{ elementId: 'n-2' }, { elementId: 'n-4' }] },
  ],
  minXp: 200,
};

/** Fixture E as the backend receives it and echoes it back. */
const FIXTURE_E_WIRE: Wire<BackendRuleTreeRequest>['rule'] = {
  op: 'AND',
  operands: [
    { element_id: 'n-1' },
    { op: 'OR', operands: [{ element_id: 'n-2' }, { element_id: 'n-4' }] },
  ],
  min_xp: 200,
};

/** A theoretical challenge saved with neither a description nor a lives policy. */
const WIRE_BARE_CHALLENGE: Wire<BackendNodeResponse> = {
  id: 'n-2',
  type: 'THEORETICAL_CHALLENGE',
  name: 'Cuestionario',
  sort_order: 2,
  mandatory: true,
  challenge_id: 'ch-2',
};

/** The teacher read of c-1 with n-2 as {@link WIRE_BARE_CHALLENGE}; n-1 and n-3 as usual. */
const WIRE_ROADMAP_BARE_CHALLENGE: Wire<BackendRoadmapResponse> = {
  ...WIRE_ROADMAP,
  sections: WIRE_ROADMAP.sections.map(section => ({
    ...section,
    nodes: section.nodes.map(node => (node.id === 'n-2' ? WIRE_BARE_CHALLENGE : node)),
  })),
};

/** A relation as `RelationDtos.RelationResponse` serializes it. */
const WIRE_RELATION: Wire<BackendTypedRelationResponse> = {
  id: 'rel-1',
  element: 'node',
  source_id: 'n-1',
  target_id: 'n-3',
  relation_type: 'recommends',
  label: null,
  visible: true,
  affects_unlock: false,
};

/** Gateway-style problem+json: only `type` says what failed. */
function gatewayProblem(status: number, slug: string): Record<string, unknown> {
  return {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Rejected',
    status,
    detail: 'Detalle interno del backend que no se muestra',
  };
}

/**
 * Wire contract of the writes the teacher's learning map editor and prerequisites screen make
 * through `HttpRoadmapAdapter`, against `tpi-roadmap` (`/api/roadmap/**`).
 *
 * Every request goes through the real interceptor chain of `app.config.ts` that matters for the
 * wire (`authInterceptor` + `caseConverterInterceptor`), so each test asserts the method, URL and
 * snake_case JSON the backend actually receives, and the camelCase model the screens get back.
 * Source of truth: docs/roadmap/graph-editor-contract-audit.md and the DTOs in
 * `backend-roadmap.dto.ts` / `backend-graph-view.dto.ts`. Breaking any of these makes a save hit the
 * wrong route, send a body the backend rejects or silently reinterprets, or show the teacher a
 * success that did not happen.
 */
describe('HttpRoadmapAdapter wire contract (editor writes)', () => {
  let adapter: HttpRoadmapAdapter;
  let http: HttpTestingController;
  let selection: RoadmapSelection;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        // Order of app.config.ts: on the way back the case converter camelCases the error body
        // first, then the auth interceptor wraps the problem+json in `ApiError`.
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        HttpRoadmapAdapter,
        RoadmapSelection,
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        {
          provide: Router,
          useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/roadmap/teacher' },
        },
        { provide: ToastService, useValue: { error: vi.fn(), success: vi.fn(), dismiss: vi.fn() } },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        provideFakeI18n(),
      ],
    });
    adapter = TestBed.inject(HttpRoadmapAdapter);
    http = TestBed.inject(HttpTestingController);
    selection = TestBed.inject(RoadmapSelection);
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  /** The one pending request with this method and path under `/api/roadmap`. */
  function expectRequest(method: string, path: string): TestRequest {
    return http.expectOne({ method, url: `${API_ROADMAP}${path}` });
  }

  /** Answers the teacher read of course c-1 (primary roadmap r-1), with `wire` as the roadmap. */
  function flushRoadmapRead(wire: Wire<BackendRoadmapResponse> = WIRE_ROADMAP): void {
    expectRequest('GET', '/courses/c-1').flush(envelope(wire));
  }

  /** Reads the roadmap, as every screen does before editing, and returns it mapped. */
  function readRoadmap(wire: Wire<BackendRoadmapResponse> = WIRE_ROADMAP): Roadmap {
    let roadmap: Roadmap | undefined;
    adapter.getRoadmap('c-1').subscribe(read => (roadmap = read));
    flushRoadmapRead(wire);
    if (!roadmap) throw new Error('the roadmap read did not emit');
    return roadmap;
  }

  /** An editable node of the mapped roadmap, as the editor holds it. */
  function editableNode(roadmap: Roadmap, id: string): EditableActivity {
    const found = activitiesOf(roadmap.sections).find(activity => activity.id === id);
    if (!found || !isEditableActivity(found)) throw new Error(`fixture node ${id} is not editable`);
    return found;
  }

  /** Subscribes and keeps the error the observable fails with. */
  function errorOf(source: Observable<unknown>): { error?: unknown } {
    const outcome: { error?: unknown } = {};
    source.subscribe({ error: (error: unknown) => (outcome.error = error) });
    return outcome;
  }

  /**
   * `PATCH /nodes/{nodeId}/rules` (HU-13 flat, HU-59 tree; audit rows 1, 6, 7, 8). Called by
   * `RoadmapStore.saveRules` on «Guardar» of the graph editor's prerequisites panel and of the
   * prerequisites screen for a node. It replaces the whole rule, so a wrong body rewrites the unlock
   * gate of every student of the course.
   */
  describe('PATCH /nodes/{nodeId}/rules (node rules)', () => {
    /*
     * Contract: a flat rule travels as a one-level tree, `{ rule }` with leaves as `{ element_id }`,
     * and the answer is `BackendRulesResponse` in the `ApiResponse` envelope. The live backend
     * rejects the flat `{ mode, prerequisite_node_ids }` body with `ROADMAP_RULE_REQUEST_INCOMPLETE`
     * and accepts the same rule as a tree.
     * Given the teacher saves n-3 as "n-1 OR n-2"
     * When the adapter sends the flat rule and the backend answers the saved rule
     * Then the body is a one-level tree and the answer maps to `NodeRules` of n-3.
     */
    it('sends a flat rule as a one-level tree and maps the saved rule back', () => {
      let saved: NodeRules | undefined;
      adapter.updateRules('c-1', 'n-3', 'OR', ['n-1', 'n-2']).subscribe(rules => (saved = rules));

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'OR', operands: [{ element_id: 'n-1' }, { element_id: 'n-2' }] },
      };
      expect(sentJson(request)).toEqual(expected);
      const answer: Wire<BackendRulesResponse> = {
        mode: 'OR',
        prerequisite_node_ids: ['n-1', 'n-2'],
        // The backend also answers a flat rule as a one-level tree (DTO `rule` comment).
        rule: { op: 'OR', operands: [{ element_id: 'n-1' }, { element_id: 'n-2' }] },
      };
      request.flush(envelope(answer));

      expect(saved).toEqual({
        nodeId: 'n-3',
        mode: 'OR',
        prerequisiteNodeIds: ['n-1', 'n-2'],
        rule: { op: 'OR', operands: [{ elementId: 'n-1' }, { elementId: 'n-2' }] },
      });
    });

    /*
     * Contract: combined rules use `BackendRuleTreeRequest`, `{ rule }` alone, leaves as
     * `{ element_id }` and `min_xp` on the group that carries it (audit rows 1 and 6). `min_xp` on a
     * node root is not verified against the backend: this pins the current frontend body.
     * Given the teacher saves fixture E on n-3
     * When the adapter sends the tree and the backend echoes it with the flat leaves
     * Then the body is `{ rule }` only, and the answer maps to the same tree in camelCase.
     */
    it('sends a combined rule as { rule } only and reads the saved tree back', () => {
      let saved: NodeRules | undefined;
      adapter.updateRuleTree('c-1', 'n-3', FIXTURE_E).subscribe(rules => (saved = rules));

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      const expected: Wire<BackendRuleTreeRequest> = { rule: FIXTURE_E_WIRE };
      expect(sentJson(request)).toEqual(expected);
      const answer: Wire<BackendRulesResponse> = {
        mode: 'AND',
        prerequisite_node_ids: ['n-1', 'n-2', 'n-4'],
        rule: FIXTURE_E_WIRE,
      };
      request.flush(envelope(answer));

      expect(saved).toEqual({
        nodeId: 'n-3',
        mode: 'AND',
        prerequisiteNodeIds: ['n-1', 'n-2', 'n-4'],
        rule: FIXTURE_E,
      });
    });

    /*
     * Contract: an explicit `min_xp: 0` survives the interceptor and the JSON serialization; it is
     * not dropped as falsy (audit row 7, unverified on the backend side).
     * Given a tree rule with `minXp: 0`
     * When the adapter sends it
     * Then the wire root carries `min_xp: 0`.
     */
    it('keeps min_xp: 0 on the wire', () => {
      const rule: RuleGroup = { op: 'AND', operands: [{ elementId: 'n-1' }], minXp: 0 };
      adapter.updateRuleTree('c-1', 'n-3', rule).subscribe();

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'AND', operands: [{ element_id: 'n-1' }], min_xp: 0 },
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope({ mode: 'AND', prerequisite_node_ids: ['n-1'] }));
    });

    /*
     * Contract: the mapper falls back to the ids it sent when the answer omits
     * `prerequisite_node_ids` (`backendRulesToNodeRules`), although the DTO marks it required; for a
     * tree the fallback is every leaf. A rule absent from the answer stays absent.
     * Given the backend answers only `{ mode }` to a tree save
     * When the adapter maps it
     * Then `prerequisiteNodeIds` lists the leaves of the tree it sent and there is no `rule`.
     */
    it('falls back to the leaves it sent when the answer omits prerequisite_node_ids', () => {
      let saved: NodeRules | undefined;
      adapter.updateRuleTree('c-1', 'n-3', FIXTURE_E).subscribe(rules => (saved = rules));

      // An answer older than the DTO: no `prerequisite_node_ids`, no `rule`.
      const answer = { mode: 'AND' } as Wire<BackendRulesResponse>;
      expectRequest('PATCH', '/nodes/n-3/rules').flush(envelope(answer));

      expect(saved).toEqual({
        nodeId: 'n-3',
        mode: 'AND',
        prerequisiteNodeIds: ['n-1', 'n-2', 'n-4'],
      });
    });

    /*
     * Contract: rule writes are full replacements with no optimistic concurrency: no `If-Match`,
     * `ETag` or revision travels, and no query string (audit row 8, "Unknown" on the backend).
     * Given any rule save
     * When the adapter sends it
     * Then the request has no `If-Match` / `If-None-Match` header and no params.
     */
    it('sends no revision: no If-Match header and no query params', () => {
      adapter.updateRules('c-1', 'n-3', 'AND', ['n-1']).subscribe();

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      expect(request.request.headers.has('If-Match')).toBe(false);
      expect(request.request.headers.has('If-None-Match')).toBe(false);
      expect(request.request.params.keys()).toEqual([]);
      request.flush(envelope({ mode: 'AND', prerequisite_node_ids: ['n-1'] }));
    });

    /*
     * Contract: the service problem+json (`about:blank` + `code`, `params`, `trace_id`) becomes a
     * `RoadmapApiError` with them and the status, never the `detail` (`toRoadmapApiError`; port: 409
     * for a cycle).
     * Given the backend answers 409 `ROADMAP_NODE_PREREQUISITE_CYCLE`
     * When the save fails
     * Then the caller gets a RoadmapApiError the store can translate by code.
     */
    it('turns a 409 service problem into a RoadmapApiError with code, params and trace id', () => {
      const outcome = errorOf(adapter.updateRules('c-1', 'n-1', 'AND', ['n-3']));

      expectRequest('PATCH', '/nodes/n-1/rules').flush(
        serviceProblem(409, 'ROADMAP_NODE_PREREQUISITE_CYCLE', { params: { node: 'n-3' } }),
        { status: 409, statusText: 'Conflict' },
      );

      expect(outcome.error).toBeInstanceOf(RoadmapApiError);
      expect(outcome.error).toMatchObject({
        status: 409,
        code: 'ROADMAP_NODE_PREREQUISITE_CYCLE',
        backendCode: 'ROADMAP_NODE_PREREQUISITE_CYCLE',
        params: { node: 'n-3' },
        // `trace_id` on the wire, camelCased by the interceptor.
        traceId: '4bf92f3577b34da6a3ce929d0e0e4736',
      });
      expect((outcome.error as RoadmapApiError).message).not.toContain('Detalle interno');
    });

    /*
     * Contract: a gateway-style problem (only a `type` URI) yields its slug as the code, which the
     * error dictionary maps (`rule.empty-group` -> `ROADMAP_RULE_EMPTY_GROUP`, audit row 1).
     * Given the backend answers 400 with type `.../errors/rule.empty-group` to a tree save
     * When the save fails
     * Then the RoadmapApiError carries status 400 and code `rule.empty-group`.
     */
    it('turns a 400 typed problem into a RoadmapApiError with the type slug as code', () => {
      const outcome = errorOf(
        adapter.updateRuleTree('c-1', 'n-3', {
          op: 'AND',
          operands: [{ elementId: 'n-1' }, { op: 'OR', operands: [] }],
        }),
      );

      expectRequest('PATCH', '/nodes/n-3/rules').flush(gatewayProblem(400, 'rule.empty-group'), {
        status: 400,
        statusText: 'Bad Request',
      });

      expect(outcome.error).toMatchObject({ status: 400, code: 'rule.empty-group' });
    });

    /*
     * Contract: a validation problem keeps its `errors[]` as field errors; the `field` values are
     * the backend's own names and are not converted (only keys are).
     * Given the backend answers 400 `VALIDATION_ERROR` on `prerequisite_node_ids`
     * When the save fails
     * Then `fieldErrors` lists that field with its code and params.
     */
    it('keeps the field errors of a 400 VALIDATION_ERROR', () => {
      const outcome = errorOf(adapter.updateRules('c-1', 'n-3', 'AND', ['n-1']));

      expectRequest('PATCH', '/nodes/n-3/rules').flush(
        serviceProblem(400, 'VALIDATION_ERROR', {
          errors: [{ field: 'prerequisite_node_ids', code: 'Size', params: { max: 50 } }],
        }),
        { status: 400, statusText: 'Bad Request' },
      );

      expect(outcome.error).toMatchObject({
        status: 400,
        code: 'VALIDATION_ERROR',
        fieldErrors: [{ field: 'prerequisite_node_ids', code: 'Size', params: { max: 50 } }],
      });
    });
  });

  /**
   * `PATCH /sections/{sectionId}/rules` (HU-58; audit rows 1, 5, 6). Called by
   * `RoadmapStore.saveUnitRules` from the prerequisites screen of a unit (reached from the graph
   * editor). Its answer is ignored (audit "Lossy" #6), so the editor only learns the saved rule by
   * reloading: a body mistake is invisible until the student hits the gate.
   */
  describe('PATCH /sections/{sectionId}/rules (unit rules)', () => {
    /*
     * Contract: a flat unit rule is `BackendSectionRulesRequest`, `{ mode, prerequisite_section_ids }`
     * on the wire; whatever the backend answers is not read (audit row 1, lossy #6).
     * Given unit s-2 is saved as "after s-1"
     * When the backend answers with the section and its rule
     * Then the body is the flat unit one and the observable completes with undefined.
     */
    it('sends { mode, prerequisite_section_ids } and ignores the answer body', () => {
      const emitted: unknown[] = [];
      let completed = false;
      adapter.updateSectionRules('c-1', 's-2', 'AND', ['s-1']).subscribe({
        next: value => emitted.push(value),
        complete: () => (completed = true),
      });

      const request = expectRequest('PATCH', '/sections/s-2/rules');
      const expected: Wire<BackendSectionRulesRequest> = {
        mode: 'AND',
        prerequisite_section_ids: ['s-1'],
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope(WIRE_ROADMAP.sections[1]));

      expect(emitted).toEqual([undefined]);
      expect(completed).toBe(true);
    });

    /*
     * Contract: units plus a minimum XP go as `{ rule }` with `min_xp` on the root (port
     * `updateSectionRuleTree`, audit row 6).
     * Given unit s-2 requires s-1 and 500 XP
     * When the adapter sends it
     * Then the body is `{ rule: { op: 'AND', operands: [s-1], min_xp: 500 } }`.
     */
    it('sends units plus a minimum XP as { rule } with min_xp on the root', () => {
      adapter
        .updateSectionRuleTree('c-1', 's-2', {
          op: 'AND',
          operands: [{ elementId: 's-1' }],
          minXp: 500,
        })
        .subscribe();

      const request = expectRequest('PATCH', '/sections/s-2/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'AND', operands: [{ element_id: 's-1' }], min_xp: 500 },
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(null, { status: 204, statusText: 'No Content' });
    });

    /*
     * Contract: the XP-only unit rule is an empty root with `min_xp` (port
     * `updateSectionRuleTree`; documented for the unit root only, audit row 5).
     * Given unit s-2 only asks for 300 XP
     * When the adapter sends it
     * Then the body is `{ rule: { op: 'AND', operands: [], min_xp: 300 } }`.
     */
    it('sends an XP-only unit rule as an empty root with min_xp', () => {
      adapter
        .updateSectionRuleTree('c-1', 's-2', { op: 'AND', operands: [], minXp: 300 })
        .subscribe();

      const request = expectRequest('PATCH', '/sections/s-2/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'AND', operands: [], min_xp: 300 },
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(null, { status: 204, statusText: 'No Content' });
    });

    /*
     * Contract: until the gate enforces it (roadmap PR 268) the backend refuses unit `min_xp` with
     * 400 `rule.min-xp-not-enforced` (port `updateSectionRuleTree`, audit row 6); the code passes
     * through untouched although the error dictionary has no entry for it.
     * Given the backend refuses the minimum XP
     * When the save fails
     * Then the RoadmapApiError carries status 400 and that code.
     */
    it('passes rule.min-xp-not-enforced through as the error code', () => {
      const outcome = errorOf(
        adapter.updateSectionRuleTree('c-1', 's-2', { op: 'AND', operands: [], minXp: 300 }),
      );

      expectRequest('PATCH', '/sections/s-2/rules').flush(
        gatewayProblem(400, 'rule.min-xp-not-enforced'),
        { status: 400, statusText: 'Bad Request' },
      );

      expect(outcome.error).toMatchObject({ status: 400, code: 'rule.min-xp-not-enforced' });
    });
  });

  /**
   * `POST /roadmaps/{roadmapId}/relations` (HU-65, `RelationDtos.RelationRequest`, T-65.5; audit
   * row 11). Called by `RoadmapStore.addRelation` when the teacher confirms a pending
   * informational connection in the graph editor. Relations are roadmap-scoped: a wrong id lands
   * the edge on another roadmap of the course.
   */
  describe('POST /roadmaps/{roadmapId}/relations (create an informational relation)', () => {
    /*
     * Contract: the body is `{ source_id, target_id, relation_type }` with the lowercase catalog
     * value; `label` and `visible` are omitted when not chosen (audit row 11, lossy #5: `visible` is
     * never sent on create). The roadmap id is the one the last read answered.
     * Given the roadmap of c-1 (r-1) was read
     * When the teacher connects n-1 to n-3 as RECOMMENDS
     * Then the POST goes to /roadmaps/r-1/relations with exactly that body and maps the answer.
     */
    it('posts { source_id, target_id, relation_type } to the roadmap read last', () => {
      readRoadmap();
      let created: RoadmapRelation | undefined;
      adapter
        .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-3', relationType: 'RECOMMENDS' })
        .subscribe(relation => (created = relation));

      const request = expectRequest('POST', '/roadmaps/r-1/relations');
      const expected: Wire<BackendTypedRelationRequest> = {
        source_id: 'n-1',
        target_id: 'n-3',
        relation_type: 'recommends',
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope(WIRE_RELATION));

      expect(created).toEqual({
        id: 'rel-1',
        sourceId: 'n-1',
        targetId: 'n-3',
        relationType: 'RECOMMENDS',
        label: null,
        visible: true,
        affectsUnlock: false,
        element: 'node',
      });
    });

    /*
     * Contract: catalog values travel as the backend serializes the enum (DEC-018); the case
     * converter touches keys only, never these values (`CATALOG_TO_WIRE_RELATION`).
     * Given each of the four informational types the editor offers
     * When the teacher creates one of each
     * Then `relation_type` is `recommends`, `belongs_to`, `part_of` and `related_to`.
     */
    it('sends each informational type with its wire value', () => {
      readRoadmap();
      const types: [CatalogRelationType, BackendRelationType][] = [
        ['RECOMMENDS', 'recommends'],
        ['BELONGS_TO', 'belongs_to'],
        ['PART_OF', 'part_of'],
        ['RELATED_TO', 'related_to'],
      ];

      for (const [catalog, wire] of types) {
        adapter
          .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-3', relationType: catalog })
          .subscribe();
        const request = expectRequest('POST', '/roadmaps/r-1/relations');
        expect(sentJson(request)).toMatchObject({ relation_type: wire });
        request.flush(envelope({ ...WIRE_RELATION, relation_type: wire }));
      }
    });

    /*
     * Contract: the roadmap the teacher picked (`?roadmap=`, T-57.3) wins over the id cached by the
     * last read, for every relation route (`roadmapIdOf`).
     * Given r-1 was read but the teacher switched the map to r-2
     * When a relation is created, edited and removed
     * Then the three requests go to /roadmaps/r-2/relations.
     */
    it('writes relations on the roadmap the teacher picked, not on the one read last', () => {
      readRoadmap();
      selection.select('c-1', 'r-2');

      adapter
        .addRelation('c-1', { sourceId: 'n-1', targetId: 'n-3', relationType: 'RELATED_TO' })
        .subscribe();
      adapter.updateRelation('c-1', 'rel-1', { visible: false }).subscribe();
      adapter.removeRelation('c-1', 'rel-1').subscribe();

      expectRequest('POST', '/roadmaps/r-2/relations').flush(envelope(WIRE_RELATION));
      expectRequest('PATCH', '/roadmaps/r-2/relations/rel-1').flush(envelope(WIRE_RELATION));
      expectRequest('DELETE', '/roadmaps/r-2/relations/rel-1').flush(null, {
        status: 204,
        statusText: 'No Content',
      });
    });

    /*
     * Contract: `requires` is a rule, never a relation: the adapter refuses it before any request
     * with the backend's own code `relation.requires-uses-rules` (DTO `BackendTypedRelationRequest`).
     * Given the roadmap was read
     * When something asks for a REQUIRES relation
     * Then no request leaves and the error is 400 `relation.requires-uses-rules`.
     */
    it('refuses REQUIRES without calling the backend', () => {
      readRoadmap();

      const outcome = errorOf(
        adapter.addRelation('c-1', { sourceId: 'n-1', targetId: 'n-3', relationType: 'REQUIRES' }),
      );

      http.expectNone(() => true);
      expect(outcome.error).toMatchObject({ status: 400, code: 'relation.requires-uses-rules' });
    });

    /*
     * Contract: without a known roadmap id the adapter answers 404 `roadmap.not-found-by-id`
     * instead of inventing a path (`roadmapIdOf`).
     * Given the roadmap of the course was never read nor picked
     * When a relation is created
     * Then no request leaves and the error is 404.
     */
    it('fails with 404 and sends nothing when the roadmap id is unknown', () => {
      const outcome = errorOf(
        adapter.addRelation('c-1', {
          sourceId: 'n-1',
          targetId: 'n-3',
          relationType: 'RECOMMENDS',
        }),
      );

      http.expectNone(() => true);
      expect(outcome.error).toMatchObject({ status: 404, code: 'roadmap.not-found-by-id' });
    });

    /*
     * Contract: an answer with a type outside the catalog is an error, not a guessed relation
     * (`backendRelationToRoadmapRelation` returns null).
     * Given the backend answers `relation_type: 'depends_on'`
     * When the adapter maps it
     * Then the caller gets 400 `relation.type-unknown`.
     */
    it('fails with relation.type-unknown when the answer has a type outside the catalog', () => {
      readRoadmap();
      const outcome = errorOf(
        adapter.addRelation('c-1', {
          sourceId: 'n-1',
          targetId: 'n-3',
          relationType: 'RECOMMENDS',
        }),
      );

      expectRequest('POST', '/roadmaps/r-1/relations').flush(
        envelope({ ...WIRE_RELATION, relation_type: 'depends_on' }),
      );

      expect(outcome.error).toMatchObject({ status: 400, code: 'relation.type-unknown' });
    });

    /*
     * Contract: a duplicate relation is 409 (port `addRelation`; `relation.duplicate` mapped in
     * the error dictionary, audit row 11).
     * Given the backend answers 409 `ROADMAP_RELATION_DUPLICATE`
     * When the create fails
     * Then the RoadmapApiError carries status 409 and that code.
     */
    it('turns a 409 duplicate into a RoadmapApiError', () => {
      readRoadmap();
      const outcome = errorOf(
        adapter.addRelation('c-1', {
          sourceId: 'n-1',
          targetId: 'n-3',
          relationType: 'RECOMMENDS',
        }),
      );

      expectRequest('POST', '/roadmaps/r-1/relations').flush(
        serviceProblem(409, 'ROADMAP_RELATION_DUPLICATE'),
        { status: 409, statusText: 'Conflict' },
      );

      expect(outcome.error).toMatchObject({ status: 409, code: 'ROADMAP_RELATION_DUPLICATE' });
    });
  });

  /**
   * `PATCH /roadmaps/{roadmapId}/relations/{relationId}` (HU-65; audit row 11). Called by
   * `RoadmapStore.updateRelation` on «Guardar» of the graph editor's edge panel (own label and
   * visibility). Only the fields present travel, so an extra key would overwrite a value the
   * teacher did not touch.
   */
  describe('PATCH /roadmaps/{roadmapId}/relations/{relationId} (edit a relation)', () => {
    /*
     * Contract: `BackendTypedRelationPatch`, only `label` / `visible` / `relation_type` when given.
     * Given the teacher types a label and hides the edge
     * When the adapter sends the patch
     * Then the body is `{ label, visible }` and the answer maps back.
     */
    it('sends only the fields the teacher changed and maps the answer', () => {
      readRoadmap();
      let updated: RoadmapRelation | undefined;
      adapter
        .updateRelation('c-1', 'rel-1', { label: 'Lectura previa', visible: false })
        .subscribe(relation => (updated = relation));

      const request = expectRequest('PATCH', '/roadmaps/r-1/relations/rel-1');
      const expected: Wire<BackendTypedRelationPatch> = { label: 'Lectura previa', visible: false };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope({ ...WIRE_RELATION, label: 'Lectura previa', visible: false }));

      expect(updated).toMatchObject({ id: 'rel-1', label: 'Lectura previa', visible: false });
    });

    /*
     * Contract: the editor sends `label: null` to drop the own label (port `RelationPatch`), and the
     * adapter puts it on the wire as an empty string because the DTO `label` is `string`. Whether
     * the backend stores "" as "no label" is not verified; this pins the current body.
     * Given the teacher clears the label of a visible edge
     * When the adapter sends the patch
     * Then the body is `{ label: '', visible: true }`.
     */
    it('sends a cleared label as an empty string', () => {
      readRoadmap();
      adapter.updateRelation('c-1', 'rel-1', { label: null, visible: true }).subscribe();

      const request = expectRequest('PATCH', '/roadmaps/r-1/relations/rel-1');
      const expected: Wire<BackendTypedRelationPatch> = { label: '', visible: true };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope(WIRE_RELATION));
    });

    /*
     * Contract: the relation id is a path segment and is URL-encoded (`encodeURIComponent`).
     * Given a relation id with a slash
     * When only its visibility changes
     * Then the URL carries the encoded id and the body is `{ visible }` alone.
     */
    it('encodes the relation id in the path', () => {
      readRoadmap();
      adapter.updateRelation('c-1', 'rel/7', { visible: false }).subscribe();

      const request = expectRequest('PATCH', '/roadmaps/r-1/relations/rel%2F7');
      expect(sentJson(request)).toEqual({ visible: false });
      request.flush(envelope({ ...WIRE_RELATION, id: 'rel/7', visible: false }));
    });
  });

  /**
   * `DELETE /roadmaps/{roadmapId}/relations/{relationId}` (HU-65, logical removal; audit row 11).
   * Called by `RoadmapStore.removeRelation` after the teacher confirms removing an informational
   * edge in the graph editor. It must remove exactly that relation id.
   */
  describe('DELETE /roadmaps/{roadmapId}/relations/{relationId} (remove a relation)', () => {
    /*
     * Contract: DELETE with no body; the backend answers 204 without content.
     * Given the roadmap was read
     * When the teacher removes rel-1
     * Then a body-less DELETE goes to /roadmaps/r-1/relations/rel-1 and the call completes.
     */
    it('sends a body-less DELETE and completes on 204', () => {
      readRoadmap();
      let completed = false;
      adapter.removeRelation('c-1', 'rel-1').subscribe({ complete: () => (completed = true) });

      const request = expectRequest('DELETE', '/roadmaps/r-1/relations/rel-1');
      expect(request.request.body).toBeNull();
      request.flush(null, { status: 204, statusText: 'No Content' });

      expect(completed).toBe(true);
    });

    /*
     * Contract: a failed removal reaches the caller as a RoadmapApiError, so the editor keeps the
     * edge and tells the teacher (generic `NOT_FOUND` of the common error contract).
     * Given the relation no longer exists
     * When the backend answers 404
     * Then the caller gets status 404 and code `NOT_FOUND`.
     */
    it('turns a 404 into a RoadmapApiError', () => {
      readRoadmap();
      const outcome = errorOf(adapter.removeRelation('c-1', 'rel-9'));

      expectRequest('DELETE', '/roadmaps/r-1/relations/rel-9').flush(
        serviceProblem(404, 'NOT_FOUND'),
        { status: 404, statusText: 'Not Found' },
      );

      expect(outcome.error).toMatchObject({ status: 404, code: 'NOT_FOUND' });
    });
  });

  /**
   * `PATCH /nodes/{nodeId}` (partial `NodePatch`, T-41.1) for an ordinary edit, the full
   * `PUT /nodes/{nodeId}` (`NodeRequest`, T-41.2) only when the edit replaces the availability window
   * or the challenge limits (`replaceBoundaries`), and `PATCH /nodes/{nodeId}/content` (HU-04) for
   * the material. Called by `RoadmapStore.editActivity` on «Guardar datos» of the graph editor
   * (`editedNodeWith`) and from the entity editor dialog. The PATCH must carry only what changed
   * (anything extra overwrites a value the teacher did not touch); the PUT must carry everything
   * (a field it omits is cleared).
   */
  describe('PATCH or PUT /nodes/{nodeId} (edit the data of a node)', () => {
    /** «Guardar datos» with the saved name and mandatory flag, as the graph editor builds it. */
    function unchanged(node: EditableActivity): NewActivity {
      return editedNodeWith(node, { name: node.name, isMandatory: node.isMandatory });
    }

    /*
     * Contract: re-read, then PATCH `BackendNodePatch` with only the fields that differ from the
     * saved node (`nodePatchFor`); positions, window and limits never travel on it.
     * Given the teacher renames the practical challenge n-2 in «Guardar datos»
     * When the adapter saves it
     * Then GET /courses/c-1 is followed by a PATCH `{ name }` alone, and the answer maps back.
     */
    it('re-reads the roadmap and PATCHes only the changed fields', () => {
      const current = editableNode(readRoadmap(), 'n-2');
      let saved: Activity | undefined;
      adapter
        .updateActivity(
          'c-1',
          's-1',
          'n-2',
          editedNodeWith(current, { name: 'Desafío final', isMandatory: true }),
        )
        .subscribe(activity => (saved = activity));
      flushRoadmapRead();

      const request = expectRequest('PATCH', '/nodes/n-2');
      const expected: Wire<BackendNodePatch> = { name: 'Desafío final' };
      expect(sentJson(request)).toEqual(expected);
      const answer: Wire<BackendNodeResponse> = {
        ...WIRE_ROADMAP.sections[0].nodes[1],
        name: 'Desafío final',
      };
      request.flush(envelope(answer));

      expect(saved).toMatchObject({
        id: 'n-2',
        name: 'Desafío final',
        type: 'practical-challenge',
        challengeId: 'ch-1',
      });
    });

    /*
     * Contract: an edit equal to the saved node writes nothing: an empty `nodePatchFor` result
     * sends no PATCH (nor PUT) and the caller gets the node as it was read.
     * Given «Guardar datos» on n-2 with its saved name and mandatory flag
     * When the adapter saves it
     * Then only the re-read goes out and the saved node is emitted.
     */
    it('sends no node request when nothing changed', () => {
      const current = editableNode(readRoadmap(), 'n-2');
      let saved: Activity | undefined;
      adapter
        .updateActivity(
          'c-1',
          's-1',
          'n-2',
          editedNodeWith(current, { name: current.name, isMandatory: current.isMandatory }),
        )
        .subscribe(activity => (saved = activity));
      flushRoadmapRead();

      http.expectNone(`${API_ROADMAP}/nodes/n-2`);
      expect(saved).toMatchObject({ id: 'n-2', name: 'Desafío' });
    });

    /*
     * Contract: the editor seeds a missing description or link as '' and a lives policy as
     * STANDARD; `nodePatchFor` compares them normalized (blank = none, STANDARD = none), and a
     * type without lives never sends one (`newNodeFromEditor`: the backend rejects it there).
     * Given «Guardar datos» without changes on the reading n-1 (no description, no link) and on
     * the exam n-3 (no description, no lives policy)
     * When the adapter saves each one
     * Then only the re-reads go out, and each node is emitted as it was read.
     */
    it('sends no PATCH for an unchanged reading or exam: the editor seeds are not changes', () => {
      const roadmap = readRoadmap();

      for (const id of ['n-1', 'n-3']) {
        const current = editableNode(roadmap, id);
        let saved: Activity | undefined;
        adapter
          .updateActivity('c-1', 's-1', id, unchanged(current))
          .subscribe(activity => (saved = activity));
        flushRoadmapRead();

        http.expectNone(`${API_ROADMAP}/nodes/${id}`);
        expect(saved).toEqual(current);
      }
    });

    /*
     * Contract: on a challenge, STANDARD is what a missing lives policy means (`Activity`
     * `livesPolicy`), so the editor's STANDARD seed is no change either (`nodePatchFor`).
     * Given «Guardar datos» without changes on a theoretical challenge saved with neither a
     * description nor a lives policy
     * When the adapter saves it
     * Then no PATCH /nodes/n-2 goes out.
     */
    it('sends no PATCH for an unchanged challenge saved without description or lives policy', () => {
      const current = editableNode(readRoadmap(WIRE_ROADMAP_BARE_CHALLENGE), 'n-2');

      adapter.updateActivity('c-1', 's-1', 'n-2', unchanged(current)).subscribe();
      flushRoadmapRead(WIRE_ROADMAP_BARE_CHALLENGE);

      http.expectNone(`${API_ROADMAP}/nodes/n-2`);
    });

    /*
     * Contract: normalizing never hides a real change: clearing a saved description still goes,
     * as `''`, and a link typed on a reading goes as `resource_url` (`nodePatchFor`).
     * Given the teacher empties the description of n-2, then types a link on the reading n-1
     * When the adapter saves each edit
     * Then the PATCHes are `{ description: '' }` and `{ resource_url }` alone.
     */
    it('PATCHes a cleared description as an empty string and a typed link', () => {
      const roadmap = readRoadmap();
      const link = 'https://example.test/guia.pdf';

      adapter
        .updateActivity('c-1', 's-1', 'n-2', {
          ...unchanged(editableNode(roadmap, 'n-2')),
          description: '',
        })
        .subscribe();
      flushRoadmapRead();
      const cleared = expectRequest('PATCH', '/nodes/n-2');
      const clearedBody: Wire<BackendNodePatch> = { description: '' };
      expect(sentJson(cleared)).toEqual(clearedBody);
      cleared.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[1], description: '' }));

      adapter
        .updateActivity('c-1', 's-1', 'n-1', {
          ...unchanged(editableNode(roadmap, 'n-1')),
          resourceUrl: link,
        })
        .subscribe();
      flushRoadmapRead();
      const linked = expectRequest('PATCH', '/nodes/n-1');
      const linkedBody: Wire<BackendNodePatch> = { resource_url: link };
      expect(sentJson(linked)).toEqual(linkedBody);
      linked.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[0], resource_url: link }));
    });

    /*
     * Contract: a lives policy other than STANDARD is a change on a challenge and goes alone; on a
     * type without lives (an exam) it is never sent, whatever the caller passes (T-41.3).
     * Given the bare challenge n-2 switched to RECOVERY, then the exam n-3 given RECOVERY
     * When the adapter saves each edit
     * Then n-2 gets the PATCH `{ lives_policy: 'RECOVERY' }` and n-3 no PATCH at all.
     */
    it('PATCHes a new lives policy on a challenge, never on an exam', () => {
      const roadmap = readRoadmap(WIRE_ROADMAP_BARE_CHALLENGE);

      adapter
        .updateActivity('c-1', 's-1', 'n-2', {
          ...unchanged(editableNode(roadmap, 'n-2')),
          livesPolicy: 'RECOVERY',
        })
        .subscribe();
      flushRoadmapRead(WIRE_ROADMAP_BARE_CHALLENGE);
      const challenge = expectRequest('PATCH', '/nodes/n-2');
      const expected: Wire<BackendNodePatch> = { lives_policy: 'RECOVERY' };
      expect(sentJson(challenge)).toEqual(expected);
      challenge.flush(envelope({ ...WIRE_BARE_CHALLENGE, lives_policy: 'RECOVERY' }));

      adapter
        .updateActivity('c-1', 's-1', 'n-3', {
          ...unchanged(editableNode(roadmap, 'n-3')),
          livesPolicy: 'RECOVERY',
        })
        .subscribe();
      flushRoadmapRead(WIRE_ROADMAP_BARE_CHALLENGE);
      http.expectNone(`${API_ROADMAP}/nodes/n-3`);
    });

    /*
     * Contract: a changed window or limit sets `replaceBoundaries` (`nodeEditNeedsFullReplace`) and
     * the node is replaced with the full `BackendNodeRequest`: an omitted bound means «sin límite»,
     * `null` clears a limit, and the flag itself never travels. A never-moved node gets `0, 0`.
     * Given the teacher opens n-2 from Nov 2 and allows 3 attempts, with no time limit
     * When the adapter saves it
     * Then a PUT with the whole node goes out instead of a PATCH.
     */
    it('replaces the node with the full PUT when the window or the limits change', () => {
      const current = editableNode(readRoadmap(), 'n-2');
      const edit = editedNodeFromEditor(
        {
          title: current.name,
          description: current.description ?? '',
          nodeType: current.type,
          url: '',
          challengeId: current.challengeId,
          iconKey: current.iconKey,
          isMandatory: current.isMandatory,
          difficulty: current.difficulty,
          livesPolicy: current.livesPolicy,
          available: current.available,
          availableFrom: '2026-11-02T12:00:00.000Z',
          allowedRetries: 3,
        },
        current,
      );
      adapter.updateActivity('c-1', 's-1', 'n-2', edit).subscribe();
      flushRoadmapRead();

      const request = expectRequest('PUT', '/nodes/n-2');
      const expected: Wire<BackendNodeRequest> = {
        type: 'PRACTICAL_CHALLENGE',
        name: 'Desafío',
        sort_order: 2,
        mandatory: true,
        challenge_id: 'ch-1',
        lives_policy: 'STANDARD',
        icon_key: 'GENERIC_SWORD',
        description: 'Resolver el ejercicio',
        difficulty: 'MEDIUM',
        // Never moved: no position on the read, sent back as 0 (audit row 9, lossy #4).
        position_x: 0,
        position_y: 0,
        available_from: '2026-11-02T12:00:00.000Z',
        // No `available_until`: an omitted bound is «sin límite» under the full contract.
        allowed_retries: 3,
        // Blank in the dialog: null clears a saved limit.
        time_limit_minutes: null,
      };
      expect(edit.replaceBoundaries).toBe(true);
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope(WIRE_ROADMAP.sections[0].nodes[1]));
    });

    /*
     * Contract: every value of the node's Configuración tab travels as a node override, never as a
     * challenge update: the retry budget, the time limit, the window, the difficulty and the AI
     * assistants go on the node's full PUT. The challenge catalog is not contacted at all.
     * Given the teacher sets 0 attempts, 45 minutes, a window, hard difficulty and the TUTOR
     * When the adapter saves the node
     * Then the PUT carries those node fields and no other request is made.
     */
    it('sends the whole Configuración tab as node overrides on the full PUT', () => {
      const current = editableNode(readRoadmap(), 'n-2');
      const edit = editedNodeFromEditor(
        {
          title: current.name,
          description: current.description ?? '',
          nodeType: current.type,
          url: '',
          challengeId: current.challengeId,
          iconKey: current.iconKey,
          isMandatory: current.isMandatory,
          difficulty: 'hard',
          livesPolicy: current.livesPolicy,
          available: current.available,
          availableFrom: '2026-11-10T10:00:00.000Z',
          availableUntil: '2026-11-20T10:00:00.000Z',
          allowedRetries: 0,
          timeLimitMinutes: 45,
          aiRoles: ['TUTOR'],
        },
        current,
      );
      adapter.updateActivity('c-1', 's-1', 'n-2', edit).subscribe();
      flushRoadmapRead();

      const request = expectRequest('PUT', '/nodes/n-2');
      expect(sentJson(request)).toMatchObject({
        allowed_retries: 0,
        time_limit_minutes: 45,
        available_from: '2026-11-10T10:00:00.000Z',
        available_until: '2026-11-20T10:00:00.000Z',
        difficulty: 'hard',
        ai_roles: ['TUTOR'],
      });
      request.flush(envelope(WIRE_ROADMAP.sections[0].nodes[1]));
    });

    /*
     * Contract: a reading's material travels alone, only when it changes: `PATCH
     * /nodes/{nodeId}/content` with `{ content_id }`, null unlinking it (HU-04).
     * Given the reading n-1 (material ct-1) is saved with ct-1, then ct-9, then no material
     * When each save runs
     * Then the first sends nothing, the others `{ content_id: 'ct-9' }` and `{ content_id: null }`.
     */
    it('links the material of a reading on its own PATCH, only when it changes', () => {
      // The node fields as saved, so no node PATCH: only the material can travel.
      const asSaved: NewActivity = { name: 'Lectura', type: 'theory', isMandatory: true };

      adapter.updateActivity('c-1', 's-1', 'n-1', { ...asSaved, contentId: 'ct-1' }).subscribe();
      flushRoadmapRead();
      http.expectNone(`${API_ROADMAP}/nodes/n-1/content`);

      adapter.updateActivity('c-1', 's-1', 'n-1', { ...asSaved, contentId: 'ct-9' }).subscribe();
      flushRoadmapRead();
      const link = expectRequest('PATCH', '/nodes/n-1/content');
      const linked: Wire<BackendContentLinkRequest> = { content_id: 'ct-9' };
      expect(sentJson(link)).toEqual(linked);
      link.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[0], content_id: 'ct-9' }));

      adapter.updateActivity('c-1', 's-1', 'n-1', { ...asSaved, contentId: null }).subscribe();
      flushRoadmapRead();
      const unlink = expectRequest('PATCH', '/nodes/n-1/content');
      const unlinked: Wire<BackendContentLinkRequest> = { content_id: null };
      expect(sentJson(unlink)).toEqual(unlinked);
      unlink.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[0], content_id: null }));
    });

    /*
     * Contract: a node missing from the fresh read is refused locally with 404 `node.not-found`,
     * before any write (`updateActivity`).
     * Given the node was removed by someone else
     * When the editor saves it
     * Then only the read goes out and the caller gets 404.
     */
    it('fails with 404 and sends no write for a node that is not in the roadmap', () => {
      const outcome = errorOf(
        adapter.updateActivity('c-1', 's-1', 'n-404', {
          name: 'Fantasma',
          type: 'theory',
          isMandatory: true,
        }),
      );
      flushRoadmapRead();

      http.expectNone(`${API_ROADMAP}/nodes/n-404`);
      expect(outcome.error).toMatchObject({ status: 404, code: 'node.not-found' });
    });
  });
});
