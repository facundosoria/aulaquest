import { afterEach, describe, expect, it } from 'vitest';
import {
  SETUP_STEP_IDS,
  describeSetupFailure,
  type SetupFailureClass,
  type SetupStepStatus,
  type SetupView,
} from '@tpi/core';
import { deadlineTileValue, describeSetup, setupAnnouncement } from './setup-status';
import { setLocale } from './i18n';

afterEach(() => {
  setLocale('es');
});

const steps = (
  overrides: Partial<Record<(typeof SETUP_STEP_IDS)[number], SetupStepStatus>> = {},
): SetupView['steps'] => SETUP_STEP_IDS.map((id) => ({ id, status: overrides[id] ?? 'pending' }));

const view = (overrides: Partial<SetupView>): SetupView => ({
  state: 'idle',
  steps: steps(),
  canCancel: false,
  canRetry: false,
  ...overrides,
});

const failed = (failureClass: SetupFailureClass, canRetry = true): SetupView =>
  view({
    state: 'failed',
    steps: steps({ validate: 'done', images: 'failed' }),
    failure: {
      step: 'images',
      class: failureClass,
      message: describeSetupFailure(failureClass),
      code: 'images/disk-full',
      retryable: false,
    },
    canRetry,
  });

describe('describeSetup', () => {
  it.each([
    ['es', 'Consultá a tu docente'],
    ['en', 'Ask your teacher'],
    ['pt', 'Consulte seu professor'],
  ] as const)('explains an unsupported Mac stack in %s', (locale, guidance) => {
    setLocale(locale);
    const unsupported = failed('CHALLENGE_CONFIG', false);
    if (unsupported.failure === undefined) throw new Error('the fixture needs a failure');
    const screen = describeSetup(
      {
        ...unsupported,
        failure: { ...unsupported.failure, code: 'images/vm-preview-unsupported' },
      },
      true,
    );
    expect(screen.failure?.text).toContain(guidance);
    expect(screen.failure?.text).toContain('Windows');
    expect(screen.failure?.text).toContain('Linux');
    expect(screen.failure?.title).toContain('Mac');
  });

  it('shows pending cancellation without actions even when the final state is already cancelled', () => {
    const screen = describeSetup(
      view({ state: 'cancelled', cancelling: true, canRetry: true }),
      true,
    );
    expect(screen.title).toBe('Deteniendo la preparación…');
    expect(screen.detail).toContain('Tus archivos se conservan');
    expect(screen.actions).toEqual({ retry: false, cancel: false, openWeb: false });
    expect(screen.showIde).toBe(false);
  });
  it('lists the six steps with the labels of the design', () => {
    const screen = describeSetup(view({}), true);
    expect(screen.steps.map((s) => s.label)).toEqual([
      'Revisamos el desafío',
      'Descargamos el entorno',
      'Preparamos tu espacio de trabajo',
      'Preparamos el repositorio',
      'Iniciamos el editor',
      'Registramos el entorno',
    ]);
  });

  it('offers to prepare the environment only with an active session', () => {
    expect(describeSetup(view({}), true).actions.retry).toBe(true);
    const waiting = describeSetup(view({}), false);
    expect(waiting.actions.retry).toBe(false);
    expect(waiting.title).toBe('Preparar tu entorno');
  });

  it('shows a busy panel with Cancel while running, and the detail of the active step', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ validate: 'done', images: 'active' }),
        detail: { kind: 'images', done: 1, total: 3 },
        canCancel: true,
      }),
      true,
    );
    expect(screen.tone).toBe('busy');
    expect(screen.actions).toEqual({ retry: false, cancel: true, openWeb: false });
    expect(screen.steps.find((s) => s.id === 'images')?.detail).toBe('imagen 1 de 3');
    expect(screen.steps.find((s) => s.id === 'validate')?.detail).toBeUndefined();
  });

  it('says which image is downloading, why it is needed and that it happens once (C5)', () => {
    const detailOf = (current: 'ide' | 'egress-proxy' | 'toolchain', done: number): string =>
      describeSetup(
        view({
          state: 'running',
          steps: steps({ validate: 'done', images: 'active' }),
          detail: { kind: 'images', done, total: 5, current },
          canCancel: true,
        }),
        true,
      ).steps.find((s) => s.id === 'images')?.detail ?? '';
    const ide = detailOf('ide', 0);
    expect(ide).toMatch(/^Descargando la imagen 1 de 5: el editor/);
    expect(ide).toMatch(/solo la primera vez/);
    expect(detailOf('egress-proxy', 2)).toMatch(/^Descargando la imagen 3 de 5: el filtro de red/);
    expect(detailOf('toolchain', 3)).toMatch(
      /^Descargando la imagen 4 de 5: las herramientas que compilan/,
    );
  });

  it('says it is checking the images while the platform images are still being resolved', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ validate: 'done', images: 'active' }),
        detail: { kind: 'images', done: 0, total: 0 },
        canCancel: true,
      }),
      true,
    );
    const text = screen.steps.find((s) => s.id === 'images')?.detail;
    expect(text).toMatch(/Buscando las imágenes de la plataforma/);
    expect(text).not.toMatch(/0 of 0/);
  });

  it('says it is trying again when a step is being retried automatically', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ validate: 'done', repository: 'active' }),
        retrying: { step: 'repository', attempt: 2, of: 3 },
        canCancel: true,
      }),
      true,
    );
    expect(screen.steps.find((s) => s.id === 'repository')?.detail).toBe(
      'Algo salió mal, reintentando (2 de 3)…',
    );
  });

  it('says the repository is being prepared, with the attempt and the time, not raw text', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ validate: 'done', repository: 'active' }),
        preparing: { step: 'repository', attempt: 3, elapsedSec: 7, budgetSec: 90 },
        canCancel: true,
      }),
      true,
    );
    expect(screen.steps.find((s) => s.id === 'repository')?.detail).toBe(
      'Preparando tu repositorio... (intento 3, 7 s de 90 s como máximo)',
    );
  });

  it('describes the editor phases, including the long first image build', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ editor: 'active' }),
        detail: { kind: 'editor', phase: 'image' },
        canCancel: true,
      }),
      true,
    );
    expect(screen.steps.find((s) => s.id === 'editor')?.detail).toMatch(/varios minutos/);
  });

  it('hands the screen to the IDE panel when ready', () => {
    const screen = describeSetup(
      view({
        state: 'ready',
        steps: steps({
          validate: 'done',
          images: 'skipped',
          workspace: 'skipped',
          repository: 'skipped',
          editor: 'done',
          report: 'skipped',
        }),
      }),
      true,
    );
    expect(screen.showIde).toBe(true);
    expect(screen.tone).toBe('ok');
    expect(screen.actions).toEqual({ retry: false, cancel: false, openWeb: false });
  });

  it('shows the readable message of a failure and offers Retry when it can help', () => {
    const screen = describeSetup(failed('FREE_DISK'), true);
    expect(screen.tone).toBe('fail');
    // The class gets a plain title; the core's own sentence and the code to quote to support follow.
    expect(screen.failure).toEqual({
      title: 'Falta espacio en disco',
      text: describeSetupFailure('FREE_DISK'),
      code: 'images/disk-full',
    });
    expect(screen.failure?.text).toContain('Docker Desktop');
    expect(screen.failure?.text).not.toMatch(/no space left on device/i);
    expect(screen.actions).toEqual({ retry: true, cancel: false, openWeb: false });
  });

  it.each(['CHALLENGE_CONFIG', 'WORKSPACE_CONFLICT', 'DOCKER_PERMISSION'] as const)(
    'offers nothing to retry for %s: someone else has to act',
    (failureClass) => {
      expect(describeSetup(failed(failureClass), true).actions).toEqual({
        retry: false,
        cancel: false,
        openWeb: false,
      });
    },
  );

  it('offers Retry next to the web for ATTEMPT_CLOSED only while the session stands', () => {
    expect(describeSetup(failed('ATTEMPT_CLOSED'), true).actions).toEqual({
      retry: true,
      cancel: false,
      openWeb: true,
    });
    expect(describeSetup(failed('ATTEMPT_CLOSED', false), true).actions).toEqual({
      retry: false,
      cancel: false,
      openWeb: true,
    });
  });

  it.each(['SESSION_ENDED', 'WORKSPACE_FAILED'] as const)(
    'points to the web for %s',
    (failureClass) => {
      expect(describeSetup(failed(failureClass), true).actions).toEqual({
        retry: false,
        cancel: false,
        openWeb: true,
      });
    },
  );

  it('offers Retry when the repository did not become ready in time, with its own title and text', () => {
    const screen = describeSetup(failed('WORKSPACE_PROVISIONING'), true);
    expect(screen.failure).toMatchObject({
      title: 'Tu repositorio todavía no está listo',
      text: describeSetupFailure('WORKSPACE_PROVISIONING'),
    });
    expect(screen.actions).toEqual({ retry: true, cancel: false, openWeb: false });
  });

  it('tells the student to start again from the web when the repository could not be prepared', () => {
    const screen = describeSetup(failed('WORKSPACE_FAILED'), true);
    expect(screen.failure).toMatchObject({
      title: 'No pudimos preparar tu repositorio',
      text: 'No pudimos preparar tu repositorio. Volvé a la web y empezá de nuevo.',
    });
  });

  it('does not offer Retry when the main process says it would be refused', () => {
    expect(describeSetup(failed('RETRY_LATER', false), true).actions.retry).toBe(false);
  });

  it.each([
    ['user', 'Cancelaste la preparación. Tus archivos se conservan.', false],
    ['session-ended', 'Tu sesión terminó, así que la preparación se detuvo.', true],
    ['app-quit', 'La preparación se detuvo al cerrar la app. Tus archivos se conservan.', false],
  ] as const)('explains a cancellation by %s', (cause, text, web) => {
    const screen = describeSetup(
      view({ state: 'cancelled', cancelCause: cause, canRetry: cause !== 'session-ended' }),
      true,
    );
    expect(screen.detail).toBe(text);
    expect(screen.actions.openWeb).toBe(web);
    expect(screen.actions.retry).toBe(cause !== 'session-ended');
  });

  it('carries the notice of the setup', () => {
    expect(describeSetup(view({ notice: 'Development build.' }), true).notice).toBe(
      'Development build.',
    );
    expect(describeSetup(view({}), true).notice).toBe('');
  });

  describe('setupAnnouncement (the live region)', () => {
    const running = (extra: Partial<SetupView>): SetupView =>
      view({ state: 'running', steps: steps({ repository: 'active' }), ...extra });
    const preparing = (elapsedSec: number): SetupView =>
      running({ preparing: { step: 'repository', attempt: 1, elapsedSec, budgetSec: 90 } });

    it('announces once when the repository starts waiting for the backend', () => {
      expect(setupAnnouncement(running({}), preparing(0))).toBe(
        'Preparando tu repositorio. Puede tardar unos segundos, no cierres la app.',
      );
      expect(setupAnnouncement(undefined, preparing(0))).toContain('Preparando tu repositorio');
    });

    it('stays silent on the ticks that only change the elapsed seconds', () => {
      expect(setupAnnouncement(preparing(1), preparing(2))).toBeUndefined();
    });

    it('announces each new automatic retry, and only once per attempt', () => {
      const retry = (attempt: number): SetupView =>
        running({ retrying: { step: 'repository', attempt, of: 3 } });
      expect(setupAnnouncement(running({}), retry(2))).toBe(
        'Algo salió mal, reintentando (2 de 3)…',
      );
      expect(setupAnnouncement(retry(2), retry(2))).toBeUndefined();
      expect(setupAnnouncement(retry(2), retry(3))).toContain('3 de 3');
    });

    it('leaves a failure to its own role="alert" banner', () => {
      expect(setupAnnouncement(preparing(40), failed('WORKSPACE_FAILED'))).toBeUndefined();
    });
  });
});

describe('activation wait and technical abort (revision 1)', () => {
  it('says it is confirming the start after the repository is ready, before cloning', () => {
    const screen = describeSetup(
      view({
        state: 'running',
        steps: steps({ validate: 'done', images: 'done', workspace: 'done', repository: 'active' }),
        detail: { kind: 'activation', phase: 'waiting-desktop' },
        activation: { state: 'PENDING', phase: 'waiting-desktop' },
        canCancel: true,
      }),
      true,
    );
    expect(screen.steps.find((s) => s.id === 'repository')?.detail).toBe(
      'El repositorio está listo. Estamos confirmando el inicio del intento…',
    );
  });

  it('announces the change to waiting for the desktop once, not on every tick', () => {
    const waiting = view({
      state: 'running',
      steps: steps({ repository: 'active' }),
      activation: { state: 'PENDING', phase: 'waiting-desktop' },
    });
    expect(setupAnnouncement(view({ state: 'running' }), waiting)).toBe(
      'El repositorio está listo. Confirmando el inicio del intento.',
    );
    expect(setupAnnouncement(waiting, waiting)).toBeUndefined();
  });

  it('shows a technical abort truthfully and never promises a refund', () => {
    const screen = describeSetup(
      view({
        state: 'failed',
        steps: steps({ validate: 'done', images: 'done', workspace: 'done', repository: 'failed' }),
        failure: {
          step: 'repository',
          class: 'ATTEMPT_CLOSED',
          message: 'El intento ya no está activo.',
          code: 'repository/preparation-timeout',
          retryable: false,
        },
        activation: {
          state: 'ABORTED',
          technicalAbortReason: 'PREPARATION_TIMEOUT',
          cleanupState: 'PENDING',
        },
        canRetry: false,
      }),
      true,
    );
    expect(screen.failure?.title).toBe('La preparación se detuvo por un problema técnico');
    expect(screen.failure?.text).toContain('No se inició el reloj académico');
    expect(screen.failure?.compensation).toContain('no puede confirmarla');
    expect(screen.actions).toEqual({ retry: false, cancel: false, openWeb: true });
  });

  it('formats the authoritative deadline only when there is one', () => {
    expect(deadlineTileValue(undefined)).toBeUndefined();
    expect(deadlineTileValue('not-an-instant')).toBeUndefined();
    expect(deadlineTileValue('2026-11-02T13:31:00Z')).toEqual(expect.any(String));
  });
});
