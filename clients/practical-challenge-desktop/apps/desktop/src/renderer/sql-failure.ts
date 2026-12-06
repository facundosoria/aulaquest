/**
 * Qué le decimos al alumno cuando falla una llamada SQL a Practical. Ninguna falla toca el editor ni los
 * commits: el texto sigue ahí. Solo el 409 cierra el intento; el 429 y el 503 dicen cuánto esperar.
 */
import { t } from './i18n';

export interface SqlFailure {
  readonly status: number;
  readonly retryAfterSeconds?: number | undefined;
}

export interface SqlFailureNotice {
  readonly message: string;
  /** El intento ya no acepta cambios (entregado o vencido). */
  readonly closesAttempt: boolean;
  /** Segundos que conviene esperar antes de otra prueba, si el servidor los dijo. */
  readonly waitSeconds?: number;
}

const wait = (seconds: number | undefined): string =>
  seconds === undefined ? '' : t('sql.failure.wait', { seconds });

export function describeSqlFailure(failure: SqlFailure): SqlFailureNotice {
  const seconds = failure.retryAfterSeconds;
  const withWait = seconds === undefined ? {} : { waitSeconds: seconds };
  switch (failure.status) {
    case 429:
      return {
        message: t('sql.failure.tooMany', { wait: wait(seconds) }),
        closesAttempt: false,
        ...withWait,
      };
    case 503:
      return {
        message: t('sql.failure.capacity', { wait: wait(seconds) }),
        closesAttempt: false,
        ...withWait,
      };
    case 409:
      return {
        message: t('sql.failure.closed'),
        closesAttempt: true,
      };
    case 401:
    case 403:
      return {
        message: t('sql.failure.unauthorized'),
        closesAttempt: false,
      };
    case 422:
      return {
        message: t('sql.failure.disabled'),
        closesAttempt: false,
      };
    case 0:
      return {
        message: t('sql.failure.offline'),
        closesAttempt: false,
      };
    default:
      return {
        message: t('sql.failure.generic'),
        closesAttempt: false,
      };
  }
}
