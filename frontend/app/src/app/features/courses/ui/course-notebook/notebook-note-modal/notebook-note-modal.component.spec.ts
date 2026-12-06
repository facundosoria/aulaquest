import { describe, expect, it } from 'vitest';

import { NOTEBOOK_MIN_NOTE_CHARS } from '../../../data-access/notebook.models';
import {
  NOTEBOOK_NEW_NOTE_FORMAT,
  notePreviewFormat,
  noteProblem,
} from './notebook-note-modal.component';

describe('noteProblem', () => {
  const text = (length: number): string => 'a'.repeat(length);

  it('asks for a title and a text between the shortest and longest allowed', () => {
    const ok = { title: 'Resumen', content: text(NOTEBOOK_MIN_NOTE_CHARS), format: 'md' as const };
    expect(noteProblem(ok, 500)).toBeNull();
    expect(noteProblem({ ...ok, title: '   ' }, 500)).toBe('noTitle');
    expect(noteProblem({ ...ok, content: `  ${text(NOTEBOOK_MIN_NOTE_CHARS - 1)}  ` }, 500)).toBe(
      'tooShort',
    );
    expect(noteProblem({ ...ok, content: text(501) }, 500)).toBe('tooLong');
  });
});

describe('note format', () => {
  it('writes every new note as Markdown', () => {
    expect(NOTEBOOK_NEW_NOTE_FORMAT).toBe('md');
  });

  it('previews Markdown formatted and never renders a note written as HTML', () => {
    expect(notePreviewFormat('md')).toBe('markdown');
    expect(notePreviewFormat('txt')).toBe('text');
    expect(notePreviewFormat('html')).toBe('text');
  });
});
