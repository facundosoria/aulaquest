import { m } from '../messages/index';
export const TUTOR_FAILURE_MESSAGES = {
  get 'invalid-message'() {
    return m('tutorTutorErrors.escribe-una-pregunta-de-hasta');
  },
  get 'invalid-selection'() {
    return m('tutorTutorErrors.la-seleccion-de-material-no');
  },
  get offline() {
    return m('tutorTutorErrors.vuelve-a-conectarte-antes-de');
  },
  get 'session-ended'() {
    return m('tutorTutorErrors.hace-falta-una-sesion-de');
  },
  get 'rate-limited'() {
    return m('tutorTutorErrors.llegaste-al-limite-de-consultas');
  },
  get timeout() {
    return m('tutorTutorErrors.el-tutor-no-respondio-a');
  },
  get 'result-uncertain'() {
    return m('tutorTutorErrors.no-estamos-seguros-de-que');
  },
  get unavailable() {
    return m('tutorTutorErrors.el-tutor-no-esta-disponible');
  },
  get denied() {
    return m('tutorTutorErrors.el-tutor-no-esta-disponible-2');
  },
  get disabled() {
    return m('tutorTutorErrors.este-desafio-no-tiene-tutor');
  },
  get 'invalid-response'() {
    return m('tutorTutorErrors.el-tutor-devolvio-una-respuesta');
  },
  get unknown() {
    return m('tutorTutorErrors.no-se-pudo-enviar-la');
  },
} as const;

export type TutorErrorCode = keyof typeof TUTOR_FAILURE_MESSAGES;
export interface TutorFailure {
  readonly code: TutorErrorCode;
  readonly message: string;
  readonly retryable: boolean;
  readonly retryAfterSec?: number;
}

/** Adapters supply a category, never an upstream exception/body that might contain secrets. */
export class TutorError extends Error {
  constructor(
    readonly code: TutorErrorCode,
    readonly retryAfterSec?: number,
  ) {
    super(TUTOR_FAILURE_MESSAGES[code]);
    this.name = 'TutorError';
  }
}

export function describeTutorFailure(error: unknown): TutorFailure {
  const failure = error instanceof TutorError ? error : new TutorError('unknown');
  return {
    code: failure.code,
    message: failure.message,
    retryable: ['timeout', 'unavailable', 'result-uncertain', 'rate-limited'].includes(
      failure.code,
    ),
    ...(failure.retryAfterSec === undefined ? {} : { retryAfterSec: failure.retryAfterSec }),
  };
}
