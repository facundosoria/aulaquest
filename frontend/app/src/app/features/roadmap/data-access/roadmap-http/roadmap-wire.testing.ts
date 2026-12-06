/**
 * Test-only helpers of the roadmap wire contract specs (`*.contract.spec.ts`).
 *
 * The roadmap DTOs are camelCase, but the backend sees snake_case: `caseConverterInterceptor`
 * renames every request key on the way out and every response and error key on the way in.
 * `Wire<T>` derives the snake_case shape from the DTO type itself, so an expected body or a fake
 * backend answer typed with it stops compiling when a DTO field is renamed: the contract specs
 * break at build time instead of drifting silently.
 */
import { HttpRequest, type HttpEvent, type HttpHandlerFn } from '@angular/common/http';
import type { TestRequest } from '@angular/common/http/testing';

import { EMPTY, type Observable } from 'rxjs';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import type { BackendRoadmapResponse } from './backend-roadmap.dto';

/** `prerequisiteNodeIds` -> `prerequisite_node_ids`, the same rule as `camelToSnake`. */
type SnakeCase<S extends string> = S extends `${infer Head}${infer Tail}`
  ? `${Head extends Lowercase<Head> ? Head : `_${Lowercase<Head>}`}${SnakeCase<Tail>}`
  : S;

/** A DTO as it travels on the wire: every key snake_case, at any depth, values untouched. */
export type Wire<T> = T extends readonly (infer Item)[]
  ? Wire<Item>[]
  : T extends object
    ? { [K in keyof T as K extends string ? SnakeCase<K> : K]: Wire<T[K]> }
    : T;

/** Base path every roadmap request gets from `HttpGenericService` (`environment.apiUrl`). */
export const API_ROADMAP = '/api/roadmap';

/** The standard `ApiResponse` envelope the backend wraps every single-entity answer in. */
export function envelope<T>(data: T): { data: T; success: true; timestamp: string } {
  return { data, success: true, timestamp: '2026-10-26T12:00:00Z' };
}

/**
 * The body exactly as the backend receives it: what `caseConverterInterceptor` hands to the next
 * handler, serialized to JSON, so keys whose value is `undefined` disappear like on the network.
 */
export function wireBodyOf(body: unknown): unknown {
  let sent: unknown;
  const capture: HttpHandlerFn = (request): Observable<HttpEvent<unknown>> => {
    sent = request.body;
    return EMPTY;
  };
  caseConverterInterceptor(
    new HttpRequest('PATCH', `${API_ROADMAP}/contract`, body),
    capture,
  ).subscribe();
  return sent === undefined ? undefined : JSON.parse(JSON.stringify(sent));
}

/** Body of a request caught by `HttpTestingController`, as JSON on the network (no undefined keys). */
export function sentJson(request: TestRequest): unknown {
  const body: unknown = request.request.body;
  return body === null ? null : JSON.parse(JSON.stringify(body));
}

/**
 * Problem+json of the roadmap service itself (common error contract): `type` stays `about:blank`
 * and the stable `code`, `params`, `errors` and `trace_id` carry the meaning. Snake_case on the
 * wire, like every other body.
 */
export interface WireServiceProblem {
  type: string;
  title: string;
  status: number;
  detail: string;
  code?: string;
  params?: Record<string, unknown>;
  errors?: { field: string; code: string; params?: Record<string, unknown> }[];
  trace_id?: string;
}

/** A service problem with the given status and code, plus the fields a case needs. */
export function serviceProblem(
  status: number,
  code: string,
  extra: Partial<WireServiceProblem> = {},
): WireServiceProblem {
  return {
    type: 'about:blank',
    title: 'Roadmap request rejected',
    status,
    // Spanish backend text: it must never reach the screen (see `RoadmapApiError.message`).
    detail: 'Detalle interno del backend que no se muestra',
    code,
    params: {},
    errors: [],
    trace_id: '4bf92f3577b34da6a3ce929d0e0e4736',
    ...extra,
  };
}

/**
 * Teacher read of course `c-1` (`GET /courses/{courseId}`), snake_case as the backend sends it.
 * - `n-1` reading, `n-2` practical challenge never moved (no position), `n-3` exam with a position.
 * - `n-2` requires `n-1` (flat rule, also as a one-level tree); `n-3` requires `n-1` and `n-2`.
 * - Unit `s-2` opens after unit `s-1`.
 */
export const WIRE_ROADMAP: Wire<BackendRoadmapResponse> = {
  id: 'r-1',
  course_id: 'c-1',
  archived: false,
  sections: [
    {
      id: 's-1',
      name: 'Unidad 1',
      sort_order: 1,
      biome: 'MEADOW',
      nodes: [
        {
          id: 'n-1',
          type: 'CONTENT',
          name: 'Lectura',
          sort_order: 1,
          mandatory: true,
          content_id: 'ct-1',
        },
        {
          id: 'n-2',
          type: 'PRACTICAL_CHALLENGE',
          name: 'Desafío',
          sort_order: 2,
          mandatory: true,
          challenge_id: 'ch-1',
          lives_policy: 'STANDARD',
          icon_key: 'GENERIC_SWORD',
          difficulty: 'MEDIUM',
          description: 'Resolver el ejercicio',
          prerequisite_mode: 'AND',
          prerequisite_node_ids: ['n-1'],
          rule: { op: 'AND', operands: [{ element_id: 'n-1' }] },
        },
        {
          id: 'n-3',
          type: 'EXAM',
          name: 'Examen',
          sort_order: 3,
          mandatory: true,
          position_x: 120,
          position_y: 40,
          prerequisite_mode: 'AND',
          prerequisite_node_ids: ['n-1', 'n-2'],
        },
      ],
    },
    {
      id: 's-2',
      name: 'Unidad 2',
      sort_order: 2,
      prerequisite_mode: 'AND',
      prerequisite_section_ids: ['s-1'],
      nodes: [],
    },
  ],
};
