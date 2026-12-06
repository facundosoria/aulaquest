import type { Stack } from '@tpi/contracts';
import { PortError } from '../errors';
import { NetworkIsolationError } from '../network-isolation';
import type { IdeStartStep, PreparedWorkspace } from '../ports/ide-provider';
import {
  DOCKER_PERMISSION_FAILURE,
  type SetupStepPort,
  type StepFailure,
  type StepOutcome,
} from './types';

/**
 * `PREPARING_WORKSPACE` (DSK-005, DSK-012, DSK-017; design `environment-setup`, sections 2.1 and 3):
 * makes the attempt's workspace ready for the repository provisioner. Through the provider it
 * removes this session's leftover containers and networks, removes the containers of any other app
 * session that holds the attempt's workspace, prepares the session networks and the IDE proxy and
 * ensures the workspace volumes (`tpi-ws-<attemptKey>`). It never looks inside the volume and never
 * deletes one: what is in there (nothing, the repository, the student's work) is the provisioner's
 * business.
 */

export interface WorkspaceStepRequest {
  readonly sessionId: string;
  /** `a-<attemptId>` or `s-<sessionId>`: names the workspace volume. */
  readonly attemptKey: string;
  readonly stack: Stack;
  readonly reportedStack?: Readonly<Record<string, unknown>>;
  /** Called as the provider moves through its steps. */
  readonly onStep?: (step: IdeStartStep) => void;
}

/** What the app's IDE controller answers: the workspace, or what the provider threw. */
export interface WorkspacePrepareResult {
  readonly workspace?: PreparedWorkspace;
  readonly error?: unknown;
}

export interface WorkspaceStepDeps {
  readonly prepare: (request: WorkspaceStepRequest) => Promise<WorkspacePrepareResult>;
  /** A line for the developer log; never shown to the student. */
  readonly onWarning?: (message: string) => void;
}

/** How a failure of the workspace preparation is classified for the student (design section 8). */
export function classifyWorkspaceFailure(error: unknown): StepFailure {
  const broken = (reason: string): StepFailure => ({
    reason,
    failureClass: 'ENVIRONMENT_BROKEN',
    retry: 'no',
  });
  if (error instanceof NetworkIsolationError) return broken('network-isolation');
  if (error instanceof PortError) {
    switch (error.code) {
      case 'timeout':
        return { reason: 'daemon-timeout', failureClass: 'RETRY_LATER', retry: 'no' };
      case 'unavailable':
        return { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' };
      case 'permission':
        return DOCKER_PERMISSION_FAILURE;
      case 'disk-full':
        return { reason: 'disk-full', failureClass: 'FREE_DISK', retry: 'no' };
      case 'conflict':
        // Another app session still holds the workspace and could not be stopped: wait and retry.
        return { reason: 'workspace-busy', failureClass: 'RETRY_LATER', retry: 'no' };
      case 'not-found':
        return broken('environment-missing');
      case 'integrity':
        return broken('digest-mismatch');
      default:
        return broken('workspace-failed');
    }
  }
  return broken('internal');
}

export function createWorkspaceStep(deps: WorkspaceStepDeps): SetupStepPort {
  return {
    async run(context, { signal, onDetail }) {
      onDetail({ kind: 'editor', phase: 'image' });
      const preparing = deps.prepare({
        sessionId: context.sessionId,
        attemptKey: context.attempt.key,
        stack: context.stack,
        reportedStack: context.stackWire,
        onStep: (phase) => {
          onDetail({ kind: 'editor', phase });
        },
      });
      const aborted = new Promise<'aborted'>((resolve) => {
        signal.onAbort(() => {
          resolve('aborted');
        });
      });
      const result = await Promise.race([preparing, aborted]);
      if (result === 'aborted') {
        // The provider cannot be aborted mid-way: what it creates meanwhile is removed by the cleanup
        // that follows (the IDE controller waits for a preparation in flight before it cleans).
        preparing.catch(() => undefined);
        return {
          kind: 'failed',
          failure: { reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
        };
      }
      if (result.workspace === undefined) {
        try {
          deps.onWarning?.(
            `The workspace could not be prepared (${result.error instanceof Error ? result.error.name : 'unknown'}).`,
          );
        } catch {
          // Logging is best effort.
        }
        return { kind: 'failed', failure: classifyWorkspaceFailure(result.error) };
      }
      const outcome: StepOutcome = { kind: 'done', workspace: result.workspace };
      return outcome;
    },
  };
}
