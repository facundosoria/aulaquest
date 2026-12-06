import { describe, expect, it } from 'vitest';
import type { IdeHandle } from '@tpi/core';
import { createVmEditor } from './vm-editor';

const handle: IdeHandle = {
  sessionId: 'session-vm',
  containerId: '',
  url: '',
  port: 0,
  secret: 'must-not-be-used',
  runtime: 'vm',
  vmId: 'vm-session-vm',
};

describe('createVmEditor', () => {
  it('accepts a VM handle without opening a URL or an external window', async () => {
    const editor = createVmEditor();

    await expect(editor.open(handle)).resolves.toBeUndefined();
    expect(() => {
      editor.close();
    }).not.toThrow();
  });
});
