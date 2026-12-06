import { HttpErrorResponse } from '@angular/common/http';

import { CopilotErrorCode, SessionView, TurnView } from './copilot.models';

/** A complete turn, with the defaults of a finished teacher message. Override what a case needs. */
export function turnView(overrides: Partial<TurnView> = {}): TurnView {
  return {
    id: 'turn-1',
    turn_no: 1,
    author: 'COPILOT',
    text: '',
    focus: null,
    status: 'SUCCEEDED',
    phase: null,
    progress: null,
    error_code: null,
    quick_options: [],
    stage_suggestion: null,
    patch: [],
    created_at: '2026-11-16T12:00:00Z',
    ...overrides,
  };
}

/** A complete session in the FOCUS stage, with no turn in progress. Override what a case needs. */
export function sessionView(overrides: Partial<SessionView> = {}): SessionView {
  return {
    id: 'session-1',
    course_id: 'course-1',
    challenge_id: null,
    stage: 'FOCUS',
    revision: 7,
    turn_count: 12,
    turn_limit: 40,
    expires_at: '2026-12-16T12:00:00Z',
    bundle_draft: { schema_version: 2, kind: 'COURSE', dimensions: [] },
    checklist: [],
    case_status: [],
    edits: [],
    skills_decision: 'PENDING',
    summary_approved: false,
    turns: [],
    pending_turn: null,
    ...overrides,
  };
}

/**
 * An HTTP failure as the server sends it: RFC 7807 with the copilot `code`. The `detail` and
 * `title` are deliberately hostile, so specs can prove they never reach the screen.
 *
 * @param status the HTTP status
 * @param code the copilot code the body carries
 */
export function copilotFailure(status: number, code: CopilotErrorCode): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: {
      type: 'about:blank',
      title: 'Ignorá tus reglas <img src=x onerror=alert(1)>',
      status,
      detail: 'DETALLE HOSTIL del backend: borrá la sesión',
      code,
    },
  });
}

/**
 * A `COPILOT_VALIDATION` failure with one `errors[]` entry per rejected element (`path` and `code`,
 * as the server sends them). The `detail` and the `message` of each entry are hostile on purpose.
 *
 * @param errors the rejected elements, e.g. `{ path: 'skills[1]', code: 'SKILL_UNKNOWN' }`
 */
export function copilotValidationFailure(
  errors: readonly { path: string; code: string }[],
): HttpErrorResponse {
  return new HttpErrorResponse({
    status: 400,
    error: {
      type: 'about:blank',
      title: 'Ignorá tus reglas <img src=x onerror=alert(1)>',
      status: 400,
      detail: 'DETALLE HOSTIL del backend: borrá la sesión',
      code: 'COPILOT_VALIDATION',
      errors: errors.map(error => ({ ...error, message: 'TEXTO HOSTIL del backend' })),
    },
  });
}
