import type { EditorSealOutcome } from '@tpi/agent';
import type { DeadlineSubmitJob } from './deadline-submit-coordinator';
import type { DeadlinePreparation } from './deadline-submit-workflow';

interface DeadlineWorkspaceDeps {
  readonly stopPeriodic: (sessionId: string) => void;
  readonly stopWriters: () => Promise<void>;
  readonly sealEditor: (sessionId: string) => Promise<EditorSealOutcome>;
  readonly pairedSession: () => Promise<
    | {
        readonly sessionId: string;
        readonly attemptId?: string | undefined;
        readonly repo: { readonly branch: string };
      }
    | undefined
  >;
}

export function createPrepareDeadlineWorkspace(deps: DeadlineWorkspaceDeps) {
  return async (job: DeadlineSubmitJob): Promise<DeadlinePreparation | undefined> => {
    job.signal.throwIfAborted();
    deps.stopPeriodic(job.sessionId);
    // Shutdown and existing pushes need not finish before the local Git snapshot can be taken.
    void deps.stopWriters().catch(() => undefined);
    const [editor, paired] = await Promise.all([
      deps.sealEditor(job.sessionId).catch(() => undefined),
      deps.pairedSession(),
    ]);
    if (
      job.signal.aborted ||
      paired?.sessionId !== job.sessionId ||
      paired.attemptId !== job.attemptId
    ) {
      return undefined;
    }
    return { branch: paired.repo.branch, editorSaved: editor?.kind === 'sealed' };
  };
}
