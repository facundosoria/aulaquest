import type { SubmitOutcome } from '@tpi/core';
import { afterEach, describe, expect, it } from 'vitest';
import { setLocale } from './i18n';
import {
  beginSubmit,
  completeSubmit,
  describeSubmit,
  enterSession,
  initialSubmitPanel,
  submitStateOf,
  type SubmitPanel,
} from './submit-status';

const SHA = '0123456789abcdef0123456789abcdef01234567';

const submitted = (
  overrides: Partial<Extract<SubmitOutcome, { kind: 'submitted' }>['submission']> = {},
) =>
  ({
    kind: 'submitted',
    submission: {
      attemptId: '1001',
      submittedSha: SHA,
      mode: 'MANUAL',
      frozenAt: new Date(2026, 9, 23, 13, 25).toISOString(),
      alreadyFrozen: false,
      dispatchStatus: 'PARTIAL_PENDING',
      ...overrides,
    },
  }) satisfies SubmitOutcome;

describe('describeSubmit', () => {
  it('offers Submit while the session is active and says WHAT is delivered: the working directory as it is now', () => {
    const screen = describeSubmit({ kind: 'idle' }, true);
    expect(screen).toMatchObject({
      visible: true,
      tone: 'neutral',
      title: 'Entregar tu trabajo',
      actions: { start: true, confirm: false, cancel: false },
      startLabel: 'Entregar mi trabajo',
    });
    expect(screen.detail).toBe(
      'Al entregar, guardamos automáticamente todos tus cambios en un commit y los subimos. Se entrega lo que hay ahora en tu carpeta de trabajo.',
    );
  });

  it('hides the panel without an active session unless it already shows a result', () => {
    expect(describeSubmit({ kind: 'idle' }, false).visible).toBe(false);
    expect(describeSubmit({ kind: 'confirming' }, false).visible).toBe(false);
    expect(describeSubmit(submitStateOf(submitted()), false).visible).toBe(true);
  });

  it('confirms the automatic commit, says it cannot be changed and no longer asks the student to commit', () => {
    const screen = describeSubmit({ kind: 'confirming' }, true);
    expect(screen).toMatchObject({
      title: 'Vas a entregar tu trabajo actual',
      actions: { start: false, confirm: true, cancel: true },
      confirmLabel: 'Sí, entregar mi trabajo',
      cancelLabel: 'Cancelar y revisar',
    });
    expect(screen.detail).toContain('Después ya no se podrá cambiar tu trabajo.');
    expect(screen.detail).not.toContain('git push');
    expect(screen.detail).toContain('guardamos automáticamente todos tus cambios en un commit');
    expect(screen.detail).toContain('rama main');
    expect(screen.detail).toContain('lo que hay ahora en tu carpeta de trabajo');
    expect(screen).not.toHaveProperty('unpushed');
  });

  it('no student-facing copy tells the student to commit by hand or says changes are dropped', () => {
    const states = [
      describeSubmit({ kind: 'idle' }, true),
      describeSubmit({ kind: 'confirming' }, true),
      describeSubmit({ kind: 'submitting' }, true),
    ];
    for (const screen of states) {
      expect(`${screen.title} ${screen.detail}`).not.toMatch(
        /git add|git commit|no se incluyen|no se entrega|sin guardar/,
      );
    }
  });

  it('disables everything and shows the busy tone while the request is in flight', () => {
    expect(describeSubmit({ kind: 'submitting' }, true)).toMatchObject({
      tone: 'busy',
      title: 'Entregando tu trabajo…',
      actions: { start: false, confirm: false, cancel: false },
    });
  });

  it('says which commit was delivered and that nothing done afterwards changes it', () => {
    const screen = describeSubmit(submitStateOf(submitted()), true, true);
    expect(screen).toMatchObject({
      tone: 'ok',
      title: '¡Entrega confirmada!',
      actions: { start: false, confirm: false, cancel: false },
    });
    expect(screen.title).toBe('¡Entrega confirmada!');
    expect(screen.delivered?.title).toBe('Recibimos tu entrega el 23/10 a las 13:25.');
    expect(screen.delivered?.text).toBe(
      'Comprobante: 0123456. El editor pasó a modo solo lectura.',
    );
    expect(screen.delivered?.title).not.toContain(SHA);
  });

  it('treats an already frozen attempt as a success that shows the existing freeze', () => {
    const screen = describeSubmit(
      submitStateOf(submitted({ alreadyFrozen: true, dispatchStatus: undefined })),
      true,
      true,
    );
    expect(screen).toMatchObject({ tone: 'ok', title: '¡Entrega confirmada!' });
    expect(screen.delivered?.text).toContain('Comprobante: 0123456.');
  });

  it('copes with a freeze that carries no sha', () => {
    const screen = describeSubmit(
      submitStateOf(
        submitted({ submittedSha: undefined, frozenAt: undefined }),
        new Date(2026, 9, 23, 13, 25),
      ),
      true,
      true,
    );
    expect(screen.tone).toBe('ok');
    expect(screen.delivered?.title).toBe('Recibimos tu entrega el 23/10 a las 13:25.');
    expect(screen.delivered?.text).toBe('El editor pasó a modo solo lectura.');
  });

  it('preserves develop delivered copy for the container runtime', () => {
    const screen = describeSubmit(submitStateOf(submitted()), true);
    expect(screen.delivered?.title).toBe('Entregamos tu trabajo (commit 0123456)');
    expect(screen.delivered?.text).toContain('Lo que hagas desde ahora no lo cambia.');

    {
      const screen = describeSubmit(submitStateOf(submitted({ submittedSha: undefined })), true);
      expect(screen.delivered?.title).toBe('Entregamos tu trabajo');
    }
  });

  it('uses the already frozen container title', () => {
    const screen = describeSubmit(
      submitStateOf(submitted({ alreadyFrozen: true, dispatchStatus: undefined })),
      true,
    );
    expect(screen.title).toBe('Tu intento ya estaba entregado');
  });

  it('warns, without asking to submit again, when the hand-over to correction failed', () => {
    const screen = describeSubmit(
      submitStateOf(submitted({ dispatchStatus: 'DISPATCH_FAILED' })),
      true,
      true,
    );
    expect(screen.tone).toBe('warn');
    expect(screen.title).toBe('¡Entrega confirmada!');
    expect(screen.detail).toMatch(/No hace falta que entregues de nuevo/);
    expect(screen.detail).toMatch(/quedó entregado/);
    expect(screen.detail).toMatch(/envío a la corrección no se completó/);
    expect(screen.actions.start).toBe(false);
  });

  it('shows the failure message and lets the student try again', () => {
    const screen = describeSubmit(
      submitStateOf({
        kind: 'failed',
        reason: 'unavailable',
        message: 'Text the main process wrote earlier.',
      }),
      true,
    );
    expect(screen).toMatchObject({
      tone: 'fail',
      title: 'No se entregó el intento',
      detail:
        'El servidor no pudo recibir tu entrega por ahora. No se entregó nada; probá de nuevo.',
      actions: { start: true, confirm: false, cancel: false },
      startLabel: 'Probar de nuevo',
    });
  });

  it('does not claim the submission failed when the answer was not understood', () => {
    const screen = describeSubmit(
      submitStateOf({
        kind: 'failed',
        reason: 'unexpected-answer',
        message: 'Check the web page.',
      }),
      true,
    );
    expect(screen.title).toBe('Conviene revisar tu entrega');
    expect(screen.tone).toBe('warn');
  });

  it('does not claim the submission failed when it could not be confirmed, and allows trying again', () => {
    const screen = describeSubmit(
      submitStateOf({ kind: 'failed', reason: 'unconfirmed', message: 'Could not confirm.' }),
      true,
    );
    expect(screen.title).toBe('Conviene revisar tu entrega');
    expect(screen.tone).toBe('warn');
    expect(screen.actions.start).toBe(true);
    expect(screen.startLabel).toBe('Probar de nuevo');
  });

  it('does not offer to try again when the session is over', () => {
    const screen = describeSubmit(
      submitStateOf({ kind: 'failed', reason: 'session-ended', message: 'Your session is over.' }),
      false,
    );
    expect(screen.visible).toBe(true);
    expect(screen.actions.start).toBe(false);
  });
});

describe('submit panel across sessions', () => {
  const sessionA = 'session-a';
  const sessionB = 'session-b';

  it('starts idle and takes the first session without a reset of anything real', () => {
    expect(enterSession(initialSubmitPanel, sessionA)).toEqual({
      state: { kind: 'idle' },
      sessionId: sessionA,
    });
  });

  it('keeps the panel while the same session renders again', () => {
    const confirming: SubmitPanel = { state: { kind: 'confirming' }, sessionId: sessionA };

    expect(enterSession(confirming, sessionA)).toBe(confirming);
  });

  it('applies the answer of the session that asked for it', () => {
    const { panel, origin } = beginSubmit({ state: { kind: 'confirming' }, sessionId: sessionA });
    const done = submitStateOf(submitted());

    expect(panel.state).toEqual({ kind: 'submitting' });
    expect(completeSubmit(panel, origin, done)).toEqual({ state: done, sessionId: sessionA });
  });

  it('ignores a late success of attempt A once session B is paired, and B starts ready', () => {
    // Submit A -> logout -> pair B -> A's response arrives.
    const started = beginSubmit({ state: { kind: 'confirming' }, sessionId: sessionA });
    const inB = enterSession(started.panel, sessionB);

    expect(inB.state).toEqual({ kind: 'idle' });
    const afterLateAnswer = completeSubmit(inB, started.origin, submitStateOf(submitted()));

    expect(afterLateAnswer).toBe(inB);
    expect(describeSubmit(afterLateAnswer.state, true).actions.start).toBe(true);
    expect(describeSubmit(afterLateAnswer.state, true).title).not.toMatch(/entregado/i);
  });

  it('ignores a late failure of attempt A as well', () => {
    const started = beginSubmit({ state: { kind: 'confirming' }, sessionId: sessionA });
    const inB = enterSession(started.panel, sessionB);
    const lateFailure: SubmitOutcome = {
      kind: 'failed',
      reason: 'unconfirmed',
      message: 'The app could not confirm whether your submission went through.',
    };

    expect(completeSubmit(inB, started.origin, submitStateOf(lateFailure))).toBe(inB);
  });

  it('does not carry a pending submit over to the next session', () => {
    const started = beginSubmit({ state: { kind: 'confirming' }, sessionId: sessionA });

    expect(enterSession(started.panel, sessionB)).toEqual({
      state: { kind: 'idle' },
      sessionId: sessionB,
    });
  });

  it('lets session B submit while the request of A is still pending', () => {
    const a = beginSubmit({ state: { kind: 'confirming' }, sessionId: sessionA });
    const inB = enterSession(a.panel, sessionB);
    const b = beginSubmit({ state: { kind: 'confirming' }, sessionId: inB.sessionId });
    const afterA = completeSubmit(b.panel, a.origin, submitStateOf(submitted()));

    expect(afterA.state).toEqual({ kind: 'submitting' });
    expect(completeSubmit(afterA, b.origin, submitStateOf(submitted())).state.kind).toBe('done');
  });
});

describe('submit failure language', () => {
  afterEach(() => {
    setLocale('es');
  });

  it('words a failure in the language chosen after it happened, not in the one it came in', () => {
    const state = submitStateOf({
      kind: 'failed',
      reason: 'telemetry-unavailable',
      message: 'La app no pudo enviar al servidor la evidencia de tu evaluación.',
    });
    setLocale('en');
    const screen = describeSubmit(state, true);
    expect(screen.title).toBe('The attempt was not submitted');
    expect(screen.detail).toBe(
      'The app could not send the evidence of your assessment to the server. Your work was not submitted; reconnect and try again.',
    );
  });
});

describe('a submit made from another screen (the SQL exercise)', () => {
  it('shows the delivered attempt in the panel of the same session without a local submit', () => {
    const panel = enterSession(initialSubmitPanel, 'session-1');
    const outcome = {
      kind: 'submitted',
      submission: { alreadyFrozen: false, submittedSha: '9f3a1c2d4e', mode: 'MANUAL' },
    } as unknown as SubmitOutcome;
    const done = completeSubmit(panel, panel.sessionId, submitStateOf(outcome));
    expect(done.state).toMatchObject({ kind: 'done', commit: '9f3a1c2' });
  });
});

describe('late delivery notice', () => {
  afterEach(() => {
    setLocale('es');
  });

  it('a late submit shows the late notice', () => {
    const state = submitStateOf(submitted({ late: true }));
    expect(state).toMatchObject({ kind: 'done', late: true });
    expect(describeSubmit(state, false).detail).toContain('Esta entrega se registra como tardía.');
    expect(describeSubmit(state, true).detail).toContain('Esta entrega se registra como tardía.');
  });

  it('an on-time submit shows no late notice', () => {
    const state = submitStateOf(submitted());
    expect(state).toMatchObject({ kind: 'done', late: false });
    expect(describeSubmit(state, false).detail).not.toContain('tardía');
  });

  it('words the late notice in the current language', () => {
    setLocale('en');
    expect(describeSubmit(submitStateOf(submitted({ late: true })), false).detail).toContain(
      'This delivery is recorded as late.',
    );
  });
});
