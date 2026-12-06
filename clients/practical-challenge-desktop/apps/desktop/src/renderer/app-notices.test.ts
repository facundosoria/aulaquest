import { describe, expect, it } from 'vitest';
import { planWeblinkCopy, storageBanner, storageBannerText, webLinkPanel } from './app-notices';

describe('storageBanner (C5)', () => {
  it('explains in one line that the session is stored unencrypted in the Docker volume', () => {
    expect(storageBanner({ secretStorage: 'unencrypted-volume', webLinks: 'copy' })).toBe(
      storageBannerText(),
    );
    expect(storageBannerText()).toMatch(/sin cifrar/);
    // The volume name is chosen by the docker command, which the app cannot see: no name here.
    expect(storageBannerText()).toMatch(/volumen de datos Docker/);
    expect(storageBannerText()).not.toMatch(/tpi-desktop-data/);
    expect(storageBannerText()).not.toContain('\n');
  });

  it('shows nothing when the system protects the secrets', () => {
    expect(storageBanner({ secretStorage: 'system', webLinks: 'browser' })).toBeUndefined();
  });
});

describe('webLinkPanel (C5)', () => {
  it('shows the address to open in the browser when the app cannot open it', () => {
    const panel = webLinkPanel({ kind: 'copy', url: 'https://tpi.example/a' });
    expect(panel).toEqual({
      text: 'Abrí esta dirección en tu navegador de Windows:',
      url: 'https://tpi.example/a',
    });
  });

  it('does not name Windows when the page itself is the browser (web mode)', () => {
    const panel = webLinkPanel({ kind: 'copy', url: 'https://tpi.example/a' }, true);
    expect(panel).toEqual({
      text: 'Abrí esta dirección en tu navegador:',
      url: 'https://tpi.example/a',
    });
  });

  it('shows nothing when the browser opened', () => {
    expect(webLinkPanel({ kind: 'opened' })).toBeUndefined();
  });
});

describe('planWeblinkCopy', () => {
  it('copies the shown address', () => {
    expect(planWeblinkCopy('http://127.0.0.1:8080/?t=abc')).toEqual({
      action: 'copy',
      text: 'http://127.0.0.1:8080/?t=abc',
    });
  });

  it.each([null, undefined, '', '   ', '\n\t'])(
    'asks the student to select the address by hand for %j',
    (value) => {
      expect(planWeblinkCopy(value)).toEqual({ action: 'select-manually' });
    },
  );
});
