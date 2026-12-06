import {
  ChecklistCode,
  CopilotDimension,
  CopilotStage,
  OPEN_COPILOT_STAGES,
  SessionView,
} from '../../data-access/copilot/copilot.models';

/** The three fixed phases above the guide: what we evaluate, the trial conversations, the review. */
export type CopilotPhaseKey = 'define' | 'trials' | 'review';

/** How a task looks in the guide and in the phase bar. The server decides the stage, not the screen. */
export type CopilotTaskState = 'done' | 'current' | 'pending';

export interface CopilotTaskView {
  readonly stage: CopilotStage;
  readonly phase: CopilotPhaseKey;
  readonly state: CopilotTaskState;
  /** The server says the checklist of this stage is complete (only meaningful for the current one). */
  readonly complete: boolean;
  /** Reached: the stage can be opened again from the journey map. */
  readonly reached: boolean;
}

export interface CopilotPhaseView {
  readonly key: CopilotPhaseKey;
  readonly done: number;
  readonly total: number;
  readonly complete: boolean;
  readonly current: boolean;
  /** No task of the phase is reached yet. */
  readonly locked: boolean;
  readonly segments: readonly CopilotTaskState[];
}

/** The task list of the phases: `STAGE` order, grouped in the three fixed phases. */
export const COPILOT_TASKS: readonly {
  readonly stage: CopilotStage;
  readonly phase: CopilotPhaseKey;
}[] = [
  { stage: 'SCOPE', phase: 'define' },
  { stage: 'FOCUS', phase: 'define' },
  { stage: 'CRITERIA', phase: 'define' },
  { stage: 'SKILLS', phase: 'define' },
  { stage: 'CASES', phase: 'trials' },
  { stage: 'REHEARSAL', phase: 'trials' },
  { stage: 'SUMMARY', phase: 'review' },
];

export const COPILOT_PHASE_KEYS: readonly CopilotPhaseKey[] = ['define', 'trials', 'review'];

/** Index of a stage in the task list; the closing states count as past the last task. */
export function taskIndexOf(stage: CopilotStage): number {
  const index = COPILOT_TASKS.findIndex(task => task.stage === stage);
  if (index >= 0) return index;
  return stage === 'DONE' || stage === 'ABANDONED' ? COPILOT_TASKS.length : -1;
}

/** Next task after a stage, or null after the last one (the handoff takes over there). */
export function nextStageOf(stage: CopilotStage): CopilotStage | null {
  const index = taskIndexOf(stage);
  const next = COPILOT_TASKS[index + 1];
  return index >= 0 && next ? next.stage : null;
}

/** Previous task before a stage, or null for the first one. */
export function previousStageOf(stage: CopilotStage): CopilotStage | null {
  const index = taskIndexOf(stage);
  return index > 0 ? (COPILOT_TASKS[index - 1]?.stage ?? null) : null;
}

/** Whether the screen can still take messages: the stage is an open one (not DONE nor ABANDONED). */
export function isOpenStage(stage: CopilotStage): boolean {
  return OPEN_COPILOT_STAGES.includes(stage);
}

/**
 * Builds the tasks from the session. Done before the current stage, current on the stage, pending
 * after it. `complete` reads the server's checklist, never the model.
 */
export function buildTasks(session: SessionView | null): readonly CopilotTaskView[] {
  const current = session ? taskIndexOf(session.stage) : -1;
  return COPILOT_TASKS.map((task, index) => {
    const complete = stageComplete(session, task.stage);
    const state: CopilotTaskState =
      index < current ? 'done' : index === current ? 'current' : 'pending';
    return {
      stage: task.stage,
      phase: task.phase,
      state,
      complete,
      reached: index <= current,
    };
  });
}

/** Whether the checklist of a stage says complete. */
export function stageComplete(session: SessionView | null, stage: CopilotStage): boolean {
  if (session?.pending_proposals?.some(proposal => proposal.stage === stage)) return false;
  return session?.checklist.find(item => item.stage === stage)?.complete ?? false;
}

/** The three phases: counts, segments and whether the current one is the one in the guide. */
export function buildPhases(
  tasks: readonly CopilotTaskView[],
  current: CopilotPhaseKey | null,
): readonly CopilotPhaseView[] {
  return COPILOT_PHASE_KEYS.map(key => {
    const own = tasks.filter(task => task.phase === key);
    const done = own.filter(
      task => task.state === 'done' || (task.state === 'current' && task.complete),
    ).length;
    const segments = own.map(task => task.state);
    return {
      key,
      done,
      total: own.length,
      complete: done === own.length,
      current: current === key,
      locked: own.every(task => !task.reached),
      segments,
    };
  });
}

/** Phase of the current task, or null when the session is closed. */
export function currentPhaseOf(tasks: readonly CopilotTaskView[]): CopilotPhaseKey | null {
  return tasks.find(task => task.state === 'current')?.phase ?? null;
}

/** Sum of the weights of the draft's dimensions. */
export function weightSum(dimensions: readonly Pick<CopilotDimension, 'weight'>[]): number {
  return dimensions.reduce((total, dimension) => total + dimension.weight, 0);
}

/** Checklist codes of a stage, from the server's checklist (keeps the server order). */
export function checklistOf(
  session: SessionView | null,
  stage: CopilotStage,
): readonly { code: ChecklistCode; done: boolean }[] {
  return (session?.checklist.find(item => item.stage === stage)?.items ?? []).map(item => ({
    code: item.code,
    done: item.done,
  }));
}

/** The stage key used for the translations (`calibrationCopilot.stages.<key>`). */
export const STAGE_KEY: Readonly<Record<CopilotStage, string>> = {
  SCOPE: 'scope',
  FOCUS: 'focus',
  CRITERIA: 'criteria',
  SKILLS: 'skills',
  CASES: 'cases',
  REHEARSAL: 'rehearsal',
  SUMMARY: 'summary',
  DONE: 'done',
  ABANDONED: 'abandoned',
};

/** The focus path of a draft element, as the contract names it (`dimensions[<key>].name`...). */
export function focusPath(kind: 'name' | 'weight' | 'description', key: string): string {
  return `dimensions[${key}].${kind}`;
}

/** The focus path of one conversation (`golden_cases[<n>]`, 0-based index). */
export function caseFocusPath(index: number): string {
  return `golden_cases[${index}]`;
}
