import type { ImageRole, SetupDetail, SetupFailureClass, SetupStepId, SetupView } from '@tpi/core';
import { getLocale, t, type MessageKey } from './i18n';
import type { StatusTone } from './ide-status';
import { setupProgress, type SetupProgress } from './setup-progress';

export interface SetupStepRow {
  readonly id: SetupStepId;
  readonly label: string;
  readonly status: SetupView['steps'][number]['status'];
  /** What is happening inside this step right now (progress, a retry), if anything. */
  readonly detail?: string;
}

export interface SetupFailureCopy {
  /** A short plain title for the kind of problem. */
  readonly title: string;
  /** The localized sentence for it. */
  readonly text: string;
  /** `step/reason`, to quote to support. */
  readonly code?: string;
  /** Compensation is Motor truth: the desktop only says it cannot be confirmed here. */
  readonly compensation?: string;
}

export interface SetupScreen {
  readonly tone: StatusTone;
  readonly title: string;
  readonly detail: string;
  readonly steps: readonly SetupStepRow[];
  readonly actions: {
    /** "Reintentar" / "Preparar el entorno". */
    readonly retry: boolean;
    readonly cancel: boolean;
    /** The session ended or the attempt closed: the way on is the web. */
    readonly openWeb: boolean;
  };
  /** The setup finished: the editor controls take over. */
  readonly showIde: boolean;
  /** Static notices (a development build, a kept workspace); empty when there is none. */
  readonly notice: string;
  /** Present while a step runs: the bar. */
  readonly progress?: SetupProgress;
  /** Present when the preparation failed. */
  readonly failure?: SetupFailureCopy;
}

const STEP_LABEL_KEYS: Readonly<Record<SetupStepId, MessageKey>> = {
  validate: 'prepare.step.validate',
  images: 'prepare.step.images',
  workspace: 'prepare.step.workspace',
  repository: 'prepare.step.repository',
  editor: 'prepare.step.editor',
  report: 'prepare.step.report',
};

const VM_UNSUPPORTED_KEYS: Readonly<Record<string, MessageKey>> = {
  'images/vm-sql-unsupported': 'prepare.vmUnsupported.sql',
  'images/vm-dotnet-unsupported': 'prepare.vmUnsupported.dotnet',
  'images/vm-toolchain-unsupported': 'prepare.vmUnsupported.toolchain',
  'images/vm-preview-unsupported': 'prepare.vmUnsupported.preview',
  'images/vm-service-unsupported': 'prepare.vmUnsupported.service',
  'images/vm-stack-empty': 'prepare.vmUnsupported.empty',
};

/** The label of a step in the checklist. */
export function stepLabel(id: SetupStepId): string {
  return t(STEP_LABEL_KEYS[id]);
}

const EDITOR_PHASE_KEYS: Readonly<Record<string, MessageKey>> = {
  image: 'prepare.detail.editorImage',
  workspace: 'prepare.detail.editorWorkspace',
  container: 'prepare.detail.editorContainer',
  waiting: 'prepare.detail.editorWaiting',
};

/**
 * Failure classes where a manual Retry cannot help: the student needs someone or something else
 * (`DOCKER_PERMISSION`: a group change that only takes effect after signing in again, DSK-031).
 * `ATTEMPT_CLOSED` is not one: a server abort revokes the session (no Retry then), and while the
 * session still stands a Retry reads the server status again instead of leaving a dead end.
 */
const NO_RETRY: ReadonlySet<SetupFailureClass> = new Set([
  'CHALLENGE_CONFIG',
  'WORKSPACE_CONFLICT',
  'DOCKER_PERMISSION',
  'SESSION_ENDED',
  'WORKSPACE_FAILED',
]);
const WEB_WAY_ON: ReadonlySet<SetupFailureClass> = new Set([
  'SESSION_ENDED',
  'ATTEMPT_CLOSED',
  'WORKSPACE_FAILED',
]);

function purposeOf(role: ImageRole): string {
  return t(`prepare.purpose.${role}` satisfies MessageKey);
}

function describeDetail(detail: SetupDetail): string {
  switch (detail.kind) {
    case 'images':
      if (detail.total === 0) return t('prepare.detail.imagesResolving');
      return detail.current === undefined
        ? t('prepare.detail.imageCount', { done: detail.done, total: detail.total })
        : t('prepare.detail.image', {
            n: detail.done + 1,
            total: detail.total,
            purpose: purposeOf(detail.current),
          });
    case 'repository':
      return detail.phase === 'transferring' && detail.percent !== undefined
        ? t('prepare.detail.repoTransfer', { percent: detail.percent })
        : t('prepare.detail.repoWorking');
    case 'editor': {
      const key = EDITOR_PHASE_KEYS[detail.phase];
      return key === undefined ? t('prepare.detail.working') : t(key);
    }
    case 'activation':
      return detail.phase === 'waiting-desktop'
        ? t('prepare.detail.waitingDesktop')
        : detail.phase === 'activating'
          ? t('prepare.detail.activating')
          : t('prepare.detail.repoWorking');
  }
}

function rowsOf(view: SetupView): SetupStepRow[] {
  const activeStep = view.steps.find((s) => s.status === 'active')?.id;
  return view.steps.map((step) => {
    let detail: string | undefined;
    if (step.id === activeStep) {
      if (view.preparing?.step === step.id) {
        detail = t('prepare.detail.workspacePreparing', {
          attempt: view.preparing.attempt,
          elapsed: view.preparing.elapsedSec,
          budget: view.preparing.budgetSec,
        });
      } else if (view.retrying?.step === step.id) {
        detail = t('prepare.detail.retrying', {
          attempt: view.retrying.attempt,
          of: view.retrying.of,
        });
      } else if (view.detail !== undefined) {
        detail = describeDetail(view.detail);
      }
    }
    return {
      id: step.id,
      label: stepLabel(step.id),
      status: step.status,
      ...(detail === undefined ? {} : { detail }),
    };
  });
}

function failureCopy(view: SetupView): SetupFailureCopy {
  const failure = view.failure;
  if (failure === undefined) {
    return { title: t('prepare.failed.title'), text: t('prepare.failed.generic') };
  }
  const aborted = view.activation?.state === 'ABORTED';
  const vmUnsupportedKey = VM_UNSUPPORTED_KEYS[failure.code];
  return {
    title: aborted
      ? t('prepare.aborted.title')
      : vmUnsupportedKey === undefined
        ? t(`prepare.class.${failure.class}` satisfies MessageKey)
        : t('prepare.vmUnsupported.title'),
    text: aborted
      ? t('prepare.aborted.text')
      : vmUnsupportedKey === undefined
        ? failure.message
        : t(vmUnsupportedKey),
    code: failure.code,
    ...(aborted ? { compensation: t('prepare.aborted.compensation') } : {}),
  };
}

/**
 * The sentence to say through the live region when the setup CHANGES in a way a screen reader user
 * would otherwise miss: the repository starting to wait for the backend, and each new retry. Never
 * every tick (the elapsed seconds change every second); `undefined` when there is nothing to say.
 * A failure is not here: its banner is already `role="alert"`.
 */
export function setupAnnouncement(
  previous: SetupView | undefined,
  next: SetupView,
): string | undefined {
  if (
    next.activation?.phase === 'waiting-desktop' &&
    previous?.activation?.phase !== 'waiting-desktop'
  ) {
    return t('prepare.announce.waitingDesktop');
  }
  if (next.activation?.phase === 'activating' && previous?.activation?.phase !== 'activating') {
    return t('prepare.announce.activating');
  }
  if (next.preparing !== undefined && previous?.preparing === undefined) {
    return t('prepare.announce.preparing');
  }
  if (next.retrying !== undefined && previous?.retrying?.attempt !== next.retrying.attempt) {
    return t('prepare.detail.retrying', { attempt: next.retrying.attempt, of: next.retrying.of });
  }
  return undefined;
}

const CANCEL_KEYS = {
  user: 'prepare.cancelled.user',
  'session-ended': 'prepare.cancelled.sessionEnded',
  'app-quit': 'prepare.cancelled.appQuit',
} as const satisfies Record<string, MessageKey>;

/**
 * Pure mapping from the setup the main process reports to what the screen shows (DSK-020). The text
 * of a failure is the sentence the core wrote per class: nothing of Docker, a provisioner or the
 * server reaches this function; the sentence is already in Spanish.
 *
 * `sessionActive` is whether the pairing is `active` right now: without it, there is nothing to
 * prepare and no button that could start anything.
 */
export function describeSetup(view: SetupView, sessionActive: boolean): SetupScreen {
  const steps = rowsOf(view);
  const notice = view.notice ?? '';
  const none = { retry: false, cancel: false, openWeb: false };

  if (view.cancelling === true) {
    return {
      tone: 'busy',
      title: t('prepare.cancelling.title'),
      detail: t('prepare.cancelling.lead'),
      steps,
      actions: none,
      showIde: false,
      notice,
    };
  }

  switch (view.state) {
    case 'idle':
      return {
        tone: 'neutral',
        title: t('prepare.idle.title'),
        detail: t('prepare.idle.lead'),
        steps,
        actions: { ...none, retry: sessionActive },
        showIde: false,
        notice,
      };
    case 'running': {
      const progress = setupProgress(view);
      return {
        tone: 'busy',
        title: t('prepare.title'),
        detail: t('prepare.lead'),
        steps,
        actions: { ...none, cancel: view.canCancel },
        showIde: false,
        notice,
        ...(progress === undefined ? {} : { progress }),
      };
    }
    case 'ready':
      return {
        tone: 'ok',
        title: t('resolve.title'),
        detail: t('resolve.lead'),
        steps,
        actions: none,
        showIde: true,
        notice,
      };
    case 'failed': {
      const failureClass = view.failure?.class;
      return {
        tone: 'fail',
        title: t('prepare.failed.title'),
        detail: t('prepare.failed.lead'),
        steps,
        actions: {
          retry: view.canRetry && (failureClass === undefined || !NO_RETRY.has(failureClass)),
          cancel: false,
          openWeb: failureClass !== undefined && WEB_WAY_ON.has(failureClass),
        },
        showIde: false,
        notice,
        failure: failureCopy(view),
      };
    }
    case 'cancelled': {
      const cause = view.cancelCause ?? 'user';
      return {
        tone: 'neutral',
        title: t('prepare.cancelled.title'),
        detail: t(CANCEL_KEYS[cause]),
        steps,
        actions: { ...none, retry: view.canRetry, openWeb: cause === 'session-ended' },
        showIde: false,
        notice,
      };
    }
  }
}

/** The authoritative academic deadline as a short local date-time, or `undefined` when there is none. */
export function deadlineTileValue(deadline: string | undefined): string | undefined {
  if (deadline === undefined) return undefined;
  const ms = Date.parse(deadline);
  if (Number.isNaN(ms)) return undefined;
  return new Intl.DateTimeFormat(getLocale(), { dateStyle: 'short', timeStyle: 'short' }).format(
    new Date(ms),
  );
}
