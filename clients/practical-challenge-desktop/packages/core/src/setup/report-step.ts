import {
  buildEnvReportedEvent,
  buildIdeRestartedEvent,
  envReportHash,
} from '../environment-events';
import type { AppEventReceipt, AppEventSink } from '../ports/app-event-sink';
import type { Schedule } from '../ports/scheduler';
import { boundedBy } from './deadline';
import type { SetupContext, SetupStepPort, StepFailure } from './types';
import { m } from '../messages/index';

/**
 * `REPORTING` (DSK-019, DSK-015; design `environment-setup`, section 2): builds `ENV_REPORTED` from
 * what the setup learned and hands it to the app event sink. The sink never blocks the setup: a report
 * that cannot be handed now waits in its queue, and a failure here never stops the student from
 * reaching READY (the orchestrator shows the step as skipped and logs it).
 */

export interface ReportStepDeps {
  readonly events: AppEventSink;
  readonly appVersion: string;
  /** The description of the operating system, as the pairing reports it. */
  readonly os: string;
  /** The Docker Engine version, probed when the report is built. */
  readonly dockerVersion: () => Promise<string>;
  /** Lowercase hex SHA-256 of the UTF-8 bytes of a string (the core has no crypto of its own). */
  readonly hashText: (text: string) => string;
  /** Wall clock in epoch milliseconds. */
  readonly now: () => number;
  /** When this run of the app started, to tell an app restart from a student who prepared again. */
  readonly processStartedAtMs: number;
  /** The injected timer: the sink and the Docker probe are bounded with it (the core has no `setTimeout`). */
  readonly schedule: Schedule;
  /** Longest the step waits for the Docker probe, and for the event sink in total. Default 5 s. */
  readonly callBudgetMs?: number;
  /**
   * A development build may report the id of a locally built IDE image (flagged `local-build` in the
   * annotations). A real build must not: CON-101 has no origin field, so that id would be read by the
   * server as a registry digest. Default: not allowed.
   */
  readonly allowLocalBuildOrigin?: boolean;
  /** A line for the developer log; never a secret, a URL or a value of the stack. */
  readonly onWarning?: (message: string) => void;
}

const LOCAL_BUILD_NOTICE = (): string => m('setupReportStep.version-de-desarrollo-el-digest');

/** A sink or a probe that does not answer for this long is treated as not there (DSK-019). */
const DEFAULT_CALL_BUDGET_MS = 5_000;

const soft = (reason: string): StepFailure => ({
  reason,
  failureClass: 'RETRY_LATER',
  retry: 'no',
});

export function createReportStep(deps: ReportStepDeps): SetupStepPort {
  const budgetMs = deps.callBudgetMs ?? DEFAULT_CALL_BUDGET_MS;
  /**
   * Reports queued in this process and not yet handed to a transport, per session: the sink holds them
   * in memory, so the persisted `reportedHash` stays unset (a crash must not lose a report that was
   * only queued) while the same process does not queue the same report twice.
   */
  const queued = new Set<string>();
  const handed = new Set<string>();

  const warn = (message: string): void => {
    try {
      deps.onWarning?.(message);
    } catch {
      // Logging is best effort.
    }
  };

  return {
    async run(context, { signal }) {
      /**
       * One budget for everything this step hands to the sink (IDE_RESTARTED and ENV_REPORTED): a sink
       * that hangs costs the setup `budgetMs` once, never per event. `undefined` = it did not answer.
       */
      const sinkStartedAt = deps.now();
      const hand = async (
        event: Parameters<AppEventSink['append']>[0],
      ): Promise<AppEventReceipt | 'aborted' | undefined> => {
        const remaining = budgetMs - (deps.now() - sinkStartedAt);
        if (remaining <= 0) return undefined;
        const result = await boundedBy(deps.events.append(event), {
          ms: remaining,
          schedule: deps.schedule,
          signal,
        });
        if (result.kind === 'aborted') return 'aborted';
        return result.kind === 'value' ? result.value : undefined;
      };

      // Independent of the report: the IDE restarted whether or not this report was handed before.
      await handOverRestart(context, hand);
      if (signal.aborted) return { kind: 'failed', failure: soft('cancelled') };

      const images = context.images ?? [];
      const ide = images.find((image) => image.role === 'ide');
      if (ide === undefined) {
        warn('There is no IDE image to report: the images step left nothing behind.');
        return { kind: 'failed', failure: soft('incomplete-facts') };
      }

      if (ide.origin === 'local-build' && deps.allowLocalBuildOrigin !== true) {
        warn(
          'The IDE image is a local build: its id is not reported as a registry digest outside a development build.',
        );
        return { kind: 'failed', failure: soft('local-build-not-reportable') };
      }

      let dockerVersion: string;
      try {
        const probed = await boundedBy(deps.dockerVersion(), {
          ms: budgetMs,
          schedule: deps.schedule,
          signal,
        });
        if (probed.kind === 'aborted') return { kind: 'failed', failure: soft('cancelled') };
        if (probed.kind === 'timeout') throw new Error('timeout');
        dockerVersion = probed.value;
      } catch {
        warn('The Docker Engine version could not be read for the report.');
        return { kind: 'failed', failure: soft('docker-version-unavailable') };
      }

      const built = buildEnvReportedEvent({
        appVersion: deps.appVersion,
        os: deps.os,
        dockerVersion,
        ide: { digest: ide.digest, origin: ide.origin },
        toolchainImageDigests: images
          .filter((image) => image.role === 'toolchain')
          .map((image) => image.digest),
        stackHash: context.stackHash,
      });
      if (!built.ok) {
        warn(`The environment report is not valid: ${built.error.join('; ')}.`);
        return { kind: 'failed', failure: soft('invalid-report') };
      }
      const event = built.value;
      const notice = ide.origin === 'local-build' ? LOCAL_BUILD_NOTICE : undefined;
      const reportedHash = envReportHash(event.payload, deps.hashText);

      // The same report is never handed twice in a session (DSK-019).
      const queueKey = `${context.sessionId}:${reportedHash}`;
      if (handed.has(queueKey)) {
        return { kind: 'done', reportedHash, ...(notice === undefined ? {} : { notice }) };
      }
      if (queued.has(queueKey)) {
        return { kind: 'done', ...(notice === undefined ? {} : { notice }) };
      }

      try {
        const receipt = await hand(event);
        if (receipt === 'aborted') return { kind: 'failed', failure: soft('cancelled') };
        if (receipt === undefined) {
          // The sink did not answer in time: it may still take the event, so it counts as queued (never
          // as handed) and is not offered a second time. READY does not wait for a sink (DSK-019).
          queued.add(queueKey);
          warn(
            'The event sink did not answer in time: the environment report is treated as queued.',
          );
          return { kind: 'done', ...(notice === undefined ? {} : { notice }) };
        }
        if (receipt === 'queued') queued.add(queueKey);
        if (receipt === 'handed') handed.add(queueKey);
        return {
          kind: 'done',
          ...(receipt === 'handed' ? { reportedHash } : {}),
          ...(notice === undefined ? {} : { notice }),
        };
      } catch {
        warn('The environment report was not accepted by the event sink.');
        return { kind: 'failed', failure: soft('sink-unavailable') };
      }
    },
  };

  async function handOverRestart(
    context: SetupContext,
    hand: (event: ReturnType<typeof buildIdeRestartedEvent>) => Promise<unknown>,
  ): Promise<void> {
    const previous = context.previousIdeStartedAt;
    if (previous === undefined) return;
    const previousMs = Date.parse(previous);
    if (Number.isNaN(previousMs)) return;
    try {
      const receipt = await hand(
        buildIdeRestartedEvent({
          previousStartedAt: previous,
          restartedAtMs: deps.now(),
          // Before this process started: the app was restarted. Since: the student prepared again.
          reason: previousMs < deps.processStartedAtMs ? 'APP_RESTART' : 'USER_RESTART',
        }),
      );
      if (receipt === undefined) warn('IDE_RESTARTED was not answered by the event sink in time.');
    } catch {
      warn('IDE_RESTARTED was not accepted by the event sink.');
    }
  }
}
