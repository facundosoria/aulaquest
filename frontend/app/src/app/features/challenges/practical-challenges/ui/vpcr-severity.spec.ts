import { describe, expect, it } from 'vitest';

import { vpcrSeverityLabelKey, vpcrSeverityTone } from './vpcr-severity';

describe('vpcr severity presentation', () => {
  it('gives each level its tone, the same on every screen', () => {
    expect(vpcrSeverityTone('BLOCKER')).toBe('danger');
    expect(vpcrSeverityTone('MAJOR')).toBe('gold');
    expect(vpcrSeverityTone('MINOR')).toBe('secondary');
    expect(vpcrSeverityTone('SUGGESTION')).toBe('neutral');
  });

  it('treats a comment the service returns without a severity as neutral', () => {
    expect(vpcrSeverityTone(null)).toBe('neutral');
    expect(vpcrSeverityTone(undefined)).toBe('neutral');
  });

  it('builds the translation key of the level', () => {
    expect(vpcrSeverityLabelKey('BLOCKER')).toBe('vpcr.severityBlocker');
    expect(vpcrSeverityLabelKey('SUGGESTION')).toBe('vpcr.severitySuggestion');
  });

  it('falls back to the plain label when there is no level to name', () => {
    expect(vpcrSeverityLabelKey(null)).toBe('vpcr.severity');
  });
});
