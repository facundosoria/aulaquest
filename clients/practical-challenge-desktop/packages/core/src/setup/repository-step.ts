import { parsePinnedImage } from '@tpi/contracts';
import { createCancellationToken } from '../cancellation';
import { SessionEndedError, SessionTokenUnavailableError } from '../errors';
import type { ContainerEnginePort } from '../ports/container-engine';
import type {
  ProvisionOutcome,
  ProvisionProgress,
  RepositoryProvisioner,
  SessionTokenAccessor,
} from '../ports/repository-provisioner';
import type { Schedule } from '../ports/scheduler';
import {
  PROVISION_ABORT_DEADLINE_MS,
  PROVISION_CALL_TIMEOUT_MS,
  PROVISION_FAILURE_INFO,
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  isProvisionFailureReason,
  provisionFailure,
  type ProvisionFailureReason,
} from '../repository-provisioning';
import { validateRepoTarget, type RepoPolicy } from './repo-target';
import type { SetupFailureClass, SetupStepPort, StepFailure, StepOutcome } from './types';
import { m } from '../messages/index';

/**
 * `PROVISIONING_REPOSITORY` (DSK-005, DSK-012, DSK-018; design `environment-setup`, sections 6 and 8):
 * puts the attempt's repository into the prepared workspace through the `RepositoryProvisioner` port,
 * and nothing else. It knows no Git and no Docker command: it establishes the preconditions of the
 * port (P2 the repository belongs to the backend, P6 a token valid for 10 minutes, P8 a bound on the
 * call), calls the port, and maps every typed failure to the failure model of the sequence.
 *
 * What is already in the workspace is the provisioner's business (obligations A1 to A3): an empty one
 * is provisioned, one that holds the attempt's work is answered `already-present` and left alone, and
 * anything else is `workspace-conflict`, which is reported and never deleted.
 */

export interface RepositoryStepDeps {
  /**
   * The adapter of this build. `undefined` is a build without a real one (a packaged build before the
   * Git owner's adapter exists): the step fails with `repository-provider-missing` and does nothing,
   * it is never silently skipped.
   */
  readonly provisioner: RepositoryProvisioner | undefined;
  /** In-memory token accessor of the session token keeper: asked per use, never kept (A4). */
  readonly credentials: SessionTokenAccessor;
  /** The guarded engine the adapter runs on (`ProvisioningContext.engine`). */
  readonly engine: ContainerEnginePort;
  /** P2: the backend the repository must live on. */
  readonly policy: RepoPolicy;
  /** `scheme://host:port` of the backend as the adapter's containers see it. */
  readonly backendOrigin: string;
  readonly packaged: boolean;
  readonly schedule: Schedule;
  /** P8: the call is aborted after this long. Default 15 minutes. */
  readonly callTimeoutMs?: number;
  /**
   * Asks the token keeper whether the session still stands (a renewal against the server). Used when
   * the adapter says `auth-rejected`: a lost session ends the setup instead of being retried.
   */
  readonly verifySession?: () => Promise<'active' | 'ended'>;
  /** A line for the developer log; never a secret, a URL or a path. */
  readonly onWarning?: (message: string) => void;
}

const REPROVISION_NOTICE = (): string => m('setupRepositoryStep.el-espacio-de-trabajo-estaba');

const failed = (failure: StepFailure): StepOutcome => ({ kind: 'failed', failure });

const internalFailure = (): StepFailure => ({
  reason: 'internal',
  failureClass: 'ENVIRONMENT_BROKEN',
  retry: 'no',
});

/** The failure of a provisioning call that did not succeed, as the sequence understands it (6.5). */
function stepFailureOf(
  reason: ProvisionFailureReason,
  retryAfterSec?: number,
  detail?: string,
): StepFailure {
  const info = PROVISION_FAILURE_INFO[reason];
  // `cancelled` is handled by the caller; the class is a state, not something to show.
  const failureClass: SetupFailureClass =
    info.failureClass === 'CANCELLED' ? 'ENVIRONMENT_BROKEN' : info.failureClass;
  return {
    reason,
    failureClass,
    retry: info.retry,
    ...(detail === undefined ? {} : { detail }),
    ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
  };
}

export function createRepositoryStep(deps: RepositoryStepDeps): SetupStepPort {
  const callTimeoutMs = deps.callTimeoutMs ?? PROVISION_CALL_TIMEOUT_MS;
  /**
   * P7: the attempts that have a `provision` call running inside an adapter. A call the step gave up
   * on (a cancel the adapter ignored, a deadline it overran) stays here until the adapter really
   * returns: a Retry must not start a second call for the same attempt on top of the first.
   */
  const inFlight = new Set<string>();
  const warn = (message: string): void => {
    try {
      deps.onWarning?.(message);
    } catch {
      // Logging is best effort.
    }
  };

  return {
    async run(context, { signal, onDetail }) {
      const provisioner = deps.provisioner;
      if (provisioner === undefined) {
        warn('This build has no repository provisioner.');
        return failed({
          reason: 'repository-provider-missing',
          failureClass: 'ENVIRONMENT_BROKEN',
          retry: 'no',
        });
      }

      // P2. The orchestrator validated it already (`VALIDATING`); a provisioner is never reached
      // with an address that was not, whoever calls the step.
      const target = validateRepoTarget(context.repo, deps.policy);
      if (!target.ok) {
        warn(`The repository address was refused (${target.issue}).`);
        return failed({
          reason: 'repo-not-allowed',
          failureClass: 'CHALLENGE_CONFIG',
          retry: 'no',
        });
      }

      // P3 to P5: the workspace step prepared the volume, the networks and the IDE proxy.
      const workspace = context.workspace;
      const ideImage = workspace === undefined ? undefined : parsePinnedImage(workspace.ideImage);
      if (workspace === undefined || ideImage === undefined || !ideImage.ok) {
        warn('The repository step ran without a prepared workspace.');
        return failed(internalFailure());
      }

      // P7: single flight per attempt, including a call an earlier run gave up on.
      if (inFlight.has(context.attempt.key)) {
        warn('A repository call for this attempt is still running; this one waits (P7).');
        return failed({ reason: 'repository-busy', failureClass: 'RETRY_LATER', retry: 'yes' });
      }

      // P6: a token valid for at least 10 minutes, resolved before the call. The value is dropped on
      // the spot: the adapter asks for its own, at the moment it uses it (A4).
      try {
        await deps.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);
      } catch (error) {
        if (error instanceof SessionEndedError) return { kind: 'session-ended' };
        if (error instanceof SessionTokenUnavailableError) {
          return failed({
            reason: 'unavailable',
            failureClass: 'RETRY_LATER',
            retry: 'yes',
          });
        }
        warn(`The session token could not be read (${error instanceof Error ? error.name : '?'}).`);
        return failed(internalFailure());
      }
      if (signal.aborted) {
        return failed({ reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' });
      }

      // P8: one handle for the call, aborted by the cancel of the sequence or by its own deadline.
      const call = createCancellationToken();
      const deadline = { passed: false };
      const timers: { grace?: () => void } = {};
      let giveUp!: () => void;
      const stuckAfterAbort = new Promise<'stuck'>((resolve) => {
        giveUp = () => {
          resolve('stuck');
        };
      });
      // A6: an aborted call settles within 10 s. One that does not is given up on (the single-flight
      // guard below still remembers it).
      const abortCall = (): void => {
        call.abort();
        timers.grace ??= deps.schedule(giveUp, PROVISION_ABORT_DEADLINE_MS);
      };
      signal.onAbort(abortCall);
      const stopDeadline = deps.schedule(() => {
        deadline.passed = true;
        abortCall();
      }, callTimeoutMs);

      let highest = -1;
      const onProgress = (progress: ProvisionProgress): void => {
        if (signal.aborted) return;
        if (progress.phase === 'transferring') {
          const percent =
            progress.percent === undefined
              ? undefined
              : Math.min(100, Math.max(0, progress.percent));
          // Monotonic by contract (A9); a regression is a bug of the adapter, not shown.
          if (percent !== undefined) {
            if (percent < highest) return;
            highest = percent;
          }
          onDetail({
            kind: 'repository',
            phase: 'transferring',
            ...(percent === undefined ? {} : { percent }),
          });
        } else {
          onDetail({ kind: 'repository', phase: progress.phase });
        }
      };
      onDetail({ kind: 'repository', phase: 'connecting' });

      const calling: Promise<ProvisionOutcome> = provisioner
        .provision(
          {
            sessionId: context.sessionId,
            attemptKey: context.attempt.key,
            repo: {
              url: context.repo.url,
              branch: context.repo.branch,
              ...(context.repo.authorLogin === undefined
                ? {}
                : { authorLogin: context.repo.authorLogin }),
              ...(context.repo.authorEmail === undefined
                ? {}
                : { authorEmail: context.repo.authorEmail }),
            },
            workspace: {
              volume: workspace.volume,
              mountPath: '/workspace',
              owner: { uid: 1000, gid: 1000 },
            },
            credentials: deps.credentials,
            context: {
              engine: deps.engine,
              ideImage: ideImage.value,
              ...(workspace.ideEgress === undefined ? {} : { ideEgress: workspace.ideEgress }),
              backendOrigin: deps.backendOrigin,
              packaged: deps.packaged,
            },
          },
          { signal: call, onProgress },
        )
        .catch((error: unknown): ProvisionOutcome => {
          // A rejection is a programming error of the adapter: name only, never the text.
          warn(
            `The repository provisioner threw ${error instanceof Error ? error.name : 'a non-error'}.`,
          );
          return provisionFailure('internal');
        });

      inFlight.add(context.attempt.key);
      void calling.finally(() => {
        inFlight.delete(context.attempt.key);
      });

      let outcome: ProvisionOutcome | 'stuck';
      try {
        outcome = await Promise.race([calling, stuckAfterAbort]);
      } finally {
        stopDeadline();
        timers.grace?.();
      }
      if (outcome === 'stuck') {
        warn('The repository provisioner did not settle after its deadline.');
        return failed(internalFailure());
      }

      if (outcome.kind !== 'failed') {
        const again = context.previousProvisionedAt !== undefined && outcome.kind === 'provisioned';
        return again ? { kind: 'done', notice: REPROVISION_NOTICE } : { kind: 'done' };
      }

      if (!isProvisionFailureReason(outcome.reason)) {
        warn('The repository provisioner answered a reason outside the taxonomy.');
        return failed(internalFailure());
      }
      switch (outcome.reason) {
        case 'session-ended':
          return { kind: 'session-ended' };
        case 'cancelled':
          // Our own deadline looks like a cancel to the adapter: that is a timeout, retried.
          return deadline.passed
            ? failed(stepFailureOf('timeout'))
            : failed({ reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' });
        case 'auth-rejected': {
          // The adapter believes its token was current: verify the session before trying again.
          if (deps.verifySession !== undefined) {
            let verdict: 'active' | 'ended' = 'active';
            try {
              verdict = await deps.verifySession();
            } catch {
              warn('The session could not be verified after a rejected token.');
            }
            if (verdict === 'ended') return { kind: 'session-ended' };
          }
          return failed(stepFailureOf('auth-rejected', undefined, outcome.detail));
        }
        default:
          return failed(stepFailureOf(outcome.reason, outcome.retryAfterSec, outcome.detail));
      }
    },
  };
}
