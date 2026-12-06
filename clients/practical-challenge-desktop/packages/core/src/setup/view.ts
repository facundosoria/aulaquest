import type { HostOs } from '../ports/host-system';
import { GIB, dockerPermissionRemediation } from '../requirements';
import type { SetupDiskFacts } from './disk-facts';
import {
  SETUP_STEP_IDS,
  type SetupDetail,
  type SetupFailureClass,
  type SetupState,
  type SetupActivationView,
  type SetupStepId,
  type SetupStepStatus,
  type SetupView,
} from './types';
import { m } from '../messages/index';

/**
 * The student-facing sentence of each failure class (design section 8). Written here, per class:
 * the text of Docker, a provisioner or the server never reaches the screen (DSK-020).
 */
const FAILURE_MESSAGES: Readonly<Record<Exclude<SetupFailureClass, 'DOCKER_PERMISSION'>, string>> =
  {
    get CHECK_CONNECTION() {
      return m('setupView.no-pudimos-preparar-el-entorno');
    },
    get RETRY_LATER() {
      return m('setupView.la-plataforma-esta-ocupada-o');
    },
    get START_DOCKER() {
      return m('setupView.docker-dejo-de-responder-inicia');
    },
    get FREE_DISK() {
      return m('setupView.no-hay-suficiente-espacio-libre');
    },
    get SESSION_ENDED() {
      return m('setupView.tu-sesion-termino-abri-la');
    },
    get ATTEMPT_CLOSED() {
      return m('setupView.este-intento-ya-no-esta');
    },
    get CHALLENGE_CONFIG() {
      return m('setupView.el-entorno-de-este-desafio');
    },
    get ENVIRONMENT_BROKEN() {
      return m('setupView.no-se-pudo-armar-el');
    },
    get WORKSPACE_CONFLICT() {
      return m('setupView.tu-espacio-de-trabajo-tiene');
    },
    get WORKSPACE_PROVISIONING() {
      return m('setupView.tu-repositorio-todavia-se-esta');
    },
    get WORKSPACE_FAILED() {
      return m('setupView.no-pudimos-preparar-tu-repositorio');
    },
  };

/**
 * The engine did not give the network isolation the app needs (`network-isolation`, a
 * `NetworkIsolationError`): the student has to change or update the engine, so "Reinstall the app" would
 * send them the wrong way (DSK-028). The list is the supported one (see `engine-compat.ts`).
 */
export const UNSUPPORTED_ENGINE_MESSAGE = (): string => m('setupView.el-motor-de-contenedores-de');

/** Reasons with their own sentence, whatever the class they belong to (worded on each lookup). */
const REASON_MESSAGES: Readonly<Record<string, () => string>> = {
  'network-isolation': UNSUPPORTED_ENGINE_MESSAGE,
};

/**
 * The short code of a failure for the student to quote to support: `step/reason`. The reasons are our
 * own vocabulary (never Docker's or a server's words); anything that is not a plain slug is dropped.
 */
function supportCode(step: string, reason: string): string {
  return /^[a-z0-9-]{1,40}$/.test(reason) ? `${step}/${reason}` : step;
}

/**
 * `DOCKER_PERMISSION` reuses the remediation of the requirement checks for the host system (DSK-031):
 * the student gets the same group fix whether access was refused before or during the setup.
 *
 * `FREE_DISK` uses the measured amounts when the step could provide them (how much is needed, how
 * much there is and on which disk); otherwise it keeps the generic sentence. Both explain that
 * deleting images inside Docker Desktop does not give the space back to the system disk until its
 * virtual disk is compacted, which the app never does.
 */
export function describeSetupFailure(
  failureClass: SetupFailureClass,
  os?: HostOs,
  disk?: SetupDiskFacts,
): string {
  if (failureClass === 'DOCKER_PERMISSION') return dockerPermissionRemediation(os);
  if (failureClass === 'FREE_DISK') return freeDiskMessage(disk);
  return FAILURE_MESSAGES[failureClass];
}

function freeDiskMessage(disk?: SetupDiskFacts): string {
  if (
    disk?.requiredBytes !== undefined &&
    disk.freeBytes !== undefined &&
    disk.path !== undefined
  ) {
    return m('setupView.no-hay-suficiente-espacio-libre-en', {
      requiredGb: (disk.requiredBytes / GIB).toFixed(1),
      freeGb: (disk.freeBytes / GIB).toFixed(1),
      path: disk.path,
    });
  }
  return m('setupView.no-hay-suficiente-espacio-libre');
}

/** What the view is a function of. The orchestrator keeps these and calls `toSetupView` on every change. */
export interface SetupViewInput {
  readonly cancelling?: boolean;
  readonly state: SetupState;
  readonly statuses: Readonly<Record<SetupStepId, SetupStepStatus>>;
  readonly detail?: SetupDetail;
  readonly retrying?: { readonly step: SetupStepId; readonly attempt: number; readonly of: number };
  readonly preparing?: SetupView['preparing'];
  readonly notices: readonly string[];
  /** The pairing is `active` right now. */
  readonly sessionActive: boolean;
  /** The last requirement checks passed. */
  readonly checksPassed: boolean;
  /** The host system, for the remediation of a refused Docker daemon (DSK-031). */
  readonly os?: HostOs;
  /** Server activation truth, once the setup has observed it. */
  readonly activation?: SetupActivationView;
}

export function toSetupView(input: SetupViewInput): SetupView {
  const { state } = input;
  const running =
    state.kind !== 'IDLE' &&
    state.kind !== 'READY' &&
    state.kind !== 'FAILED' &&
    state.kind !== 'CANCELLED';
  const stopped = state.kind === 'FAILED' || state.kind === 'CANCELLED';
  const notices = [...new Set(input.notices)];
  return {
    ...(input.cancelling === true ? { cancelling: true } : {}),
    state:
      state.kind === 'IDLE'
        ? 'idle'
        : running
          ? 'running'
          : state.kind === 'READY'
            ? 'ready'
            : state.kind === 'FAILED'
              ? 'failed'
              : 'cancelled',
    steps: SETUP_STEP_IDS.map((id) => ({ id, status: input.statuses[id] })),
    ...(running && input.detail !== undefined ? { detail: input.detail } : {}),
    ...(running && input.retrying !== undefined ? { retrying: input.retrying } : {}),
    ...(running && input.preparing !== undefined ? { preparing: input.preparing } : {}),
    ...(state.kind === 'FAILED'
      ? {
          failure: {
            step: state.failure.step,
            class: state.failure.failureClass,
            message:
              state.failure.step === 'images' && state.failure.reason === 'pull-timeout'
                ? m('setupView.la-descarga-de-las-imagenes')
                : (REASON_MESSAGES[state.failure.reason]?.() ??
                  describeSetupFailure(state.failure.failureClass, input.os, state.failure.disk)),
            code: supportCode(state.failure.step, state.failure.reason),
            retryable: state.failure.retryable,
            ...(state.failure.retryAfterSec === undefined
              ? {}
              : { retryAfterSec: state.failure.retryAfterSec }),
          },
        }
      : {}),
    ...(state.kind === 'CANCELLED' ? { cancelCause: state.cause } : {}),
    ...(notices.length === 0 ? {} : { notice: notices.join(' ') }),
    ...(input.activation === undefined ? {} : { activation: input.activation }),
    canCancel: input.cancelling !== true && running && state.kind !== 'REPORTING',
    canRetry: input.cancelling !== true && stopped && input.sessionActive && input.checksPassed,
  };
}
