import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { authInterceptor } from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { RoadmapSelection } from '../roadmap/roadmap-selection';
import type { Activity, NewActivity, RuleGroup } from '../roadmap/roadmap.models';
import type { BackendNodeResponse } from './backend-roadmap.dto';
import { HttpRoadmapAdapter } from './http-roadmap.adapter';
import { API_ROADMAP, WIRE_ROADMAP, envelope, sentJson, type Wire } from './roadmap-wire.testing';

/** A theoretical challenge node of a draft challenge, as the creation page builds it. */
const DRAFT_CHALLENGE_NODE: NewActivity = {
  name: 'Recursión',
  type: 'theoretical-challenge',
  isMandatory: true,
  challengeId: 'ch-9',
  livesPolicy: 'STANDARD',
  available: false,
};

/** «Requires unit s-2 and node n-1»: a unit travels as a SECTION leaf. */
const RULE_WITH_A_UNIT: RuleGroup = {
  op: 'AND',
  operands: [{ elementId: 's-2', elementType: 'SECTION' }, { elementId: 'n-1' }],
};

/** The node the backend answers for the create, not startable. */
const WIRE_CREATED: Wire<BackendNodeResponse> = {
  id: 'n-9',
  type: 'THEORETICAL_CHALLENGE',
  name: 'Recursión',
  sort_order: 4,
  mandatory: true,
  challenge_id: 'ch-9',
  available: false,
};

/**
 * Wire contract of the create of a node (`POST /sections/{sectionId}/nodes`) with its initial
 * availability. The creation page of a challenge sends `available: false` for a draft challenge;
 * it travels in the same body as the rule, so the backend creates the node not startable and with
 * its prerequisites in one transaction, instead of turning it off in a second request. Through the
 * real interceptor chain (`authInterceptor` + `caseConverterInterceptor`).
 */
describe('HttpRoadmapAdapter wire contract (create a node with its availability)', () => {
  let adapter: HttpRoadmapAdapter;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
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
  });

  afterEach(() => {
    // Every test answers each request it expects: anything else, like a second write, fails here.
    http.verify();
    TestBed.resetTestingModule();
  });

  /** Creates `dto` in unit s-1 of course c-1 and returns the body of its only POST. */
  function createAndCatchBody(dto: NewActivity, rule?: RuleGroup): Record<string, unknown> {
    adapter.addActivity('c-1', 's-1', dto, 4, rule).subscribe();
    http
      .expectOne({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` })
      .flush(envelope(WIRE_ROADMAP));
    const post = http.expectOne({ method: 'POST', url: `${API_ROADMAP}/sections/s-1/nodes` });
    const body = sentJson(post) as Record<string, unknown>;
    post.flush(envelope(WIRE_CREATED));
    return body;
  }

  describe('the availability of the new node', () => {
    it('sends available false when the node has to wait', () => {
      expect(createAndCatchBody(DRAFT_CHALLENGE_NODE)).toMatchObject({ available: false });
    });

    it('sends available true when the node is asked available', () => {
      expect(createAndCatchBody({ ...DRAFT_CHALLENGE_NODE, available: true })).toMatchObject({
        available: true,
      });
    });

    it('leaves the field out when the node does not say it, so the backend keeps its default', () => {
      const { available: _omitted, ...withoutAvailability } = DRAFT_CHALLENGE_NODE;

      expect(createAndCatchBody(withoutAvailability)).not.toHaveProperty('available');
    });
  });

  describe('the rule of the new node', () => {
    it('travels in the same body as the availability, with a unit as a SECTION leaf', () => {
      const body = createAndCatchBody(DRAFT_CHALLENGE_NODE, RULE_WITH_A_UNIT);

      expect(body).toMatchObject({
        type: 'THEORETICAL_CHALLENGE',
        name: 'Recursión',
        sort_order: 4,
        challenge_id: 'ch-9',
        available: false,
        rule: {
          op: 'AND',
          operands: [{ element_id: 's-2', element_type: 'SECTION' }, { element_id: 'n-1' }],
        },
      });
    });

    it('answers the created node not startable, with no other request', () => {
      let created: Activity | undefined;
      adapter
        .addActivity('c-1', 's-1', DRAFT_CHALLENGE_NODE, 4, RULE_WITH_A_UNIT)
        .subscribe(node => (created = node));
      http
        .expectOne({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` })
        .flush(envelope(WIRE_ROADMAP));
      http
        .expectOne({ method: 'POST', url: `${API_ROADMAP}/sections/s-1/nodes` })
        .flush(envelope(WIRE_CREATED));

      expect(created).toMatchObject({ id: 'n-9', available: false, sectionId: 's-1' });
    });
  });

  describe('a content node created with its material', () => {
    const CONTENT_NODE: NewActivity = {
      name: 'Lectura',
      type: 'theory',
      isMandatory: false,
      contentId: 'mat-1',
      available: true,
    };
    const WIRE_CONTENT = { ...WIRE_CREATED, id: 'n-9', type: 'CONTENT' };

    it('creates it not startable, links the material, then enables it, in that order', () => {
      let created: Activity | undefined;
      adapter.addActivity('c-1', 's-1', CONTENT_NODE, 4).subscribe(node => (created = node));
      http
        .expectOne({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` })
        .flush(envelope(WIRE_ROADMAP));
      const post = http.expectOne({ method: 'POST', url: `${API_ROADMAP}/sections/s-1/nodes` });
      expect(sentJson(post)).toMatchObject({ available: false });
      post.flush(envelope({ ...WIRE_CONTENT, available: false }));

      const content = http.expectOne({ method: 'PATCH', url: `${API_ROADMAP}/nodes/n-9/content` });
      expect(sentJson(content)).toEqual({ content_id: 'mat-1' });
      content.flush(envelope({ ...WIRE_CONTENT, available: false }));

      const availability = http.expectOne({
        method: 'PATCH',
        url: `${API_ROADMAP}/nodes/n-9/availability`,
      });
      expect(sentJson(availability)).toEqual({ available: true });
      availability.flush(envelope({ ...WIRE_CONTENT, available: true }));

      expect(created).toMatchObject({ id: 'n-9', available: true, sectionId: 's-1' });
    });
  });

  it('sends source course and source node when cloning a challenge', () => {
    let created: Activity | undefined;
    adapter
      .cloneChallengeActivity('c-1', 's-1', 'origin-course', 'origin-node', DRAFT_CHALLENGE_NODE, 4)
      .subscribe(node => (created = node));
    http
      .expectOne({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` })
      .flush(envelope(WIRE_ROADMAP));
    const post = http.expectOne({
      method: 'POST',
      url: `${API_ROADMAP}/sections/s-1/nodes/clone`,
    });

    expect(sentJson(post)).toMatchObject({
      source_course_id: 'origin-course',
      source_node_id: 'origin-node',
      node: {
        type: 'THEORETICAL_CHALLENGE',
        challenge_id: 'ch-9',
        sort_order: 4,
      },
    });
    post.flush(envelope(WIRE_CREATED));
    expect(created).toMatchObject({ id: 'n-9', sectionId: 's-1' });
  });

  describe('the full edit of a node', () => {
    it('never sends the availability: the PUT ignores it and it has its own endpoint', () => {
      adapter
        .updateActivity('c-1', 's-1', 'n-2', {
          ...DRAFT_CHALLENGE_NODE,
          challengeId: 'ch-1',
          replaceBoundaries: true,
        })
        .subscribe();
      http
        .expectOne({ method: 'GET', url: `${API_ROADMAP}/courses/c-1` })
        .flush(envelope(WIRE_ROADMAP));
      const put = http.expectOne({ method: 'PUT', url: `${API_ROADMAP}/nodes/n-2` });

      expect(sentJson(put)).not.toHaveProperty('available');
      put.flush(envelope({ ...WIRE_CREATED, id: 'n-2' }));
    });
  });
});
