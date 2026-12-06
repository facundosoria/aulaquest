import { afterEach, describe, expect, it } from 'vitest';
import { setMessageLocale, type MessageLocale } from '../messages';
import { GIB, dockerPermissionRemediation } from '../requirements';
import {
  UNSUPPORTED_ENGINE_MESSAGE,
  describeSetupFailure,
  toSetupView,
  type SetupViewInput,
} from './view';
import { SETUP_STEP_IDS, type SetupFailureClass, type SetupStepStatus } from './types';

afterEach(() => {
  setMessageLocale('es');
});

const statuses = (overrides: Partial<Record<(typeof SETUP_STEP_IDS)[number], SetupStepStatus>>) =>
  Object.fromEntries(SETUP_STEP_IDS.map((id) => [id, overrides[id] ?? 'pending'])) as Record<
    (typeof SETUP_STEP_IDS)[number],
    SetupStepStatus
  >;

const base = (overrides: Partial<SetupViewInput>): SetupViewInput => ({
  state: { kind: 'IDLE' },
  statuses: statuses({}),
  notices: [],
  sessionActive: true,
  checksPassed: true,
  ...overrides,
});

describe('describeSetupFailure', () => {
  const classes: readonly SetupFailureClass[] = [
    'CHECK_CONNECTION',
    'RETRY_LATER',
    'SESSION_ENDED',
    'ATTEMPT_CLOSED',
    'ENVIRONMENT_BROKEN',
    'WORKSPACE_CONFLICT',
    'FREE_DISK',
    'START_DOCKER',
    'DOCKER_PERMISSION',
    'CHALLENGE_CONFIG',
    'WORKSPACE_PROVISIONING',
    'WORKSPACE_FAILED',
  ];

  it.each(classes)(
    'has a student message for %s without URLs, paths or digests',
    (failureClass) => {
      const message = describeSetupFailure(failureClass);
      expect(message.length).toBeGreaterThan(20);
      expect(message).not.toMatch(/https?:|\/|sha256|\\/);
    },
  );

  it('tells apart the actions the matrix names', () => {
    expect(describeSetupFailure('FREE_DISK')).toMatch(/espacio libre en disco/i);
    expect(describeSetupFailure('START_DOCKER')).toMatch(/iniciá docker/i);
    expect(describeSetupFailure('CHECK_CONNECTION')).toMatch(/conexión/i);
    expect(describeSetupFailure('CHALLENGE_CONFIG')).toMatch(/docente/i);
    expect(describeSetupFailure('WORKSPACE_CONFLICT')).toMatch(/no se borró nada/i);
    expect(describeSetupFailure('SESSION_ENDED')).toMatch(/web/i);
    expect(describeSetupFailure('WORKSPACE_PROVISIONING')).toMatch(/todavía se está preparando/i);
    expect(describeSetupFailure('WORKSPACE_FAILED')).toBe(
      'No pudimos preparar tu repositorio. Volvé a la web y empezá de nuevo.',
    );
  });

  it.each(['es', 'en', 'pt'] satisfies readonly MessageLocale[])(
    'words an actionable FREE_DISK message with the measured amounts (%s)',
    (locale) => {
      setMessageLocale(locale);
      const message = describeSetupFailure('FREE_DISK', undefined, {
        requiredBytes: 6 * GIB,
        freeBytes: 3 * GIB,
        path: 'C:',
      });
      expect(message).toContain('6.0 GB');
      expect(message).toContain('3.0 GB');
      expect(message).toContain('C:');
      expect(message).toContain('Docker Desktop');
      // The student never reads Docker's own output, only our sentence.
      expect(message).not.toMatch(/no space left on device|error response from daemon/i);
    },
  );

  it.each(['es', 'en', 'pt'] satisfies readonly MessageLocale[])(
    'keeps the Docker Desktop caveat even without measurements (%s)',
    (locale) => {
      setMessageLocale(locale);
      const message = describeSetupFailure('FREE_DISK');
      expect(message).toContain('Docker Desktop');
      expect(message).not.toMatch(/no space left on device|error response from daemon/i);
    },
  );
});

describe('toSetupView', () => {
  it.each(['linux', 'windows', 'macos', undefined] as const)(
    'explains a Docker permission lost midway with the %s remediation of the checks (DSK-031)',
    (os) => {
      const view = toSetupView(
        base({
          ...(os === undefined ? {} : { os }),
          state: {
            kind: 'FAILED',
            failure: {
              step: 'workspace',
              reason: 'docker-permission',
              failureClass: 'DOCKER_PERMISSION',
              retryable: false,
            },
          },
        }),
      );
      expect(view.failure).toMatchObject({
        class: 'DOCKER_PERMISSION',
        message: dockerPermissionRemediation(os),
        code: 'workspace/docker-permission',
        retryable: false,
      });
    },
  );

  it('tells Linux and Windows users their own group fix (DSK-031)', () => {
    expect(describeSetupFailure('DOCKER_PERMISSION', 'linux')).toMatch(/grupo docker/);
    expect(describeSetupFailure('DOCKER_PERMISSION', 'windows')).toMatch(
      /grupo local docker-users/,
    );
    expect(describeSetupFailure('DOCKER_PERMISSION', 'windows')).not.toMatch(/sudo/);
  });

  it('explains an image timeout without blaming the connection', () => {
    const view = toSetupView(
      base({
        state: {
          kind: 'FAILED',
          failure: {
            step: 'images',
            reason: 'pull-timeout',
            failureClass: 'RETRY_LATER',
            retryable: true,
          },
        },
      }),
    );
    expect(view.failure?.message).toBe(
      'La descarga de las imágenes está tardando demasiado. Probá de nuevo.',
    );
  });

  it('names an unsupported container engine and the supported ones, not "Reinstall the app" (DSK-028)', () => {
    const view = toSetupView(
      base({
        state: {
          kind: 'FAILED',
          failure: {
            step: 'editor',
            reason: 'network-isolation',
            failureClass: 'ENVIRONMENT_BROKEN',
            retryable: false,
          },
        },
      }),
    );
    const message = view.failure?.message ?? '';
    expect(message).toBe(UNSUPPORTED_ENGINE_MESSAGE());
    expect(message).toMatch(/motor de contenedores/i);
    expect(message).toMatch(/no es compatible/i);
    expect(message).toMatch(/Docker Desktop/);
    expect(message).toMatch(/Docker Engine/);
    expect(message).not.toMatch(/reinstall/i);
    // The support code still carries the technical reason.
    expect(view.failure?.code).toBe('editor/network-isolation');
    expect(message).not.toMatch(/https?:|\/|sha256|\\/);
  });

  it('words the unsupported engine in the language of the moment the view is built', () => {
    const input = base({
      state: {
        kind: 'FAILED',
        failure: {
          step: 'editor',
          reason: 'network-isolation',
          failureClass: 'ENVIRONMENT_BROKEN',
          retryable: false,
        },
      },
    });
    const spanish = toSetupView(input).failure?.message;
    setMessageLocale('en');
    const english = toSetupView(input).failure?.message;
    expect(english).toBe(UNSUPPORTED_ENGINE_MESSAGE());
    expect(english).not.toBe(spanish);
  });

  it('keeps the generic message for other broken-environment reasons', () => {
    const view = toSetupView(
      base({
        state: {
          kind: 'FAILED',
          failure: {
            step: 'editor',
            reason: 'digest-mismatch',
            failureClass: 'ENVIRONMENT_BROKEN',
            retryable: false,
          },
        },
      }),
    );
    expect(view.failure?.message).toBe(describeSetupFailure('ENVIRONMENT_BROKEN'));
  });

  it('maps an idle sequence: nothing to cancel, nothing to retry', () => {
    const view = toSetupView(base({}));
    expect(view).toMatchObject({ state: 'idle', canCancel: false, canRetry: false });
    expect(view.steps.map((s) => s.id)).toEqual([...SETUP_STEP_IDS]);
    expect(view.steps.every((s) => s.status === 'pending')).toBe(true);
  });

  it('maps a running step: cancel is allowed, except while reporting', () => {
    expect(toSetupView(base({ state: { kind: 'PULLING_IMAGES' } }))).toMatchObject({
      state: 'running',
      canCancel: true,
      canRetry: false,
    });
    expect(toSetupView(base({ state: { kind: 'REPORTING' } })).canCancel).toBe(false);
  });

  it('maps ready', () => {
    expect(toSetupView(base({ state: { kind: 'READY' } }))).toMatchObject({
      state: 'ready',
      canCancel: false,
      canRetry: false,
    });
  });

  it('maps a failure with a class message and offers Retry only for an active session with passed checks', () => {
    const state = {
      kind: 'FAILED',
      failure: {
        step: 'images',
        reason: 'disk-full',
        failureClass: 'FREE_DISK',
        retryable: true,
        retryAfterSec: 30,
      },
    } as const;
    const view = toSetupView(base({ state }));
    expect(view.failure).toEqual({
      step: 'images',
      class: 'FREE_DISK',
      message: describeSetupFailure('FREE_DISK'),
      code: 'images/disk-full',
      retryable: true,
      retryAfterSec: 30,
    });
    // The reason reaches the screen only as a short support code `step/reason`, never as free text.
    expect(view.failure?.message).not.toContain('disk-full');
    expect(view.canRetry).toBe(true);
    expect(toSetupView(base({ state, sessionActive: false })).canRetry).toBe(false);
    expect(toSetupView(base({ state, checksPassed: false })).canRetry).toBe(false);
  });

  it('uses the measured amounts in the FREE_DISK sentence', () => {
    const disk = { requiredBytes: 6 * GIB, freeBytes: 3 * GIB, path: 'C:' };
    const state = {
      kind: 'FAILED',
      failure: {
        step: 'images',
        reason: 'disk-full',
        failureClass: 'FREE_DISK',
        retryable: false,
        disk,
      },
    } as const;
    const view = toSetupView(base({ state }));
    expect(view.failure?.message).toBe(describeSetupFailure('FREE_DISK', undefined, disk));
    expect(view.failure?.message).toContain('6.0 GB');
    expect(view.failure?.message).toContain('3.0 GB');
    expect(view.failure?.message).toContain('C:');
  });

  it('maps a cancellation with its cause', () => {
    const view = toSetupView(base({ state: { kind: 'CANCELLED', cause: 'user' } }));
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'user', canRetry: true });
  });

  it('joins the notices once each, in order, and omits the field when there are none', () => {
    expect(toSetupView(base({})).notice).toBeUndefined();
    const view = toSetupView(base({ notices: ['one.', 'two.', 'one.'] }));
    expect(view.notice).toBe('one. two.');
  });

  it('carries the progress detail and the in-step retry marker', () => {
    const view = toSetupView(
      base({
        state: { kind: 'PROVISIONING_REPOSITORY' },
        detail: { kind: 'repository', phase: 'transferring', percent: 40 },
        retrying: { step: 'repository', attempt: 2, of: 3 },
      }),
    );
    expect(view.detail).toEqual({ kind: 'repository', phase: 'transferring', percent: 40 });
    expect(view.retrying).toEqual({ step: 'repository', attempt: 2, of: 3 });
  });

  it('carries the repository preparation marker only while running', () => {
    const preparing = { step: 'repository', attempt: 3, elapsedSec: 7, budgetSec: 90 } as const;
    expect(
      toSetupView(base({ state: { kind: 'PROVISIONING_REPOSITORY' }, preparing })).preparing,
    ).toEqual(preparing);
    expect(toSetupView(base({ state: { kind: 'READY' }, preparing })).preparing).toBeUndefined();
    expect(
      toSetupView(base({ state: { kind: 'PROVISIONING_REPOSITORY' } })).preparing,
    ).toBeUndefined();
  });
});
