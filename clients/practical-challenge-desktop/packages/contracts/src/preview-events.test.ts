import { describe, expect, it } from 'vitest';
import {
  BROWSER_CONSOLE_LOG,
  BROWSER_CONSOLE_SUMMARY,
  DEVTOOLS_CLOSED,
  DEVTOOLS_OPENED,
  PREVIEW_CONSENT_VERSION,
  PREVIEW_CONSOLE_LOG_CONSENT_VERSION,
  PREVIEW_CONSOLE_LOG_LEVELS,
  PREVIEW_CONSOLE_LOG_MAX_ENTRIES,
  PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS,
  PREVIEW_CONSOLE_MAX_ERRORS,
  PREVIEW_CONSOLE_MAX_MESSAGE_CHARS,
  PREVIEW_EGRESS_ORIGIN,
  PREVIEW_WINDOW_CLOSED,
  PREVIEW_WINDOW_OPENED,
  consentCoversConsoleLog,
  consentCoversPreview,
} from './preview-events';

describe('preview event contract', () => {
  it('names the types the backend catalogs', () => {
    expect([
      PREVIEW_WINDOW_OPENED,
      PREVIEW_WINDOW_CLOSED,
      DEVTOOLS_OPENED,
      DEVTOOLS_CLOSED,
      BROWSER_CONSOLE_SUMMARY,
    ]).toEqual([
      'PREVIEW_WINDOW_OPENED',
      'PREVIEW_WINDOW_CLOSED',
      'DEVTOOLS_OPENED',
      'DEVTOOLS_CLOSED',
      'BROWSER_CONSOLE_SUMMARY',
    ]);
    expect(PREVIEW_EGRESS_ORIGIN).toBe('PREVIEW');
  });

  it('keeps the bounds the backend validates', () => {
    expect(PREVIEW_CONSOLE_MAX_ERRORS).toBe(5);
    expect(PREVIEW_CONSOLE_MAX_MESSAGE_CHARS).toBe(200);
    expect(PREVIEW_CONSENT_VERSION).toBe(3);
  });
});

describe('consentCoversPreview', () => {
  it.each([
    ['3', true],
    ['4', true],
    ['10', true],
    ['2', false],
    ['1', false],
    ['2026-1', false],
    ['', false],
    ['3.0', false],
    ['03x', false],
    [undefined, false],
  ])('%s -> %s', (version, expected) => {
    expect(consentCoversPreview(version)).toBe(expected);
  });
});

describe('console log contract', () => {
  it('names the type and keeps the bounds the backend validates', () => {
    expect(BROWSER_CONSOLE_LOG).toBe('BROWSER_CONSOLE_LOG');
    expect(PREVIEW_CONSOLE_LOG_MAX_ENTRIES).toBe(20);
    expect(PREVIEW_CONSOLE_LOG_MAX_MESSAGE_CHARS).toBe(300);
    expect(PREVIEW_CONSOLE_LOG_LEVELS).toEqual(['log', 'info', 'warn', 'error', 'debug']);
    expect(PREVIEW_CONSOLE_LOG_CONSENT_VERSION).toBe(5);
  });

  it('is covered only by consent version 5 or later', () => {
    expect(consentCoversConsoleLog('5')).toBe(true);
    expect(consentCoversConsoleLog('6')).toBe(true);
    expect(consentCoversConsoleLog('4')).toBe(false);
    expect(consentCoversConsoleLog('3')).toBe(false);
    expect(consentCoversConsoleLog(undefined)).toBe(false);
    expect(consentCoversConsoleLog('2026-1')).toBe(false);
    expect(consentCoversConsoleLog('')).toBe(false);
  });
});
