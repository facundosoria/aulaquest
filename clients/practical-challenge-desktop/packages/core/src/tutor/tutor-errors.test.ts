import { describe, expect, it } from 'vitest';

import {
  TUTOR_FAILURE_MESSAGES,
  TutorError,
  describeTutorFailure,
  type TutorErrorCode,
} from './tutor-errors';

describe('tutor-errors', () => {
  describe('TUTOR_FAILURE_MESSAGES', () => {
    it('has all 12 codes', () => {
      expect(Object.keys(TUTOR_FAILURE_MESSAGES)).toHaveLength(12);
    });

    it('has invalid-selection', () => {
      expect(TUTOR_FAILURE_MESSAGES['invalid-selection']).toBe(
        'La selección de material no es válida. Revísala y vuelve a enviar tu pregunta.',
      );
    });

    it('has invalid-message', () => {
      expect(TUTOR_FAILURE_MESSAGES['invalid-message']).toBe(
        'Escribe una pregunta de hasta 2000 caracteres.',
      );
    });

    it('has offline', () => {
      expect(TUTOR_FAILURE_MESSAGES.offline).toBe(
        'Vuelve a conectarte antes de consultar al tutor.',
      );
    });

    it('has session-ended', () => {
      expect(TUTOR_FAILURE_MESSAGES['session-ended']).toBe(
        'Hace falta una sesión de evaluación activa.',
      );
    });

    it('has rate-limited', () => {
      expect(TUTOR_FAILURE_MESSAGES['rate-limited']).toBe(
        'Llegaste al límite de consultas al tutor. Prueba de nuevo cuando se habilite.',
      );
    });

    it('has timeout', () => {
      expect(TUTOR_FAILURE_MESSAGES.timeout).toBe(
        'El tutor no respondió a tiempo. Puedes repetir esta pregunta.',
      );
    });

    it('has unavailable', () => {
      expect(TUTOR_FAILURE_MESSAGES.unavailable).toBe(
        'El tutor no está disponible por el momento.',
      );
    });

    it('has denied', () => {
      expect(TUTOR_FAILURE_MESSAGES.denied).toBe('El tutor no está disponible para este intento.');
    });

    it('has disabled', () => {
      expect(TUTOR_FAILURE_MESSAGES.disabled).toBe('Este desafío no tiene tutor habilitado.');
    });

    it('has invalid-response', () => {
      expect(TUTOR_FAILURE_MESSAGES['invalid-response']).toBe(
        'El tutor devolvió una respuesta inválida.',
      );
    });

    it('has unknown', () => {
      expect(TUTOR_FAILURE_MESSAGES.unknown).toBe('No se pudo enviar la pregunta.');
    });

    it('has result-uncertain', () => {
      expect(TUTOR_FAILURE_MESSAGES['result-uncertain']).toBe(
        'No estamos seguros de que el tutor haya respondido. Repite la misma pregunta antes de enviar otra.',
      );
    });
  });

  describe('TutorError', () => {
    it('sets code and message from TUTOR_FAILURE_MESSAGES', () => {
      const error = new TutorError('invalid-message');
      expect(error.code).toBe('invalid-message');
      expect(error.message).toBe('Escribe una pregunta de hasta 2000 caracteres.');
      expect(error.name).toBe('TutorError');
    });

    it('sets code for offline', () => {
      const error = new TutorError('offline');
      expect(error.code).toBe('offline');
      expect(error.message).toBe('Vuelve a conectarte antes de consultar al tutor.');
    });

    it('sets code for session-ended', () => {
      const error = new TutorError('session-ended');
      expect(error.code).toBe('session-ended');
    });

    it('sets code for rate-limited', () => {
      const error = new TutorError('rate-limited');
      expect(error.code).toBe('rate-limited');
    });

    it('sets code for timeout', () => {
      const error = new TutorError('timeout');
      expect(error.code).toBe('timeout');
    });

    it('sets code for unavailable', () => {
      const error = new TutorError('unavailable');
      expect(error.code).toBe('unavailable');
    });

    it('sets code for denied', () => {
      const error = new TutorError('denied');
      expect(error.code).toBe('denied');
    });

    it('sets code for disabled', () => {
      const error = new TutorError('disabled');
      expect(error.code).toBe('disabled');
      expect(error.message).toBe('Este desafío no tiene tutor habilitado.');
    });

    it('sets code for invalid-response', () => {
      const error = new TutorError('invalid-response');
      expect(error.code).toBe('invalid-response');
    });

    it('sets code for unknown', () => {
      const error = new TutorError('unknown');
      expect(error.code).toBe('unknown');
    });

    it('retryAfterSec is optional', () => {
      const error = new TutorError('rate-limited', 60);
      expect(error.retryAfterSec).toBe(60);
    });

    it('retryAfterSec defaults to undefined', () => {
      const error = new TutorError('unavailable');
      expect(error.retryAfterSec).toBeUndefined();
    });
  });

  describe('describeTutorFailure', () => {
    it('returns correct code', () => {
      const error = new TutorError('timeout');
      const failure = describeTutorFailure(error);
      expect(failure.code).toBe('timeout');
    });

    it('returns correct message', () => {
      const error = new TutorError('offline');
      const failure = describeTutorFailure(error);
      expect(failure.message).toBe('Vuelve a conectarte antes de consultar al tutor.');
    });

    it('marks timeout as retryable', () => {
      const error = new TutorError('timeout');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(true);
    });

    it('marks unavailable as retryable', () => {
      const error = new TutorError('unavailable');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(true);
    });

    it('marks rate-limited as retryable', () => {
      const error = new TutorError('rate-limited');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(true);
    });

    it('marks invalid-message as not retryable', () => {
      const error = new TutorError('invalid-message');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('marks offline as not retryable', () => {
      const error = new TutorError('offline');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('marks session-ended as not retryable', () => {
      const error = new TutorError('session-ended');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('marks denied as not retryable', () => {
      const error = new TutorError('denied');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('marks disabled as not retryable', () => {
      const error = new TutorError('disabled');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
      expect(failure.code).toBe('disabled');
      expect(failure.message).toBe('Este desafío no tiene tutor habilitado.');
    });

    it('marks invalid-response as not retryable', () => {
      const error = new TutorError('invalid-response');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('marks unknown as not retryable', () => {
      const error = new TutorError('unknown');
      const failure = describeTutorFailure(error);
      expect(failure.retryable).toBe(false);
    });

    it('includes retryAfterSec when present', () => {
      const error = new TutorError('rate-limited', 30);
      const failure = describeTutorFailure(error);
      expect(failure.retryAfterSec).toBe(30);
    });

    it('omits retryAfterSec when absent', () => {
      const error = new TutorError('timeout');
      const failure = describeTutorFailure(error);
      expect(failure.retryAfterSec).toBeUndefined();
    });

    it('handles non-TutorError input', () => {
      const failure = describeTutorFailure(new Error('generic'));
      expect(failure.code).toBe('unknown');
      expect(failure.retryable).toBe(false);
    });

    it('handles null input', () => {
      const failure = describeTutorFailure(null);
      expect(failure.code).toBe('unknown');
    });

    it('handles undefined input', () => {
      const failure = describeTutorFailure(undefined);
      expect(failure.code).toBe('unknown');
    });
  });

  describe('TutorErrorCode', () => {
    it('accepts all 11 codes', () => {
      const codes: TutorErrorCode[] = [
        'invalid-message',
        'offline',
        'session-ended',
        'rate-limited',
        'timeout',
        'result-uncertain',
        'unavailable',
        'denied',
        'disabled',
        'invalid-response',
        'unknown',
      ];
      expect(codes).toHaveLength(11);
    });
  });
});
