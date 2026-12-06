import { describe, expect, it } from 'vitest';

import {
  ChecklistStage,
  CopilotStage,
  SessionView,
} from '../../data-access/copilot/copilot.models';
import { sessionView } from '../../data-access/copilot/copilot.testing';
import {
  buildPhases,
  buildTasks,
  currentPhaseOf,
  isOpenStage,
  nextStageOf,
  previousStageOf,
  stageComplete,
  taskIndexOf,
  weightSum,
} from './copilot-journey';

/** A checklist where every stage of the list is complete, except the ones named as open. */
function checklistWith(complete: readonly CopilotStage[]): readonly ChecklistStage[] {
  const stages: CopilotStage[] = [
    'SCOPE',
    'FOCUS',
    'CRITERIA',
    'SKILLS',
    'CASES',
    'REHEARSAL',
    'SUMMARY',
  ];
  return stages.map(stage => ({ stage, items: [], complete: complete.includes(stage) }));
}

function at(stage: CopilotStage, checklist: readonly ChecklistStage[] = []): SessionView {
  return sessionView({ stage, checklist });
}

describe('copilot journey', () => {
  describe('tasks', () => {
    it('marks the stages before the current one as done and the ones after as pending', () => {
      const tasks = buildTasks(at('FOCUS'));
      expect(tasks.map(task => task.state)).toEqual([
        'done',
        'current',
        'pending',
        'pending',
        'pending',
        'pending',
        'pending',
      ]);
      expect(tasks.map(task => task.reached)).toEqual([
        true,
        true,
        false,
        false,
        false,
        false,
        false,
      ]);
    });

    it('reads the completeness of the current stage from the server checklist only', () => {
      const session = at('FOCUS', checklistWith(['FOCUS']));
      expect(stageComplete(session, 'FOCUS')).toBe(true);
      expect(stageComplete(session, 'CRITERIA')).toBe(false);
      expect(buildTasks(session)[1]?.complete).toBe(true);
    });

    it('blocks a stage while its proposal is pending even if the checklist is complete', () => {
      const session = {
        ...at('FOCUS', checklistWith(['FOCUS'])),
        pending_proposals: [
          {
            id: 'p1',
            stage: 'FOCUS' as const,
            turn_id: 't1',
            ops: [],
            created_at: '',
          },
        ],
      };
      expect(stageComplete(session, 'FOCUS')).toBe(false);
    });

    it('counts a closed session as past the last task', () => {
      expect(taskIndexOf('DONE')).toBe(7);
      expect(buildTasks(at('DONE')).every(task => task.state === 'done')).toBe(true);
    });
  });

  describe('phases', () => {
    it('groups the tasks in the three fixed phases with counts', () => {
      const phases = buildPhases(buildTasks(at('FOCUS')), 'define');
      expect(phases.map(phase => [phase.key, phase.done, phase.total])).toEqual([
        ['define', 1, 4],
        ['trials', 0, 2],
        ['review', 0, 1],
      ]);
      expect(phases[0]?.current).toBe(true);
    });

    it('locks a phase that no task has reached yet', () => {
      const phases = buildPhases(buildTasks(at('FOCUS')), 'define');
      expect(phases.map(phase => phase.locked)).toEqual([false, true, true]);
    });

    it('shows a phase as complete when its last task is done', () => {
      const session = at(
        'SUMMARY',
        checklistWith(['SCOPE', 'FOCUS', 'CRITERIA', 'SKILLS', 'CASES', 'REHEARSAL', 'SUMMARY']),
      );
      const phases = buildPhases(buildTasks(session), currentPhaseOf(buildTasks(session)));
      expect(phases.map(phase => phase.complete)).toEqual([true, true, true]);
    });

    it('gives one segment per task, with its state', () => {
      const phases = buildPhases(buildTasks(at('CASES')), 'trials');
      expect(phases[1]?.segments).toEqual(['current', 'pending']);
    });
  });

  describe('stages', () => {
    it('moves forward and back along the task list', () => {
      expect(nextStageOf('SKILLS')).toBe('CASES');
      expect(nextStageOf('SUMMARY')).toBeNull();
      expect(previousStageOf('SCOPE')).toBeNull();
      expect(previousStageOf('REHEARSAL')).toBe('CASES');
    });

    it('treats only the open stages as ones that take messages', () => {
      expect(isOpenStage('CASES')).toBe(true);
      expect(isOpenStage('DONE')).toBe(false);
      expect(isOpenStage('ABANDONED')).toBe(false);
    });
  });

  it('sums the weights of the dimensions, so the hint can say what is missing', () => {
    expect(weightSum([{ weight: 60 }, { weight: 35 }])).toBe(95);
    expect(weightSum([])).toBe(0);
  });
});
