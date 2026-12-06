import { afterEach, describe, expect, it, vi } from 'vitest';
import { registerEditorSaver, saveOpenEditors } from './editor-saver';

let unregister: (() => void) | undefined;
afterEach(() => {
  unregister?.();
  unregister = undefined;
});

describe('saveOpenEditors', () => {
  it('has nothing to save while no workbench is mounted', () => {
    expect(saveOpenEditors()).toBeUndefined();
  });

  it('saves the editors of the mounted workbench', async () => {
    const saver = vi.fn(() => Promise.resolve());
    unregister = registerEditorSaver(saver);

    await saveOpenEditors();

    expect(saver).toHaveBeenCalledTimes(1);
  });

  it('lets the action go on when the save fails', async () => {
    unregister = registerEditorSaver(() => Promise.reject(new Error('disk full')));

    await expect(saveOpenEditors()).resolves.toBeUndefined();
  });

  it('stops saving once the workbench that registered goes away', () => {
    registerEditorSaver(() => Promise.resolve())();

    expect(saveOpenEditors()).toBeUndefined();
  });
});
