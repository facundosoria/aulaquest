import type { AiTutorMode } from '../../../challenges/types/challenge-settings';
import { isAgentLevel, isAiMode, type AgentLevel, type AiMode } from './roadmap.models';

/**
 * The tutor type a docent picks on the rules card is the single source of truth for how the AI
 * helps. A node still stores it as `ai_mode` + `agent_level`, so this file is the one place that
 * translates between the two vocabularies.
 */

/**
 * The node fields a tutor type is written as: the Socratic tutor has no agent level, the other two
 * are the agent at its two levels.
 */
export function nodeAiForTutorMode(tutorMode: AiTutorMode): {
  aiMode: AiMode;
  agentLevel: AgentLevel | null;
} {
  switch (tutorMode) {
    case 'SOCRATIC_TUTOR':
      return { aiMode: 'TUTOR', agentLevel: null };
    case 'ASSISTED':
      return { aiMode: 'AGENT', agentLevel: 'ASSISTED' };
    case 'AGENT':
      return { aiMode: 'AGENT', agentLevel: 'AGENTIC' };
  }
}

/**
 * The tutor type a stored node mode reads as, tolerating anything saved before (a draft, an older
 * node): an unknown value or an agent without a level gives `null`, so the page shows it as
 * inherited instead of inventing a choice.
 */
export function tutorModeForNodeAi(mode: unknown, level: unknown): AiTutorMode | null {
  if (!isAiMode(mode)) return null;
  if (mode === 'TUTOR') return 'SOCRATIC_TUTOR';
  if (!isAgentLevel(level)) return null;
  return level === 'ASSISTED' ? 'ASSISTED' : 'AGENT';
}
