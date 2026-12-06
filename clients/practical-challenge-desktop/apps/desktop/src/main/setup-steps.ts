import {
  DOCKER_PERMISSION_FAILURE,
  IdeStartupError,
  PortError,
  describeError,
  type Logger,
  type SetupStepPort,
  type StepFailure,
} from '@tpi/core';
import type { ExchangeResponse } from '@tpi/contracts';
import { editorWindowModeOf, exerciseTargetOf } from './exercise-target';
import type { IdeController } from './ide-controller';

/**
 * How a failure of the IDE start is classified for the student (design section 8, `editor` rows).
 * The text of the error is never kept: the classification is all that leaves this function.
 */
export function classifyIdeFailure(error: unknown): StepFailure {
  if (error instanceof IdeStartupError) {
    return {
      reason: error.reason,
      failureClass: error.reason === 'runner-bridge' ? 'RETRY_LATER' : 'ENVIRONMENT_BROKEN',
      retry: 'no',
    };
  }
  if (error instanceof PortError) {
    switch (error.code) {
      case 'unavailable':
        return { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' };
      case 'permission':
        return DOCKER_PERMISSION_FAILURE;
      case 'timeout':
        return { reason: 'ide-timeout', failureClass: 'RETRY_LATER', retry: 'no' };
      case 'not-found':
        return { reason: 'environment-missing', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
      case 'integrity':
        return { reason: 'digest-mismatch', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
      default:
        return { reason: 'ide-failed', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
    }
  }
  return { reason: 'internal', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' };
}

export interface EditorStepSession {
  /** The paired session whose kind decides whether the editor window opens. */
  read(): Promise<
    Pick<ExchangeResponse, 'sessionId' | 'attemptId' | 'exerciseKind' | 'answerPath'> | undefined
  >;
  /** The `sql-mode` logger: ids and kinds only, never a token or personal data. */
  readonly log: Pick<Logger, 'info'>;
}

/**
 * `STARTING_IDE`: launches the IDE, the editor gateway and the Runner bridge for the PAIRED session
 * with the stack that session delivered, and opens the editor. The workspace and the IDE proxy were
 * prepared by the workspace step and the repository was provisioned into the volume, so this only
 * starts the IDE container over it (a launch without a preparation before it prepares by itself).
 *
 * Una sesión SQL también arranca el contenedor del IDE (en él corre el agente que hace commit y push
 * de la respuesta) y abre la ventana del editor como cualquier otra: la ventana muestra la vista SQL en
 * lugar de code-server. El modo lo decide `editorWindowModeOf` y se loguea bajo `sql-mode`.
 *
 * A cancel returns at once; the provider cannot be aborted mid-start, so what it creates meanwhile is
 * removed by the cleanup that follows (the IDE controller waits for a start in flight before it cleans).
 */
export function createEditorStep(
  ide: Pick<IdeController, 'launch'>,
  log?: Pick<Logger, 'warn'>,
  session?: EditorStepSession,
): SetupStepPort {
  return {
    async run(context, { signal, onDetail }) {
      onDetail({ kind: 'editor', phase: 'container' });
      const paired = await session?.read();
      const target = exerciseTargetOf(paired);
      // La ventana del editor se abre siempre; en SQL muestra la vista SQL y no code-server.
      const editorWindowMode = editorWindowModeOf(paired);
      session?.log.info('target before the editor step', {
        sessionId: context.sessionId,
        attemptId: paired?.attemptId,
        exerciseKind: paired?.exerciseKind,
        answerPath: paired?.answerPath,
        toolchains: context.stack.toolchains.length,
        target: target.kind,
        launchesIde: true,
        opensEditorWindow: true,
        editorWindowMode,
      });
      const launching = ide.launch({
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
      const result = await Promise.race([launching, aborted]);
      if (result === 'aborted') {
        return {
          kind: 'failed',
          failure: { reason: 'cancelled', failureClass: 'ENVIRONMENT_BROKEN', retry: 'no' },
        };
      }
      if (result.status.state === 'running') return { kind: 'done' };
      const failure = classifyIdeFailure(result.error);
      // The student only sees the classification; the reason (redacted, no stack) stays in the log.
      log?.warn('the IDE could not be started', {
        reason: failure.reason,
        ...describeError(result.error),
      });
      return { kind: 'failed', failure };
    },
  };
}
