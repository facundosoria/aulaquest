import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';

import {
  compensationStillPending,
  describeAttemptLifecycle,
  describeCleanup,
  describeCompensation,
  describePairingFailure,
  describeSessionStatus,
  describeTechnicalAbort,
  describeWorkspaceStartFailure,
} from './assessment-pairing-messages';
import { AssessmentPairingError } from './assessment-pairing.service';

const i18n = spanishI18n();

it.each([
  ['unsupported-language', 'equipo docente'],
  ['workspace-not-configured', 'administración del curso'],
])('maps the backend %s problem slug', (slug, contact) => {
  const view = describePairingFailure(i18n, failure(slug, 503));
  expect(view.canRequestCode).toBe(false);
  expect(view.message).toContain(contact);
});

const failure = (slug: string, status: number, retryAfter?: string): AssessmentPairingError =>
  new AssessmentPairingError(status, 'backend text', {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: undefined,
    detail: 'backend text',
    retryAfter,
  });

describe('describePairingFailure', () => {
  it.each([
    ['access-denied', 403],
    ['attempt-not-active', 409],
    ['environment-not-eligible', 409],
  ])('does not offer another code for %s', (slug, status) => {
    const view = describePairingFailure(i18n, failure(slug, status));
    expect(view.canRequestCode).toBe(false);
    expect(view.message).not.toContain('backend text');
  });

  it('SWF-004: explains that an ineligible project must be regenerated', () => {
    expect(
      describePairingFailure(i18n, failure('environment-not-eligible', 409)).message,
    ).toContain('regenerarlo');
  });

  it('tells how long to wait on a rate limit', () => {
    expect(describePairingFailure(i18n, failure('rate-limited', 429, '120'))).toEqual({
      message: 'Pediste demasiados códigos seguidos. Esperá 2 minutos y pedí otro.',
      canRequestCode: true,
      retryAfterSeconds: 120,
    });
    expect(describePairingFailure(i18n, failure('rate-limited', 429, '1')).message).toContain(
      '1 segundo',
    );
    expect(
      describePairingFailure(i18n, failure('rate-limited', 429)).retryAfterSeconds,
    ).toBeUndefined();
  });

  it.each(['assessment-disabled', 'assessment-not-configured', 'pairing-code-conflict'])(
    'lets the student try again on %s',
    slug => {
      expect(describePairingFailure(i18n, failure(slug, 503)).canRequestCode).toBe(true);
    },
  );

  it('falls back to a generic text for anything else', () => {
    expect(describePairingFailure(i18n, new Error('network')).canRequestCode).toBe(true);
    expect(describePairingFailure(i18n, failure('unknown-type', 500)).message).toContain(
      'conexión',
    );
  });
});

describe('describeSessionStatus (SWF-005)', () => {
  it('shows a linked and connected app', () => {
    expect(describeSessionStatus(i18n, { session: 'ACTIVE', connection: 'ONLINE' })).toEqual({
      label: 'App conectada',
      tone: 'success',
      closed: false,
    });
  });

  it('shows offline without alarm and says the deadline keeps running', () => {
    const view = describeSessionStatus(i18n, { session: 'ACTIVE', connection: 'OFFLINE' });
    expect(view.tone).toBe('gold');
    expect(view.label).toContain('el plazo corre');
  });

  it.each([null, undefined])(
    'never shows an active session as connected when the connection is %s',
    connection => {
      const view = describeSessionStatus(i18n, { session: 'ACTIVE', connection });
      expect(view.tone).toBe('neutral');
      expect(view.label).not.toContain('conectada');
      expect(view.label).toBe('App vinculada');
    },
  );

  it('marks a closed attempt, by submit or by deadline', () => {
    expect(
      describeSessionStatus(i18n, { session: 'ENDED', closedAt: 'x', closeReason: 'SUBMIT' }),
    ).toMatchObject({ closed: true, label: 'Intento entregado' });
    expect(
      describeSessionStatus(i18n, { session: 'ENDED', closedAt: 'x', closeReason: 'EXPIRED' })
        .label,
    ).toContain('venció el plazo');
  });

  it('an open attempt answered with null fields, as the backend sends them, is not closed', () => {
    expect(
      describeSessionStatus(i18n, {
        session: 'NONE',
        connection: null,
        lastSignalAt: null,
        deadline: '2026-10-08T04:36:57Z',
        closedAt: null,
        closeReason: null,
        acceptingPendingActivityUntil: null,
      }),
    ).toEqual({
      label: 'App sin vincular',
      tone: 'gold',
      closed: false,
    });
  });

  it.each(['NONE', 'REVOKED', 'ENDED', 'EXPIRED'] as const)(
    'invites to pair again for a %s session',
    session => {
      expect(describeSessionStatus(i18n, { session }).closed).toBe(false);
    },
  );
  it.each([
    ['PRACTICAL_LANGUAGE_UNSUPPORTED', 'equipo docente'],
    ['PRACTICAL_WORKSPACE_NOT_CONFIGURED', 'administración del curso'],
  ])('maps %s to translated recovery copy', (code, contact) => {
    const error = new AssessmentPairingError(503, 'raw backend message', {
      code,
      type: undefined,
      title: undefined,
      detail: undefined,
      retryAfter: undefined,
    });
    const view = describePairingFailure(i18n, error);
    expect(view.canRequestCode).toBe(false);
    expect(view.message).toContain(contact);
    expect(view.message).not.toContain('raw backend');
  });
});

describe('describeAttemptLifecycle (activation contract revision 1)', () => {
  it('keeps the previous screen for a peer or attempt without the activation fields', () => {
    expect(describeAttemptLifecycle(i18n, { session: 'NONE' })).toMatchObject({
      phase: 'legacy',
      note: null,
      timerStarted: false,
      activationRequired: false,
      aborted: false,
    });
    expect(
      describeAttemptLifecycle(i18n, {
        session: 'NONE',
        activationSupported: true,
        activationRequired: true,
        activationState: 'NOT_REQUIRED',
      }),
    ).toMatchObject({ phase: 'legacy', note: null });
  });

  it('says the timer is not running while the repository is being prepared', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'NONE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'PENDING',
      workspaceStatus: 'PROVISIONING',
    });

    expect(view.phase).toBe('preparing');
    expect(view.timerStarted).toBe(false);
    expect(view.note).toContain('todavía no empezó');
    expect(view.note).toContain('cronómetro académico no está corriendo');
  });

  it('waits for the app once the repository is READY, without starting the timer', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'NONE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'PENDING',
      workspaceStatus: 'READY',
      workspaceReadyAt: '2026-11-02T12:00:00Z',
    });

    expect(view.phase).toBe('waitingDesktop');
    expect(view.timerStarted).toBe(false);
    expect(view.note).toContain('repositorio está listo');
    expect(view.note).toContain('cuando la app de evaluación se conecte');
  });

  it('confirms the start once the app is connected but the server has not activated', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'ACTIVE',
      connection: 'ONLINE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'PENDING',
      workspaceStatus: 'READY',
    });

    expect(view.phase).toBe('activating');
    expect(view.timerStarted).toBe(false);
    expect(view.note).toContain('confirmando el inicio');
  });

  it('declares the timer started only with ACTIVE and an applied activation instant', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'ACTIVE',
      connection: 'ONLINE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'ACTIVE',
      activatedAt: '2026-11-02T12:00:00Z',
      deadline: '2026-11-02T13:00:00Z',
    });

    expect(view.phase).toBe('active');
    expect(view.timerStarted).toBe(true);
    expect(view.note).toContain('cronómetro académico está corriendo');
  });

  it('does not claim the timer is running once the attempt closed', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'ENDED',
      closedAt: '2026-11-02T13:00:00Z',
      closeReason: 'SUBMIT',
      activationSupported: true,
      activationRequired: true,
      activationState: 'ACTIVE',
      activatedAt: '2026-11-02T12:00:00Z',
    });

    expect(view.phase).toBe('legacy');
    expect(view.note).toBeNull();
  });

  it('does not claim the timer started on ACTIVE without the applied instant', () => {
    const view = describeAttemptLifecycle(i18n, {
      session: 'NONE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'ACTIVE',
      activatedAt: null,
    });

    expect(view.phase).toBe('activating');
    expect(view.timerStarted).toBe(false);
  });

  it('explains a technical abort with its reason and the cleanup outcome', () => {
    const pending = describeAttemptLifecycle(i18n, {
      session: 'NONE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'ABORTED',
      technicalAbortReason: 'PREPARATION_TIMEOUT',
      cleanupState: 'PENDING',
    });

    expect(pending.phase).toBe('aborted');
    expect(pending.aborted).toBe(true);
    expect(pending.timerStarted).toBe(false);
    expect(pending.cleanupPending).toBe(true);
    expect(pending.abortReason).toContain('2 minutos');
    expect(pending.cleanup).toContain('pendiente de confirmación');

    const preserved = describeAttemptLifecycle(i18n, {
      session: 'NONE',
      activationSupported: true,
      activationRequired: true,
      activationState: 'ABORTED',
      technicalAbortReason: 'PROVIDER_TERMINAL_FAILURE',
      cleanupState: 'PRESERVED',
    });
    expect(preserved.cleanupPending).toBe(false);
    expect(preserved.cleanup).toContain('Conservamos el repositorio');
  });
});

describe('technical abort copy', () => {
  it.each([
    ['PREPARATION_TIMEOUT', '2 minutos'],
    ['PROVIDER_TERMINAL_FAILURE', 'proveedor de Git'],
    ['ABSOLUTE_DEADLINE_BEFORE_ACTIVATION', 'fecha límite'],
    ['ACTIVATION_REFUSED', 'no pudo empezar'],
    ['ACTIVATION_IDENTITY_MISMATCH', 'no coincide con tu sesión'],
    ['DESKTOP_WAIT_LIFETIME_EXPIRED', 'tiempo máximo de espera'],
  ])('explains %s', (reason, text) => {
    expect(describeTechnicalAbort(i18n, reason)).toContain(text);
  });

  it('never shows an unknown reason as sent', () => {
    const text = describeTechnicalAbort(i18n, 'NEW_BACKEND_REASON');
    expect(text).toContain('problema técnico');
    expect(text).not.toContain('NEW_BACKEND_REASON');
  });
});

describe('describeWorkspaceStartFailure', () => {
  it('explains that the challenge is not ready to start yet', () => {
    expect(describeWorkspaceStartFailure(i18n, 'PRACTICAL_BUG_FIX_BASELINE_NOT_READY')).toBe(
      'El desafío todavía no está listo para empezar: el docente tiene que terminar de prepararlo. Probá de nuevo en unos minutos.',
    );
  });

  it('asks the student to link the GitHub account', () => {
    expect(describeWorkspaceStartFailure(i18n, 'PRACTICAL_STUDENT_GIT_NOT_CONFIGURED')).toContain(
      'vincular tu cuenta de GitHub',
    );
  });

  it.each([undefined, null, '', 'NEW_BACKEND_START_CODE'])(
    'explains nothing for an absent or unknown code (%s)',
    code => {
      expect(describeWorkspaceStartFailure(i18n, code)).toBeNull();
    },
  );
});

describe('repository cleanup copy', () => {
  it('says nothing when no repository was created', () => {
    expect(describeCleanup(i18n, 'NOT_REQUIRED')).toBeNull();
    expect(describeCleanup(i18n, null)).toBeNull();
  });

  it('distinguishes pending, confirmed and preserved cleanup', () => {
    expect(describeCleanup(i18n, 'PENDING')).toContain('pendiente de confirmación');
    expect(describeCleanup(i18n, 'CONFIRMED')).toContain('se confirmó');
    expect(describeCleanup(i18n, 'PRESERVED')).toContain('por seguridad');
  });

  it('uses the cleanup reason Practical reports', () => {
    expect(describeCleanup(i18n, 'PENDING', 'CLEANUP_RETRY_PENDING')).toContain('sigue pendiente');
    expect(describeCleanup(i18n, 'PRESERVED', 'REPOSITORY_HAS_STUDENT_WORK')).toContain(
      'contiene trabajo',
    );
    expect(describeCleanup(i18n, 'PRESERVED', 'OWNERSHIP_UNPROVEN')).toContain(
      'no pudimos comprobar',
    );
  });
});

describe('technical compensation copy (Motor truth)', () => {
  it.each([
    ['COMPENSATION_NOT_REQUIRED', 'No hubo recursos reservados'],
    ['COMPENSATION_PENDING', 'pendiente de confirmación'],
    ['COMPENSATION_CONFIRMED', 'quedó confirmada'],
    ['COMPENSATION_REJECTED', 'Queda pendiente de revisión técnica'],
  ])('explains %s', (phase, text) => {
    expect(describeCompensation(i18n, phase)).toContain(text);
  });

  it('says nothing for an unknown or missing phase, so it never invents a refund', () => {
    expect(describeCompensation(i18n, null)).toBeNull();
    expect(describeCompensation(i18n, undefined)).toBeNull();
    expect(describeCompensation(i18n, 'SOMETHING_NEW')).toBeNull();
  });

  it('keeps reading only while the phase is unknown or pending', () => {
    expect(compensationStillPending(null)).toBe(true);
    expect(compensationStillPending(undefined)).toBe(true);
    expect(compensationStillPending('COMPENSATION_PENDING')).toBe(true);
    expect(compensationStillPending('COMPENSATION_CONFIRMED')).toBe(false);
    expect(compensationStillPending('COMPENSATION_REJECTED')).toBe(false);
    expect(compensationStillPending('COMPENSATION_NOT_REQUIRED')).toBe(false);
  });
});
