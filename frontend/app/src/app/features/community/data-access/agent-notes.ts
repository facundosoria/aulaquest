import { AgentNote } from './community.models';

/**
 * Old notes of the course @agente in a forum thread. The forums no longer offer the agent, but
 * the notes it already wrote stay on screen with their sources.
 */

/**
 * Visible notes: not marked hidden, and not still pending. Nothing reads a pending note again now
 * that the forums do not offer the agent, so it would say "preparing" until the page reloads; a
 * finished one shows up on the next load.
 */
export function visibleAgentNotes(notes: readonly AgentNote[] | undefined): AgentNote[] {
  return (notes ?? []).filter(note => !note.isHidden && note.status !== 'PENDING');
}

/** Visible notes that answer the post itself or its comments. */
export function postAgentNotes(notes: readonly AgentNote[] | undefined): AgentNote[] {
  return visibleAgentNotes(notes).filter(note => !note.answerId);
}

/** Visible notes under one answer. */
export function answerAgentNotes(
  notes: readonly AgentNote[] | undefined,
  answerId: string,
): AgentNote[] {
  return visibleAgentNotes(notes).filter(note => note.answerId === answerId);
}
