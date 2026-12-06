import { describe, expect, it } from 'vitest';
import {
  EDITOR_PERMISSIONS,
  isAllowedEditorNavigationUrl,
  isAllowedEditorUrl,
} from './editor-policy';

const ORIGIN = 'http://127.0.0.1:8443';

describe('isAllowedEditorUrl', () => {
  it('allows the editor origin over http and websocket, and inline schemes', () => {
    for (const url of [
      'http://127.0.0.1:8443/',
      'http://127.0.0.1:8443/stable-abc/static/out/main.js?x=1',
      'ws://127.0.0.1:8443/stable-abc/vscode',
      'data:image/png;base64,AAAA',
      'blob:http://127.0.0.1:8443/3b6f',
      'about:blank',
    ]) {
      expect(isAllowedEditorUrl(url, ORIGIN), url).toBe(true);
    }
  });

  it('refuses other hosts, other ports, other schemes and garbage', () => {
    for (const url of [
      'https://example.com/',
      'http://127.0.0.1:9000/',
      'http://localhost:8443/',
      'http://127.0.0.1/',
      'https://127.0.0.1:8443/',
      'wss://127.0.0.1:8443/',
      'file:///C:/Windows/win.ini',
      'ftp://127.0.0.1:8443/',
      'not a url',
      '',
    ]) {
      expect(isAllowedEditorUrl(url, ORIGIN), url).toBe(false);
    }
  });

  it('only grants clipboard permissions', () => {
    expect([...EDITOR_PERMISSIONS].sort()).toEqual(['clipboard-read', 'clipboard-sanitized-write']);
  });
});

describe('isAllowedEditorNavigationUrl', () => {
  it('allows only the editor origin', () => {
    expect(isAllowedEditorNavigationUrl('http://127.0.0.1:8443/stable-abc/', ORIGIN)).toBe(true);
    for (const url of [
      'https://example.com/',
      'http://127.0.0.1:9000/',
      'https://127.0.0.1:8443/',
      'file:///C:/Windows/win.ini',
      'not a url',
    ]) {
      expect(isAllowedEditorNavigationUrl(url, ORIGIN), url).toBe(false);
    }
  });

  it('refuses inline schemes even though requests may use them', () => {
    for (const url of [
      'data:text/html,<script>1</script>',
      'blob:http://127.0.0.1:8443/3b6f',
      'about:blank',
      'devtools://devtools/bundled/inspector.html',
    ]) {
      expect(isAllowedEditorNavigationUrl(url, ORIGIN), url).toBe(false);
      expect(isAllowedEditorUrl(url, ORIGIN), url).toBe(true);
    }
  });
});
