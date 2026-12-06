import { expect } from 'vitest';

import { buildAiConversation, fileName, toolKindOf } from './evidence-ai-turn-view';
import type { AiTurn } from './evidence-ai-usage';

describe('Agent turn conversation', () => {
  it('orders the question, what the agent said, its tools and the answer', () => {
    const turn: AiTurn = {
      turnId: 't1',
      question: 'why?',
      answer: 'because',
      steps: [
        { stepId: 's1', text: 'let me look', toolCalls: [{ toolName: 'read_file', path: 'a.cs' }] },
        { stepId: 's2', text: 'because' },
      ],
    };

    const { blocks } = buildAiConversation(turn);

    expect(blocks.map(block => block.type)).toEqual(['chat', 'tools', 'chat']);
    expect(blocks[0]).toMatchObject({
      messages: [
        { text: 'why?', from: 'me' },
        { text: 'let me look', from: 'them' },
      ],
    });
    // The last step said what the answer says: it is told once.
    expect(blocks[2]).toMatchObject({ messages: [{ text: 'because', from: 'them' }] });
  });

  it('keeps a turn recorded before the conversation, with only its tools', () => {
    const { blocks, context } = buildAiConversation({
      turnId: 't0',
      steps: [
        {
          stepId: 's1',
          toolCalls: [{ toolName: 'apply_patch', path: 'a.cs', linesAdded: 4, linesRemoved: 0 }],
        },
      ],
    });

    expect(context).toBeUndefined();
    expect(blocks).toHaveLength(1);
    expect(blocks[0]).toMatchObject({
      type: 'tools',
      rows: [{ kind: 'EDIT', subject: 'a.cs', linesAdded: 4, linesRemoved: undefined }],
    });
  });

  it('names the file of the editor context, not its folders, and counts the neighbours', () => {
    const { context } = buildAiConversation({
      turnId: 't1',
      editorContext: {
        activePath: 'components/api/StudentService.cs',
        line: 22,
        neighbourFiles: ['x'],
      },
    });

    expect(context).toEqual({ file: 'StudentService.cs', line: 22, neighbours: 1 });
    expect(fileName('a\\b\\c.cs')).toBe('c.cs');
  });

  it('tells the kind of a tool from the wire, then from its name, then from its data', () => {
    expect(toolKindOf({ kind: 'COMMAND', toolName: 'x' })).toBe('COMMAND');
    expect(toolKindOf({ toolName: 'list_dir' })).toBe('LIST');
    expect(toolKindOf({ toolName: 'mystery', command: 'ls' })).toBe('COMMAND');
    expect(toolKindOf({ toolName: 'mystery', linesAdded: 2 })).toBe('EDIT');
    expect(toolKindOf({ toolName: 'mystery' })).toBe('OTHER');
    expect(toolKindOf({ kind: 'FUTURE', toolName: 'read_file' })).toBe('READ');
  });

  it('does not invent rows or messages for empty texts', () => {
    const { blocks } = buildAiConversation({
      turnId: 't1',
      question: '  ',
      answer: '',
      steps: [{ stepId: 's1', text: '', toolCalls: [] }],
    });

    expect(blocks).toEqual([]);
  });
});
