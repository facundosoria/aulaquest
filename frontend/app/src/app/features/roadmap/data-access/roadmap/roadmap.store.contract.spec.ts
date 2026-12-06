import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  type TestRequest,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi, type MockInstance } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { editedNodeWith } from '../../ui/entity-editor-dialog/editor-mappers';
import { SaveFeedbackService } from '../feedback/save-feedback.service';
import type {
  BackendTypedRelationPatch,
  BackendTypedRelationRequest,
  BackendTypedRelationResponse,
} from '../roadmap-http/backend-graph-view.dto';
import type {
  BackendNodePatch,
  BackendNodeRequest,
  BackendNodeResponse,
  BackendRuleTreeRequest,
  BackendSectionRulesRequest,
} from '../roadmap-http/backend-roadmap.dto';
import { HttpRoadmapAdapter, RoadmapApiError } from '../roadmap-http/http-roadmap.adapter';
import {
  API_ROADMAP,
  WIRE_ROADMAP,
  envelope,
  sentJson,
  serviceProblem,
  type Wire,
} from '../roadmap-http/roadmap-wire.testing';
import { RoadmapDataPort } from './roadmap-data.port';
import { RoadmapSelection } from './roadmap-selection';
import {
  activitiesOf,
  isEditableActivity,
  type EditableActivity,
  type NewActivity,
  type RuleGroup,
} from './roadmap.models';
import { RoadmapStore } from './roadmap.store';
import { SyncChannelService } from './sync-channel.service';

/** A — n-1 AND (n-2 OR n-4) — as a screen hands it to the store. */
const COMBINED: RuleGroup = {
  op: 'AND',
  operands: [
    { elementId: 'n-1' },
    { op: 'OR', operands: [{ elementId: 'n-2' }, { elementId: 'n-4' }] },
  ],
};

const COMBINED_WIRE: Wire<BackendRuleTreeRequest> = {
  rule: {
    op: 'AND',
    operands: [
      { element_id: 'n-1' },
      { op: 'OR', operands: [{ element_id: 'n-2' }, { element_id: 'n-4' }] },
    ],
  },
};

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

/** A reading the creation wizard adds at the end of unit s-1. */
const NEW_READING: NewActivity = { name: 'Repaso', type: 'theory', isMandatory: true };

/** The node the backend answers for that create. */
const CREATED_READING: Wire<BackendNodeResponse> = {
  id: 'n-9',
  type: 'CONTENT',
  name: 'Repaso',
  sort_order: 4,
  mandatory: true,
};

/**
 * Store-level wire contract of the teacher's learning map editor and prerequisites screen: the
 * `RoadmapStore` methods those screens call, run on the real `HttpRoadmapAdapter` and the
 * interceptor chain, down to the requests `HttpTestingController` sees.
 *
 * The adapter spec (`http-roadmap.contract.spec.ts`) pins each body; this one pins what only the
 * store decides: which route a screen choice takes (`saveRules` flat vs tree), which requests a
 * flow chains and in which order (create a node, then save its rule with the id the backend
 * gave), that every save re-reads the roadmap (the section-rules answer is ignored, audit row 1)
 * while an edit with nothing to write claims no save, and what the teacher is told on failure.
 * Breaking it shows a saved state that is not saved, or loses the rule of a node just created.
 */
describe('RoadmapStore wire contract (editor flows over HTTP)', () => {
  let store: RoadmapStore;
  let http: HttpTestingController;
  let i18n: I18nPort;
  let okSpy: MockInstance<(message: string) => void>;
  let errorSpy: MockInstance<(message: string) => void>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        RoadmapStore,
        RoadmapSelection,
        { provide: RoadmapDataPort, useClass: HttpRoadmapAdapter },
        // Cross-tab sync reloads on its own; it is not part of this contract.
        { provide: SyncChannelService, useValue: null },
        {
          provide: AuthService,
          useValue: {
            currentUser: (): null => null,
            roles: (): string => 'teacher',
            clearLocalSession: vi.fn(),
          },
        },
        {
          provide: Router,
          useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/roadmap/teacher' },
        },
        {
          provide: ToastService,
          useValue: { error: vi.fn(), success: vi.fn(() => 'toast-1'), dismiss: vi.fn() },
        },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        { provide: LoggerService, useValue: { error: vi.fn() } },
      ],
    });
    store = TestBed.inject(RoadmapStore);
    http = TestBed.inject(HttpTestingController);
    i18n = TestBed.inject(I18nPort);
    const feedback = TestBed.inject(SaveFeedbackService);
    okSpy = vi.spyOn(feedback, 'ok').mockImplementation(() => undefined);
    errorSpy = vi.spyOn(feedback, 'error').mockImplementation(() => undefined);
    openCourse();
  });

  afterEach(() => {
    http.verify();
    TestBed.resetTestingModule();
  });

  /** The one pending request with this method and path under `/api/roadmap`. */
  function expectRequest(method: string, path: string): TestRequest {
    return http.expectOne({ method, url: `${API_ROADMAP}${path}` });
  }

  /** Answers a read of course c-1 (primary roadmap r-1): every open, reload and adapter re-read. */
  function flushRoadmapRead(): void {
    expectRequest('GET', '/courses/c-1').flush(envelope(WIRE_ROADMAP));
  }

  /** No roadmap read is pending: the store did not reload. */
  function expectNoReload(): void {
    http.expectNone({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` });
  }

  /**
   * Opens c-1 as the teacher's editor does. The level HUD reads on its own once effects run; a
   * teacher gets 403 there, and that read is not part of the contract.
   */
  function openCourse(): void {
    store.open('c-1');
    flushRoadmapRead();
    TestBed.tick();
    for (const level of http.match(`${API_ROADMAP}/courses/c-1/students/me/level`)) {
      level.flush(serviceProblem(403, 'FORBIDDEN'), { status: 403, statusText: 'Forbidden' });
    }
  }

  /** An editable node of the open roadmap, as the editor holds it. */
  function editableNode(id: string): EditableActivity {
    const found = activitiesOf(store.roadmap()?.sections ?? []).find(node => node.id === id);
    if (!found || !isEditableActivity(found)) throw new Error(`fixture node ${id} is not editable`);
    return found;
  }

  /**
   * `saveRules` -> `PATCH /nodes/{nodeId}/rules` (HU-13 / HU-59; audit row 1). Called by «Guardar»
   * of the graph editor's prerequisites panel and of the prerequisites screen for a node, with
   * `{ mode, prerequisiteIds, rule? }`. The store must route a choice with `rule` to the tree body
   * and anything else to the flat body, never both.
   */
  describe('saveRules (node rules)', () => {
    /*
     * Contract: a choice without `rule` is saved as a one-level tree (`BackendRuleTreeRequest`),
     * because the live backend rejects the flat `{ mode, prerequisite_node_ids }` body with
     * `ROADMAP_RULE_REQUEST_INCOMPLETE`; a success re-reads the roadmap before telling the teacher.
     * Given the teacher saves n-3 as "n-1 OR n-2"
     * When the backend accepts it
     * Then the PATCH carries the one-level tree, the roadmap is read again and «Reglas guardadas» shows.
     */
    it('sends a flat choice as a one-level tree, then reloads and confirms', () => {
      const onOk = vi.fn();
      store.saveRules('n-3', { mode: 'OR', prerequisiteIds: ['n-1', 'n-2'] }, onOk);

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'OR', operands: [{ element_id: 'n-1' }, { element_id: 'n-2' }] },
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope({ mode: 'OR', prerequisite_node_ids: ['n-1', 'n-2'] }));
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.rulesSaved'));
    });

    /*
     * Contract: a choice with `rule` goes as `{ rule }` alone, whatever its flat fields say (store
     * `saveRules`, DTO `BackendRuleTreeRequest`): the screens send both, the backend takes one.
     * Given the teacher saves n-3 as n-1 AND (n-2 OR n-4)
     * When the store saves the choice
     * Then the PATCH body is the tree only and the roadmap is read again.
     */
    it('sends a choice with rule as { rule } only, then reloads', () => {
      const onOk = vi.fn();
      store.saveRules(
        'n-3',
        { mode: 'AND', prerequisiteIds: ['n-1', 'n-2', 'n-4'], rule: COMBINED },
        onOk,
      );

      const request = expectRequest('PATCH', '/nodes/n-3/rules');
      expect(sentJson(request)).toEqual(COMBINED_WIRE);
      request.flush(
        envelope({
          mode: 'AND',
          prerequisite_node_ids: ['n-1', 'n-2', 'n-4'],
          rule: COMBINED_WIRE.rule,
        }),
      );
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
    });

    /*
     * Contract: a refused save does not reload, hands the error to the screen (which keeps the
     * draft) and tells the teacher the reason by its code (port `updateRules`: 409 for a cycle;
     * `errors.byCode.ROADMAP_NODE_PREREQUISITE_CYCLE`).
     * Given the backend answers 409 `ROADMAP_NODE_PREREQUISITE_CYCLE`
     * When the save fails
     * Then onError gets the RoadmapApiError, the cycle text is shown and nothing is re-read.
     */
    it('reports a 409 cycle by its code and does not reload', () => {
      const onError = vi.fn();
      store.saveRules('n-1', { mode: 'AND', prerequisiteIds: ['n-3'] }, vi.fn(), onError);

      expectRequest('PATCH', '/nodes/n-1/rules').flush(
        serviceProblem(409, 'ROADMAP_NODE_PREREQUISITE_CYCLE'),
        { status: 409, statusText: 'Conflict' },
      );

      expectNoReload();
      expect(onError).toHaveBeenCalledWith(expect.any(RoadmapApiError));
      expect(errorSpy).toHaveBeenCalledWith(
        i18n.t('errors.byCode.ROADMAP_NODE_PREREQUISITE_CYCLE'),
      );
    });
  });

  /**
   * `saveUnitRules` -> `PATCH /sections/{sectionId}/rules` (HU-58; audit rows 1, 5, 6). Called by
   * «Guardar» of the prerequisites screen for a unit (opened from the graph editor). The answer is
   * ignored, so the reload is the only way the editor learns what was stored.
   */
  describe('saveUnitRules (unit rules)', () => {
    /*
     * Contract: a flat unit choice goes as `BackendSectionRulesRequest` and a success re-reads the
     * roadmap (audit row 1: "Refetch the roadmap after a section-rule save").
     * Given the teacher saves unit s-2 as "after s-1"
     * When the backend accepts it with no content
     * Then the PATCH carries `{ mode, prerequisite_section_ids }` and the roadmap is read again.
     */
    it('sends a flat unit choice with prerequisite_section_ids, then reloads and confirms', () => {
      const onOk = vi.fn();
      store.saveUnitRules('s-2', { mode: 'AND', prerequisiteIds: ['s-1'] }, onOk);

      const request = expectRequest('PATCH', '/sections/s-2/rules');
      const expected: Wire<BackendSectionRulesRequest> = {
        mode: 'AND',
        prerequisite_section_ids: ['s-1'],
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(null, { status: 204, statusText: 'No Content' });
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.unitRulesSaved'));
    });

    /*
     * Contract: a unit choice with `rule` (a minimum XP) goes as `{ rule }` with `min_xp` on the
     * root (port `updateSectionRuleTree`).
     * Given the teacher saves unit s-2 as "after s-1 and 500 XP"
     * When the store saves the choice
     * Then the PATCH body is the tree with `min_xp: 500` and the roadmap is read again.
     */
    it('sends a unit choice with rule as { rule } with min_xp, then reloads', () => {
      store.saveUnitRules('s-2', {
        mode: 'AND',
        prerequisiteIds: ['s-1'],
        rule: { op: 'AND', operands: [{ elementId: 's-1' }], minXp: 500 },
      });

      const request = expectRequest('PATCH', '/sections/s-2/rules');
      const expected: Wire<BackendRuleTreeRequest> = {
        rule: { op: 'AND', operands: [{ element_id: 's-1' }], min_xp: 500 },
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(null, { status: 204, statusText: 'No Content' });
      flushRoadmapRead();
    });

    /*
     * Contract: `rule.min-xp-not-enforced` has no entry in the error dictionary (audit row 6), so
     * the teacher gets the unit-rules failure text plus the generic 400 reason, never the backend
     * `detail`.
     * Given the backend refuses the minimum XP with 400 `rule.min-xp-not-enforced`
     * When the save fails
     * Then onError runs, the message starts with the unit-rules failure and nothing is re-read.
     */
    it('reports an unmapped rule.min-xp-not-enforced with the unit-rules failure text', () => {
      const onError = vi.fn();
      store.saveUnitRules(
        's-2',
        {
          mode: 'AND',
          prerequisiteIds: [],
          rule: { op: 'AND', operands: [], minXp: 300 },
        },
        vi.fn(),
        onError,
      );

      expectRequest('PATCH', '/sections/s-2/rules').flush(
        {
          type: 'https://tpi.utn.frc/errors/rule.min-xp-not-enforced',
          title: 'Not enforced',
          status: 400,
          detail: 'Detalle interno del backend que no se muestra',
        },
        { status: 400, statusText: 'Bad Request' },
      );

      expectNoReload();
      expect(onError).toHaveBeenCalledWith(expect.any(RoadmapApiError));
      const shown = errorSpy.mock.calls[0]?.[0] ?? '';
      expect(shown.startsWith(i18n.t('roadmapStore.unitRulesFailed').replace(/\.$/, ''))).toBe(
        true,
      );
      expect(shown).not.toContain('Detalle interno');
    });
  });

  /**
   * `addActivityAt(..., rule)` -> `POST /sections/{sectionId}/nodes` with the rule in its body
   * (HU-59). Called by «Guardar» of the node creation wizard with the prerequisites the teacher
   * chose. The backend saves the node and its rule in one transaction, so a node is never left
   * without its prerequisites (nor, when the create asks so, startable) between two requests.
   */
  describe('addActivityAt with the wizard rule (one create with its rule)', () => {
    /*
     * Contract: GET (the adapter reads the unit), POST the node with the next `sort_order` and the
     * tree rule in the same body, then reload (store `addActivityAt`, DTO `BackendNodeRequest`).
     * The wizard rule travels in the create, never as a second request.
     * Given the wizard adds a reading at the end of s-1 requiring n-1 AND (n-2 OR n-4)
     * When the backend creates it as n-9
     * Then the POST carries `{ rule }`, no PATCH /rules follows, and the roadmap is read again.
     */
    it('creates the node with its tree rule in the same body', () => {
      const onOk = vi.fn();
      store.addActivityAt('s-1', NEW_READING, '__end', onOk, vi.fn(), COMBINED);

      flushRoadmapRead();
      const create = expectRequest('POST', '/sections/s-1/nodes');
      const expected: Wire<BackendNodeRequest> = {
        type: 'CONTENT',
        name: 'Repaso',
        // After n-3 (sort_order 3): the backend inserts there and shifts the rest.
        sort_order: 4,
        mandatory: true,
        rule: COMBINED_WIRE.rule,
      };
      expect(sentJson(create)).toEqual(expected);
      create.flush(envelope(CREATED_READING));
      http.expectNone(`${API_ROADMAP}/nodes/n-9/rules`);
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.nodeAdded'));
    });

    /*
     * Given a screen that says «added» on its own and asks the store to stay silent
     * When the node is created
     * Then the node is created and handed back, and the store toasts nothing.
     */
    it('does not toast the success when the screen asks for silence', () => {
      const onOk = vi.fn();
      store.addActivityAt('s-1', NEW_READING, '__end', onOk, vi.fn(), COMBINED, { silent: true });

      flushRoadmapRead();
      expectRequest('POST', '/sections/s-1/nodes').flush(envelope(CREATED_READING));
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).not.toHaveBeenCalled();
    });

    /*
     * Contract: a flat wizard rule travels in the create too, as a one-level tree (store
     * `addActivityAt`).
     * Given the wizard adds a reading requiring n-1 OR n-2
     * When the backend creates it as n-9
     * Then the POST carries `{ rule: { op: 'OR', operands: [n-1, n-2] } }` and no PATCH follows.
     */
    it('sends a flat wizard rule in the create as a one-level tree', () => {
      store.addActivityAt('s-1', NEW_READING, '__end', vi.fn(), vi.fn(), {
        op: 'OR',
        operands: [{ elementId: 'n-1' }, { elementId: 'n-2' }],
      });

      flushRoadmapRead();
      const create = expectRequest('POST', '/sections/s-1/nodes');
      expect(sentJson(create)).toMatchObject({
        rule: { op: 'OR', operands: [{ element_id: 'n-1' }, { element_id: 'n-2' }] },
      });
      create.flush(envelope(CREATED_READING));
      http.expectNone(`${API_ROADMAP}/nodes/n-9/rules`);
      flushRoadmapRead();
    });

    /*
     * Contract: an empty wizard rule sends no rule at all: a new node starts without rules, and no
     * unit-order default is applied (store `addActivityAt`).
     * Given the wizard adds a reading with no prerequisites marked
     * When the backend creates it
     * Then the POST has no `rule` and is followed directly by the reload, with no PATCH /rules.
     */
    it('sends no rule for an empty wizard rule', () => {
      store.addActivityAt('s-1', NEW_READING, '__end', vi.fn(), vi.fn(), {
        op: 'AND',
        operands: [],
      });

      flushRoadmapRead();
      const create = expectRequest('POST', '/sections/s-1/nodes');
      expect(sentJson(create)).not.toHaveProperty('rule');
      create.flush(envelope(CREATED_READING));

      http.expectNone(`${API_ROADMAP}/nodes/n-9/rules`);
      flushRoadmapRead();
    });

    /*
     * Contract: a refused rule refuses the create: there is no node to keep, so the store does not
     * reload, does not close the wizard (onError, so the teacher can fix the rule and save again)
     * and shows the failure.
     * Given the create of the reading with its rule is refused with 400 `rule.empty-group`
     * When the backend answers
     * Then onError runs, onOk does not, no success is shown and the error is.
     */
    it('creates nothing and says so when its rule is refused', () => {
      const onOk = vi.fn();
      const onError = vi.fn();
      store.addActivityAt('s-1', NEW_READING, '__end', onOk, onError, COMBINED);

      flushRoadmapRead();
      expectRequest('POST', '/sections/s-1/nodes').flush(
        serviceProblem(400, 'ROADMAP_RULE_EMPTY_GROUP'),
        { status: 400, statusText: 'Bad Request' },
      );

      expect(onOk).not.toHaveBeenCalled();
      expect(onError).toHaveBeenCalledTimes(1);
      expect(okSpy).not.toHaveBeenCalled();
      expect(errorSpy).toHaveBeenCalledTimes(1);
    });
  });

  /**
   * `addRelation` / `updateRelation` / `removeRelation` -> `/roadmaps/{roadmapId}/relations`
   * (HU-65; audit row 11). Called by the graph editor when the teacher confirms a pending
   * connection, saves the edge panel or confirms removing an edge. The roadmap id comes from the
   * read `open()` made, so a relation always lands on the roadmap on screen.
   */
  describe('typed relations (graph editor connections)', () => {
    /*
     * Contract: the store creates the relation on the roadmap it opened (r-1) with
     * `BackendTypedRelationRequest`, then reloads, so the edge comes from the backend.
     * Given the teacher connects n-1 to n-3 as RECOMMENDS
     * When the backend creates it
     * Then the POST goes to /roadmaps/r-1/relations, the roadmap is read again and onOk runs.
     */
    it('creates the relation on the open roadmap, then reloads and confirms', () => {
      const onOk = vi.fn();
      store.addRelation('n-1', 'n-3', 'RECOMMENDS', onOk);

      const request = expectRequest('POST', '/roadmaps/r-1/relations');
      const expected: Wire<BackendTypedRelationRequest> = {
        source_id: 'n-1',
        target_id: 'n-3',
        relation_type: 'recommends',
      };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope(WIRE_RELATION));
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.relationAdded'));
    });

    /*
     * Contract: a duplicate (409, port `addRelation`) is reported by its code and not reloaded;
     * the editor gets the error to reject the pending connection.
     * Given the backend answers 409 `ROADMAP_RELATION_DUPLICATE`
     * When the create fails
     * Then onError gets the RoadmapApiError and the duplicate text is shown.
     */
    it('reports a duplicate relation by its code and does not reload', () => {
      const onError = vi.fn();
      store.addRelation('n-1', 'n-3', 'RECOMMENDS', vi.fn(), onError);

      expectRequest('POST', '/roadmaps/r-1/relations').flush(
        serviceProblem(409, 'ROADMAP_RELATION_DUPLICATE'),
        { status: 409, statusText: 'Conflict' },
      );

      expectNoReload();
      expect(onError).toHaveBeenCalledWith(expect.any(RoadmapApiError));
      expect(errorSpy).toHaveBeenCalledWith(i18n.t('errors.byCode.ROADMAP_RELATION_DUPLICATE'));
    });

    /*
     * Contract: «Guardar» of the edge panel sends `{ label: label || null, visible }`; the adapter
     * turns the null label into "" (`BackendTypedRelationPatch.label` is a string), then the store
     * reloads.
     * Given the teacher blanks the label and hides the edge rel-1
     * When the store saves it
     * Then the PATCH body is `{ label: '', visible: false }` and the roadmap is read again.
     */
    it('saves the edge panel as { label, visible }, then reloads', () => {
      store.updateRelation('rel-1', { label: null, visible: false });

      const request = expectRequest('PATCH', '/roadmaps/r-1/relations/rel-1');
      const expected: Wire<BackendTypedRelationPatch> = { label: '', visible: false };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope({ ...WIRE_RELATION, label: '', visible: false }));
      flushRoadmapRead();

      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.relationUpdated'));
    });

    /*
     * Contract: removing an edge is one DELETE of that relation id (204), then a reload.
     * Given the teacher confirms removing rel-1
     * When the backend answers 204
     * Then the roadmap is read again and onOk runs.
     */
    it('removes exactly that relation with DELETE, then reloads', () => {
      const onOk = vi.fn();
      store.removeRelation('rel-1', onOk);

      expectRequest('DELETE', '/roadmaps/r-1/relations/rel-1').flush(null, {
        status: 204,
        statusText: 'No Content',
      });
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.relationRemoved'));
    });
  });

  /**
   * `editActivity` -> `PATCH /nodes/{nodeId}` with the changed fields, or no write when nothing
   * changed (T-41.1; the full PUT of `replaceBoundaries` is pinned in the adapter spec). Called by
   * «Guardar datos» of the graph editor with `editedNodeWith(node, { name, isMandatory })`. The
   * adapter re-reads the roadmap before the write and the store reloads after it; with nothing
   * written there is neither a reload nor a confirmation.
   */
  describe('editActivity («Guardar datos»)', () => {
    /*
     * Contract: GET (fresh node), PATCH only the changed fields, then reload (store `editActivity`,
     * adapter `updateActivity` / `nodePatchFor`).
     * Given the teacher renames n-2
     * When the backend accepts the PATCH
     * Then the requests are GET, PATCH /nodes/n-2 `{ name }`, GET, and «Contenido guardado».
     */
    it('re-reads, PATCHes the changed fields and reloads', () => {
      const onOk = vi.fn();
      store.editActivity(
        's-1',
        'n-2',
        editedNodeWith(editableNode('n-2'), { name: 'Desafío final', isMandatory: true }),
        onOk,
      );

      flushRoadmapRead();
      const request = expectRequest('PATCH', '/nodes/n-2');
      const expected: Wire<BackendNodePatch> = { name: 'Desafío final' };
      expect(sentJson(request)).toEqual(expected);
      request.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[1], name: 'Desafío final' }));
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.nodeSaved'));
    });

    /*
     * Contract: an edit with nothing to write is not a save. The port answers the node as it was
     * read, the store sees it equals the one on screen (store `editActivity`) and neither reloads
     * nor shows «Contenido guardado»; onOk still runs, so the inspector leaves its saving state.
     * Given «Guardar datos» without changes on the reading n-1, the challenge n-2 and the exam n-3
     * When the store saves each one
     * Then only the adapter's re-read goes out, onOk runs once per save and nothing is confirmed.
     */
    it('neither reloads nor confirms an unchanged node, and still calls onOk', () => {
      const onOk = vi.fn();

      for (const id of ['n-1', 'n-2', 'n-3']) {
        const current = editableNode(id);
        store.editActivity(
          's-1',
          id,
          editedNodeWith(current, { name: current.name, isMandatory: current.isMandatory }),
          onOk,
        );
        flushRoadmapRead();

        http.expectNone(`${API_ROADMAP}/nodes/${id}`);
        expectNoReload();
      }

      expect(onOk).toHaveBeenCalledTimes(3);
      expect(okSpy).not.toHaveBeenCalled();
      expect(errorSpy).not.toHaveBeenCalled();
    });

    /*
     * Contract: the no-op check compares the answer with the node on screen, so a write the
     * backend answers with a different node is still a save (store `editActivity`).
     * Given the teacher empties the description of n-2
     * When the backend accepts the PATCH `{ description: '' }`
     * Then the roadmap is read again and «Contenido guardado» shows.
     */
    it('still reloads and confirms an edit whose only change is a cleared description', () => {
      const onOk = vi.fn();
      store.editActivity(
        's-1',
        'n-2',
        {
          ...editedNodeWith(editableNode('n-2'), { name: 'Desafío', isMandatory: true }),
          description: '',
        },
        onOk,
      );

      flushRoadmapRead();
      const request = expectRequest('PATCH', '/nodes/n-2');
      expect(sentJson(request)).toEqual({ description: '' });
      request.flush(envelope({ ...WIRE_ROADMAP.sections[0].nodes[1], description: '' }));
      flushRoadmapRead();

      expect(onOk).toHaveBeenCalledTimes(1);
      expect(okSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.nodeSaved'));
    });

    /*
     * Contract: a name the backend refuses (400 `VALIDATION_ERROR` on field `name`, with `min` /
     * `max` params) is shown with the store's own length text, and nothing is re-read.
     * Given the backend refuses the new name with min 3, max 80
     * When the PATCH fails
     * Then onError runs and the teacher reads the 3-80 length rule.
     */
    it('shows the name length rule of a 400 validation problem and does not reload', () => {
      const onError = vi.fn();
      store.editActivity(
        's-1',
        'n-2',
        editedNodeWith(editableNode('n-2'), { name: 'Da', isMandatory: true }),
        vi.fn(),
        onError,
      );

      flushRoadmapRead();
      const request = expectRequest('PATCH', '/nodes/n-2');
      expect(sentJson(request)).toEqual({ name: 'Da' });
      request.flush(
        serviceProblem(400, 'VALIDATION_ERROR', {
          errors: [{ field: 'name', code: 'Size', params: { min: 3, max: 80 } }],
        }),
        { status: 400, statusText: 'Bad Request' },
      );

      expectNoReload();
      expect(onError).toHaveBeenCalledTimes(1);
      expect(errorSpy).toHaveBeenCalledWith(i18n.t('roadmapStore.nameLength', { min: 3, max: 80 }));
    });
  });
});
