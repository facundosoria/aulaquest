import { describe, expect, it } from 'vitest';
import { appInfoOf, openWebOutcome } from './app-info';

describe('appInfoOf (C5)', () => {
  it('in a container the web page cannot be opened, so links are shown to copy', () => {
    expect(appInfoOf({ flavour: 'container', secretStore: 'volume' }).webLinks).toBe('copy');
    expect(appInfoOf({ flavour: 'container-demo', secretStore: 'volume' }).webLinks).toBe('copy');
    expect(appInfoOf({ flavour: 'packaged' }).webLinks).toBe('browser');
    expect(appInfoOf({ flavour: 'development' }).webLinks).toBe('browser');
  });

  it('forces copy links when the app runs for a browser, whatever the flavour', () => {
    expect(appInfoOf({ flavour: 'packaged', forceCopyLinks: true }).webLinks).toBe('copy');
    expect(appInfoOf({ flavour: 'development', forceCopyLinks: true }).webLinks).toBe('copy');
    expect(appInfoOf({ flavour: 'container', forceCopyLinks: true }).webLinks).toBe('copy');
  });

  it('keeps the flavour default when the override is absent or false', () => {
    expect(appInfoOf({ flavour: 'packaged', forceCopyLinks: false }).webLinks).toBe('browser');
    expect(appInfoOf({ flavour: 'development' }).webLinks).toBe('browser');
  });

  it('says when the session secrets live unencrypted in the volume', () => {
    expect(appInfoOf({ flavour: 'container', secretStore: 'volume' }).secretStorage).toBe(
      'unencrypted-volume',
    );
    expect(appInfoOf({ flavour: 'development', secretStore: 'volume' }).secretStorage).toBe(
      'unencrypted-volume',
    );
    expect(appInfoOf({ flavour: 'packaged' }).secretStorage).toBe('system');
  });
});

describe('openWebOutcome (C5)', () => {
  const url = 'https://tpi.example/assessment';

  it('opens the browser where there is one', async () => {
    const opened: string[] = [];
    const outcome = await openWebOutcome('browser', url, (u) => {
      opened.push(u);
      return Promise.resolve();
    });
    expect(outcome).toEqual({ kind: 'opened' });
    expect(opened).toEqual([url]);
  });

  it('in a container hands the configured URL back to show and copy, opening nothing', async () => {
    const opened: string[] = [];
    const outcome = await openWebOutcome('copy', url, (u) => {
      opened.push(u);
      return Promise.resolve();
    });
    expect(outcome).toEqual({ kind: 'copy', url });
    expect(opened).toEqual([]);
  });

  it('in web mode a desktop flavour still answers copy and never opens the server host browser', async () => {
    const opened: string[] = [];
    const info = appInfoOf({ flavour: 'packaged', forceCopyLinks: true });
    const outcome = await openWebOutcome(info.webLinks, url, (u) => {
      opened.push(u);
      return Promise.resolve();
    });
    expect(outcome).toEqual({ kind: 'copy', url });
    expect(opened).toEqual([]);
  });
});
