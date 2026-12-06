import { describe, expect, it, vi } from 'vitest';
import {
  boundClipboardText,
  buildCopyFrame,
  buildPasteFrame,
  computeUtf8Bytes,
  createClipboardCapture,
  type EditorCaptureFrame,
  insertedRange,
  MAX_CLIPBOARD_FRAME_CODE_POINTS,
  toCaptureRange,
} from './clipboard-capture';

describe('clipboard capture parity (WBK-004)', () => {
  it('converts 0-based positions to 1-based capture coordinates', () => {
    expect(toCaptureRange({ line: 0, character: 0 }, { line: 0, character: 5 })).toEqual({
      startLine: 1,
      startColumn: 1,
      endLine: 1,
      endColumn: 6,
    });

    expect(toCaptureRange({ line: 10, character: 4 }, { line: 12, character: 2 })).toEqual({
      startLine: 11,
      startColumn: 5,
      endLine: 13,
      endColumn: 3,
    });
  });

  it('calculates inserted range for single and multi-line pastes', () => {
    expect(insertedRange({ line: 4, character: 2 }, 'hello')).toEqual({
      startLine: 5,
      startColumn: 3,
      endLine: 5,
      endColumn: 8,
    });

    expect(insertedRange({ line: 4, character: 2 }, 'line 1\nline 2\nend')).toEqual({
      startLine: 5,
      startColumn: 3,
      endLine: 7,
      endColumn: 4,
    });
  });

  it('bounds clipboard text at 64k code points without splitting surrogate pairs', () => {
    const text = 'a'.repeat(MAX_CLIPBOARD_FRAME_CODE_POINTS + 50);
    const result = boundClipboardText(text);
    expect(result.truncated).toBe(true);
    expect(result.text.length).toBe(MAX_CLIPBOARD_FRAME_CODE_POINTS);

    const emojiString = '🚀'.repeat(MAX_CLIPBOARD_FRAME_CODE_POINTS + 10);
    const emojiResult = boundClipboardText(emojiString);
    expect(emojiResult.truncated).toBe(true);
    expect(Array.from(emojiResult.text).length).toBe(MAX_CLIPBOARD_FRAME_CODE_POINTS);
  });

  it('computes UTF-8 bytes accurately', () => {
    expect(computeUtf8Bytes('abc')).toBe(3);
    expect(computeUtf8Bytes('ñ')).toBe(2);
    expect(computeUtf8Bytes('🚀')).toBe(4);
  });

  it('builds editor-copy frame with exact fields', () => {
    const frame = buildCopyFrame(
      'src/Main.java',
      { line: 2, character: 4 },
      { line: 3, character: 1 },
      'int x = 42;\nreturn x;',
    );

    expect(frame).toEqual({
      t: 'editor-copy',
      file: 'src/Main.java',
      range: {
        startLine: 3,
        startColumn: 5,
        endLine: 4,
        endColumn: 2,
      },
      text: 'int x = 42;\nreturn x;',
      truncated: false,
      characters: 21,
      lines: 2,
    });
  });

  it('builds editor-paste frame with exact fields', () => {
    const range = {
      startLine: 5,
      startColumn: 1,
      endLine: 5,
      endColumn: 10,
    };

    const frame = buildPasteFrame('src/Main.java', range, 'hello world', true, 'hello world');

    expect(frame).toEqual({
      t: 'editor-paste',
      file: 'src/Main.java',
      range,
      text: 'hello world',
      applied: true,
      originalBytes: 11,
    });
  });

  it('dispatches capture events to transport', async () => {
    const sent: EditorCaptureFrame[] = [];
    const transport = {
      capture: vi.fn((frame: unknown): Promise<void> => {
        sent.push(frame as EditorCaptureFrame);
        return Promise.resolve();
      }),
    };

    const capturer = createClipboardCapture(transport);

    await capturer.captureCopy(
      'src/App.java',
      { line: 0, character: 0 },
      { line: 0, character: 4 },
      'text',
    );

    expect(sent).toHaveLength(1);
    expect(sent[0]?.t).toBe('editor-copy');
    expect(sent[0]?.file).toBe('src/App.java');

    await capturer.capturePaste(
      'src/App.java',
      { startLine: 1, startColumn: 1, endLine: 1, endColumn: 5 },
      'pasteText',
      true,
    );

    expect(sent).toHaveLength(2);
    expect(sent[1]?.t).toBe('editor-paste');
    expect(sent[1]).toMatchObject({ t: 'editor-paste', applied: true });
  });
});
