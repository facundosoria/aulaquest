import { describe, expect, it } from 'vitest';
import {
  AI_CLIENT_EVENT_TYPES,
  AI_EVENTS_CONSENT_VERSION,
  consentCoversAiEvents,
  parseRunLauncher,
} from './ai-events';
import { INSERTION_CONSENT_VERSION, consentCoversInsertion } from './editor-insertion';

describe('consent v6 gating of the AI client events', () => {
  it('is covered from version 6 on, and never by version 5, legacy labels or absence', () => {
    expect(AI_EVENTS_CONSENT_VERSION).toBe(6);
    expect(consentCoversAiEvents('4')).toBe(false);
    expect(consentCoversAiEvents('5')).toBe(false);
    expect(consentCoversAiEvents('6')).toBe(true);
    expect(consentCoversAiEvents('7')).toBe(true);
    for (const value of [undefined, '', '2026-1', 'six', '-6', '6.0']) {
      expect(consentCoversAiEvents(value), String(value)).toBe(false);
    }
  });

  it('does not change insertion capture for sessions paired under version 4', () => {
    expect(INSERTION_CONSENT_VERSION).toBe(4);
    expect(consentCoversInsertion('4')).toBe(true);
  });

  it('names the four client event types of contract 3.8', () => {
    expect(AI_CLIENT_EVENT_TYPES).toEqual([
      'IDE_AI_SETTINGS_CHANGED',
      'AGENT_EDIT_REVERTED',
      'AGENT_EDIT_PROPOSED',
      'AGENT_EDIT_RESOLVED',
    ]);
  });
});

describe('parseRunLauncher', () => {
  it('reads STUDENT and AGENT and defaults everything else to STUDENT', () => {
    expect(parseRunLauncher('AGENT')).toBe('AGENT');
    expect(parseRunLauncher('STUDENT')).toBe('STUDENT');
    expect(parseRunLauncher(undefined)).toBe('STUDENT');
    expect(parseRunLauncher('agent')).toBe('STUDENT');
  });
});
