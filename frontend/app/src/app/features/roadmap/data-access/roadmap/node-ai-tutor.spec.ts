import { isAiTutorMode } from '../../../challenges/types/challenge-settings';
import { nodeAiForTutorMode, tutorModeForNodeAi } from './node-ai-tutor';

describe('node AI tutor mapping', () => {
  it('writes each tutor type as the node fields the backend expects', () => {
    expect(nodeAiForTutorMode('SOCRATIC_TUTOR')).toEqual({ aiMode: 'TUTOR', agentLevel: null });
    expect(nodeAiForTutorMode('ASSISTED')).toEqual({ aiMode: 'AGENT', agentLevel: 'ASSISTED' });
    expect(nodeAiForTutorMode('AGENT')).toEqual({ aiMode: 'AGENT', agentLevel: 'AGENTIC' });
  });

  it('reads stored node fields back as a tutor type, and tolerates anything else', () => {
    expect(tutorModeForNodeAi('TUTOR', null)).toBe('SOCRATIC_TUTOR');
    // A level means nothing for the Socratic tutor.
    expect(tutorModeForNodeAi('TUTOR', 'AGENTIC')).toBe('SOCRATIC_TUTOR');
    expect(tutorModeForNodeAi('AGENT', 'ASSISTED')).toBe('ASSISTED');
    expect(tutorModeForNodeAi('AGENT', 'AGENTIC')).toBe('AGENT');
    expect(tutorModeForNodeAi('AGENT', undefined)).toBeNull();
    expect(tutorModeForNodeAi('COPILOT', 'ASSISTED')).toBeNull();
    expect(tutorModeForNodeAi(undefined, undefined)).toBeNull();
    expect(tutorModeForNodeAi(42, {})).toBeNull();
  });

  it('round-trips every tutor type', () => {
    for (const tutor of ['SOCRATIC_TUTOR', 'ASSISTED', 'AGENT'] as const) {
      const { aiMode, agentLevel } = nodeAiForTutorMode(tutor);
      expect(tutorModeForNodeAi(aiMode, agentLevel)).toBe(tutor);
    }
  });

  it('knows which values are pickable tutor types: no "NONE" and no ordering between them', () => {
    expect(isAiTutorMode('NONE')).toBe(false);
    expect(isAiTutorMode(null)).toBe(false);
    expect(isAiTutorMode('AGENT')).toBe(true);
  });
});
