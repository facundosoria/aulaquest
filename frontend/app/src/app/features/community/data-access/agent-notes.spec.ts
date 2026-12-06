import { describe, expect, it } from 'vitest';

import { answerAgentNotes, postAgentNotes, visibleAgentNotes } from './agent-notes';
import { AgentNote } from './community.models';

const note = (id: string, answerId: string | null, isHidden = false): AgentNote =>
  ({ id, answerId, isHidden, status: 'READY' }) as unknown as AgentNote;

describe('agent notes', () => {
  const notes = [note('n1', null), note('n2', 'a1'), note('n3', 'a1', true), note('n4', 'a2')];

  it('leaves the pending notes out', () => {
    const pending = { ...note('n5', null), status: 'PENDING' } as AgentNote;

    expect(visibleAgentNotes([note('n1', null), pending]).map(n => n.id)).toEqual(['n1']);
  });

  it('leaves the hidden notes out', () => {
    expect(visibleAgentNotes(notes).map(n => n.id)).toEqual(['n1', 'n2', 'n4']);
    expect(visibleAgentNotes(undefined)).toEqual([]);
  });

  it('splits the notes of the post from the notes of each answer', () => {
    expect(postAgentNotes(notes).map(n => n.id)).toEqual(['n1']);
    expect(answerAgentNotes(notes, 'a1').map(n => n.id)).toEqual(['n2']);
  });
});
