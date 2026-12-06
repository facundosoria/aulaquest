import { describe, expect, it } from 'vitest';
import {
  PREVIEW_PERMISSIONS,
  isAllowedPreviewNavigationUrl,
  isAllowedPreviewUrl,
} from './preview-policy';

const ORIGIN = 'http://127.0.0.1:8444';

describe('isAllowedPreviewUrl', () => {
  it('allows the preview origin over http and websocket only', () => {
    for (const url of [
      'http://127.0.0.1:8444/',
      'http://127.0.0.1:8444/index.html',
      'ws://127.0.0.1:8444/ws',
    ]) {
      expect(isAllowedPreviewUrl(url, ORIGIN), url).toBe(true);
    }
  });

  it('rejects inline schemes (data:, blob:, about:, devtools:) for requests', () => {
    for (const url of [
      'data:image/png;base64,AAAA',
      'blob:http://127.0.0.1:8444/3b6f',
      'about:blank',
      'devtools://devtools/bundled/inspector.html',
    ]) {
      expect(isAllowedPreviewUrl(url, ORIGIN), url).toBe(false);
    }
  });

  it('refuses other hosts, other ports, other schemes and garbage', () => {
    for (const url of [
      'https://example.com/',
      'http://127.0.0.1:9000/',
      'http://localhost:8444/',
      'http://127.0.0.1/',
      'https://127.0.0.1:8444/',
      'wss://127.0.0.1:8444/',
      'file:///C:/Windows/win.ini',
      'ftp://127.0.0.1:8444/',
      'not a url',
      '',
    ]) {
      expect(isAllowedPreviewUrl(url, ORIGIN), url).toBe(false);
    }
  });

  it('grants no permissions (empty set)', () => {
    expect([...PREVIEW_PERMISSIONS].sort()).toEqual([]);
  });
});

describe('isAllowedPreviewNavigationUrl', () => {
  it('allows only the preview origin over http and ws', () => {
    expect(isAllowedPreviewNavigationUrl('http://127.0.0.1:8444/app', ORIGIN)).toBe(true);
    expect(isAllowedPreviewNavigationUrl('ws://127.0.0.1:8444/ws', ORIGIN)).toBe(true);
    for (const url of [
      'https://example.com/',
      'http://127.0.0.1:9000/',
      'https://127.0.0.1:8444/',
      'file:///C:/Windows/win.ini',
      'not a url',
    ]) {
      expect(isAllowedPreviewNavigationUrl(url, ORIGIN), url).toBe(false);
    }
  });

  it('rejects inline schemes for navigations', () => {
    for (const url of [
      'data:text/html,<script>1</script>',
      'blob:http://127.0.0.1:8444/3b6f',
      'about:blank',
      'devtools://devtools/bundled/inspector.html',
    ]) {
      expect(isAllowedPreviewNavigationUrl(url, ORIGIN), url).toBe(false);
    }
  });
});
