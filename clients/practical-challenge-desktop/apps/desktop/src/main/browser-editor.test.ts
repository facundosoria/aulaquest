import type { IdeHandle } from '@tpi/core';
import { PortError } from '@tpi/core';
import { describe, expect, it, vi } from 'vitest';
import { createBrowserEditor } from './browser-editor';

const handle: IdeHandle = {
  sessionId: 's1',
  containerId: 'c1',
  url: 'http://127.0.0.1:51234/',
  port: 51234,
  secret: 'per-session-secret',
};

function setup(
  login = vi.fn().mockResolvedValue({ name: 'code-server-session', value: 'abc123' }),
) {
  return { login, editor: createBrowserEditor({ login }) };
}

describe('createBrowserEditor', () => {
  it('has no editor before open', async () => {
    const { editor, login } = setup();

    expect(editor.current()).toBeUndefined();
    await expect(editor.prepareLogin()).resolves.toBeUndefined();
    expect(login).not.toHaveBeenCalled();
  });

  it('records the handle on open without logging in', async () => {
    const { editor, login } = setup();

    await editor.open(handle);

    expect(editor.current()).toEqual({ url: handle.url });
    expect(login).not.toHaveBeenCalled();
  });

  it('never exposes the secret through current()', async () => {
    const { editor } = setup();
    await editor.open(handle);

    expect(JSON.stringify(editor.current())).not.toContain(handle.secret);
  });

  it('logs in server-side and builds an HttpOnly Lax cookie', async () => {
    const { editor, login } = setup();
    await editor.open(handle);

    const prepared = await editor.prepareLogin();

    expect(login).toHaveBeenCalledWith(handle.url, handle.secret);
    expect(prepared).toEqual({
      url: handle.url,
      setCookie: 'code-server-session=abc123; Path=/; SameSite=Lax; HttpOnly',
    });
  });

  it('logs in again on every call so an expired cookie is renewed', async () => {
    const { editor, login } = setup();
    await editor.open(handle);

    await editor.prepareLogin();
    await editor.prepareLogin();

    expect(login).toHaveBeenCalledTimes(2);
  });

  it('forgets the handle on close', async () => {
    const { editor } = setup();
    await editor.open(handle);

    editor.close();

    expect(editor.current()).toBeUndefined();
    await expect(editor.prepareLogin()).resolves.toBeUndefined();
  });

  it('replaces the previous handle when opened again', async () => {
    const { editor, login } = setup();
    await editor.open(handle);
    await editor.open({ ...handle, url: 'http://127.0.0.1:60000/', port: 60000, secret: 'other' });

    await editor.prepareLogin();

    expect(editor.current()).toEqual({ url: 'http://127.0.0.1:60000/' });
    expect(login).toHaveBeenCalledWith('http://127.0.0.1:60000/', 'other');
  });

  it('returns undefined when the login fails, without leaking the secret', async () => {
    const login = vi.fn().mockRejectedValue(new PortError('denied', 'The editor rejected it.'));
    const { editor } = setup(login);
    await editor.open(handle);

    await expect(editor.prepareLogin()).resolves.toBeUndefined();
  });

  it('returns undefined when the editor was closed while the login was in flight', async () => {
    let release: (value: { name: string; value: string }) => void = () => undefined;
    const login = vi.fn().mockReturnValue(
      new Promise((resolve) => {
        release = resolve;
      }),
    );
    const { editor } = setup(login);
    await editor.open(handle);

    const pending = editor.prepareLogin();
    editor.close();
    release({ name: 'code-server-session', value: 'late' });

    await expect(pending).resolves.toBeUndefined();
  });

  it('refuses a cookie value that could inject extra attributes', async () => {
    const login = vi.fn().mockResolvedValue({ name: 'code-server-session', value: 'a; Path=/x' });
    const { editor } = setup(login);
    await editor.open(handle);

    await expect(editor.prepareLogin()).resolves.toBeUndefined();
  });
});
