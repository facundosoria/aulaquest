import type { EditorSealOutcome } from '@tpi/agent';

import type { TelemetryAgentHost } from './telemetry-agent-host';

/**
 * The trusted editor channel of a container or VM session: the telemetry agent that runs inside the IDE
 * already speaks to the bundled capture extension over its private local socket. No port, network route
 * or renderer capability is added; the renderer never sees this command.
 */
export type EditorSealChannel = Pick<TelemetryAgentHost, 'sealEditor'>;

export interface DeadlineEditorSealDeps {
  readonly agent: EditorSealChannel;
  readonly locale?: () => string;
}

export interface DeadlineEditorSeal {
  /**
   * Runs the one fixed editor command at the academic deadline on the code-server editor of the session:
   * save every open file, then lock the editor. It is not a command executor and it does not stop the
   * runtime: the app keeps the workspace and the container alive until its push finishes.
   *
   * - `sealed`: the editor flushed every file document and locked itself.
   * - `unsaved`: the editor answered, but documents are still dirty. Not a seal.
   * - `unacknowledged`: the editor channel answered nothing inside the host bound (`seal-editor` 15 s,
   *   the agent's editor acknowledgement 5 s). An open editor that cannot acknowledge is not a seal.
   * - `no-editor`: there is no editor channel to ask (no agent for the session, or no connected capture
   *   extension). A code-server window whose capture extension is disabled reports the same state, so
   *   it is also never a seal.
   *
   * A seal describes the editor process, not the machine: the student's shell inside the same container
   * runs as the same user and could keep writing files or replace the extension. The reserved commit SHA
   * the server accepts, not this answer, is the authority on what was delivered.
   */
  seal(sessionId: string): Promise<EditorSealOutcome>;
}

/**
 * App-facing deadline seam over the editor channel of the session. Concurrent calls share one command
 * so a retry at cutoff cannot stack save-and-lock requests; a later call runs a new one, which is
 * harmless because the editor command is idempotent. It never throws: an unavailable channel is a state
 * the deadline flow reports honestly instead of a crash.
 */
export function createDeadlineEditorSeal(deps: DeadlineEditorSealDeps): DeadlineEditorSeal {
  const inFlight = new Map<string, Promise<EditorSealOutcome>>();

  async function run(sessionId: string): Promise<EditorSealOutcome> {
    try {
      return (await deps.agent.sealEditor(sessionId, deps.locale?.())) ?? { kind: 'no-editor' };
    } catch {
      return { kind: 'unacknowledged' };
    }
  }

  return {
    seal(sessionId) {
      const running = inFlight.get(sessionId);
      if (running !== undefined) return running;
      const command = run(sessionId);
      inFlight.set(sessionId, command);
      const forget = (): void => {
        if (inFlight.get(sessionId) === command) inFlight.delete(sessionId);
      };
      void command.then(forget, forget);
      return command;
    },
  };
}
