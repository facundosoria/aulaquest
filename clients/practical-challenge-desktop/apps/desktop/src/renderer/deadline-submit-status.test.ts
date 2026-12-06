import { afterEach, describe, expect, it } from 'vitest';
import type { DeadlineSubmissionView } from '../shared/ipc';
import {
  deadlineAnnouncement,
  deadlineLockNotice,
  describeDeadlineSubmission,
  isDeadlineLocked,
  isDeadlineSealing,
} from './deadline-submit-status';
import { DEFAULT_LOCALE, setLocale } from './i18n';

afterEach(() => {
  setLocale(DEFAULT_LOCALE);
});

const view = (phase: DeadlineSubmissionView['phase']): DeadlineSubmissionView => ({
  phase,
  locked: phase !== 'idle' && phase !== 'armed',
});

describe('the automatic submission at the deadline', () => {
  it('says nothing while there is no deadline or the timer is only armed', () => {
    expect(describeDeadlineSubmission(undefined)).toBeUndefined();
    expect(describeDeadlineSubmission(view('idle'))).toBeUndefined();
    expect(describeDeadlineSubmission(view('armed'))).toBeUndefined();
  });

  it.each(['sealing', 'uploading', 'waiting'] as const)(
    'announces the exact lock sentence while %s',
    (phase) => {
      const screen = describeDeadlineSubmission(view(phase));
      expect(screen).toMatchObject({
        tone: 'info',
        title: 'Se acabó el tiempo. Estamos guardando y enviando tus cambios.',
        live: 'status',
        busy: true,
        confirmed: false,
      });
      expect(screen?.detail).not.toBe('');
    },
  );

  it('only a verified receipt counts as delivered, with the commit the server reported', () => {
    const screen = describeDeadlineSubmission({
      phase: 'verified',
      locked: true,
      delivery: 'snapshot',
      submittedSha: 'abcdef1234567890',
    });
    expect(screen).toMatchObject({ tone: 'ok', confirmed: true, busy: false });
    expect(screen?.detail).toBe('Recibimos tu entrega (commit abcdef1).');
  });

  it('reports a fallback delivery as an earlier tip, never as the sealed snapshot', () => {
    const screen = describeDeadlineSubmission({
      phase: 'verified',
      locked: true,
      delivery: 'fallback',
    });
    expect(screen?.detail).toContain('con el último avance que había llegado al servidor');
    expect(screen?.detail).toContain('El último guardado no llegó.');
  });

  it('reports a missing server commit without making claims about local files', () => {
    expect(
      describeDeadlineSubmission({ phase: 'verified', locked: true, delivery: 'no-commit' })
        ?.detail,
    ).toBe(
      'El servidor cerró tu intento sin registrar un commit. Esto no indica si hay archivos guardados en tu equipo.',
    );
  });

  it('does not invent the delivery when the receipt does not say how it was frozen', () => {
    expect(describeDeadlineSubmission({ phase: 'verified', locked: true })?.detail).toBe(
      'El servidor confirmó la entrega, pero no informó qué se guardó.',
    );
    expect(
      describeDeadlineSubmission({
        phase: 'verified',
        locked: true,
        submittedSha: 'abcdef1234567890',
      })?.detail,
    ).toBe('Recibimos tu entrega (commit abcdef1).');
  });

  it('a failure keeps local work and is never worded as a success', () => {
    const screen = describeDeadlineSubmission(view('failed'));
    expect(screen).toMatchObject({ tone: 'bad', live: 'alert', confirmed: false });
    expect(screen?.title).toBe('No pudimos confirmar el envío automático');
    expect(screen?.detail).toContain('Los archivos de tu carpeta de trabajo no se eliminaron.');
    expect(JSON.stringify(screen)).not.toContain('Recibimos tu entrega');
  });

  it('locks editing from the deadline on and protects the upload only while sealing', () => {
    expect(isDeadlineLocked(undefined)).toBe(false);
    expect(isDeadlineLocked(view('armed'))).toBe(false);
    expect(isDeadlineLocked(view('sealing'))).toBe(true);
    expect(isDeadlineLocked(view('failed'))).toBe(true);
    expect(isDeadlineSealing(view('waiting'))).toBe(true);
    expect(isDeadlineSealing(view('sealing'))).toBe(true);
    expect(isDeadlineSealing(view('failed'))).toBe(false);
    expect(isDeadlineSealing(view('verified'))).toBe(false);
  });

  it('words the announcement in the language the student chose', () => {
    setLocale('en');
    expect(deadlineLockNotice()).toBe('Time is up. We are saving and sending your changes.');
    expect(deadlineAnnouncement(view('sealing'))).toBe(
      'Time is up. We are saving and sending your changes. We are saving what was in your working folder when the time ended.',
    );
    expect(deadlineAnnouncement(undefined)).toBe('');
  });
});
