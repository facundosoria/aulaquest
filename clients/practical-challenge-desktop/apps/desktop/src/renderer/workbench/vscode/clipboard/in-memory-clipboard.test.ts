import { describe, it, expect, beforeEach } from 'vitest';
import { URI } from '@codingame/monaco-vscode-api/vscode/vs/base/common/uri';
import { InMemoryClipboardService, getSharedInMemoryClipboard } from './in-memory-clipboard';
import { MAX_CLIPBOARD_FRAME_CODE_POINTS } from '../../editor/clipboard-capture';

describe('InMemoryClipboardService', () => {
  let clipboard: InMemoryClipboardService;

  beforeEach(() => {
    clipboard = new InMemoryClipboardService();
  });

  it('reads and writes text in memory without touching external APIs', async () => {
    await clipboard.writeText('hello world');
    expect(await clipboard.readText()).toBe('hello world');
  });

  it('clamps written text to MAX_CLIPBOARD_FRAME_CODE_POINTS without corrupting emojis', async () => {
    const emojiStr = '🚀'.repeat(MAX_CLIPBOARD_FRAME_CODE_POINTS + 10);
    await clipboard.writeText(emojiStr);
    const read = await clipboard.readText();
    expect(Array.from(read).length).toBe(MAX_CLIPBOARD_FRAME_CODE_POINTS);
    expect(read).toBe('🚀'.repeat(MAX_CLIPBOARD_FRAME_CODE_POINTS));
  });

  it('handles findText', async () => {
    expect(await clipboard.readFindText()).toBe('');
    await clipboard.writeFindText('search query');
    expect(await clipboard.readFindText()).toBe('search query');
  });

  it('handles resources', async () => {
    expect(await clipboard.hasResources()).toBe(false);
    expect(await clipboard.readResources()).toEqual([]);

    const uri1 = URI.parse('tpi:/workspace/file1.txt');
    const uri2 = URI.parse('tpi:/workspace/file2.txt');
    await clipboard.writeResources([uri1, uri2]);

    expect(await clipboard.hasResources()).toBe(true);
    expect(await clipboard.readResources()).toEqual([uri1, uri2]);
  });

  it('handles readImage returning empty Uint8Array', async () => {
    const img = await clipboard.readImage();
    expect(img).toBeInstanceOf(Uint8Array);
    expect(img.byteLength).toBe(0);
  });

  it('clears internal state', async () => {
    await clipboard.writeText('sample');
    await clipboard.writeFindText('find');
    await clipboard.writeResources([URI.parse('tpi:/workspace/a.txt')]);

    clipboard.clearInternalState();

    expect(await clipboard.readText()).toBe('');
    expect(await clipboard.readFindText()).toBe('');
    expect(await clipboard.hasResources()).toBe(false);
  });

  it('shared singleton returns same instance', () => {
    const s1 = getSharedInMemoryClipboard();
    const s2 = getSharedInMemoryClipboard();
    expect(s1).toBe(s2);
  });

  it('triggers paste through registered handler', async () => {
    let pasteTriggered = false;
    clipboard.setPasteTriggerHandler(() => {
      pasteTriggered = true;
    });

    await clipboard.triggerPaste();
    expect(pasteTriggered).toBe(true);
  });
});
