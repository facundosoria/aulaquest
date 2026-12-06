import { describe, expect, it, vi } from 'vitest';
import { observeEditorInsertion, type InsertionModel, type ModelChange } from './insertion-capture';

function modelHarness() {
  let text = '';
  let listener: ((event: ModelChange) => void) | undefined;
  const model: InsertionModel = {
    uri: { scheme: 'vscode-vfs', path: '/workspace/src/App.java' },
    getValue: () => text,
    isAttachedToEditor: () => true,
    onDidChangeContent: (callback) => {
      listener = callback;
      return {
        dispose: () => {
          listener = undefined;
        },
      };
    },
  };
  return {
    model,
    change(inserted: string, extra: Partial<ModelChange> = {}) {
      text = inserted;
      listener?.({
        changes: [{ text: inserted, rangeOffset: 0, rangeLength: 0 }],
        isUndoing: false,
        isRedoing: false,
        isFlush: false,
        ...extra,
      });
    },
  };
}

describe('workbench editor insertion capture', () => {
  it('reports a large edit with the same bounded frame as the agent socket', async () => {
    const harness = modelHarness();
    const capture = vi.fn().mockResolvedValue(undefined);
    observeEditorInsertion(harness.model, {
      relativeFile: () => 'src/App.java',
      clipboardText: () => Promise.resolve(''),
      capture,
    });
    harness.change('x'.repeat(101));
    await vi.waitFor(() => {
      expect(capture).toHaveBeenCalledOnce();
    });
    expect(capture).toHaveBeenCalledWith({
      t: 'editor-insertion',
      file: 'src/App.java',
      text: 'x'.repeat(101),
      insertedChars: 101,
      insertedLines: 1,
    });
  });

  it('does not duplicate a shortcut paste already captured from the internal clipboard', async () => {
    const harness = modelHarness();
    const capture = vi.fn().mockResolvedValue(undefined);
    const pasted = 'p'.repeat(120);
    observeEditorInsertion(harness.model, {
      relativeFile: () => 'src/App.java',
      clipboardText: () => Promise.resolve(pasted),
      capture,
    });
    harness.change(pasted);
    await Promise.resolve();
    expect(capture).not.toHaveBeenCalled();
  });

  it('ignores small edits, undo, and model refreshes', async () => {
    const harness = modelHarness();
    const capture = vi.fn().mockResolvedValue(undefined);
    observeEditorInsertion(harness.model, {
      relativeFile: () => 'src/App.java',
      clipboardText: () => Promise.resolve(''),
      capture,
    });
    harness.change('tiny');
    harness.change('x'.repeat(120), { isUndoing: true });
    harness.change('x'.repeat(120), { isFlush: true });
    await Promise.resolve();
    expect(capture).not.toHaveBeenCalled();
  });
});
