import { describe, expect, it } from 'vitest';
import { GIB, allRequirementsPassed, evaluateThresholds, type RequirementsReport } from '@tpi/core';
import { createRequirementsGate } from './requirements-gate';

const report = (passed: boolean): RequirementsReport => ({
  checks: [],
  passed,
  system: { os: 'linux' },
});

describe('createRequirementsGate', () => {
  it('refuses to pass before any checks ran', () => {
    expect(() => {
      createRequirementsGate().assertPassed();
    }).toThrow(/before starting/);
  });

  it('passes after a green run and keeps the last report', () => {
    const gate = createRequirementsGate();
    gate.record(report(true));
    expect(() => {
      gate.assertPassed();
    }).not.toThrow();
    gate.record(report(false));
    expect(() => {
      gate.assertPassed();
    }).toThrow(/did not pass/);
  });

  it('tells whether the last run passed, for the setup gate', () => {
    const gate = createRequirementsGate();
    expect(gate.isPassed()).toBe(false);
    gate.record(report(true));
    expect(gate.isPassed()).toBe(true);
    gate.record(report(false));
    expect(gate.isPassed()).toBe(false);
  });

  it('exposes the last report for the diagnostics', () => {
    const gate = createRequirementsGate();
    expect(gate.report()).toBeUndefined();
    const last = report(false);
    gate.record(report(true));
    gate.record(last);
    expect(gate.report()).toBe(last);
  });

  it('treats a warned disk as passed: warning never closes the gate', () => {
    const checks = evaluateThresholds({
      totalRamBytes: 16 * GIB,
      freeDiskBytes: 10 * GIB,
      dockerRunning: true,
      dockerVersion: '27.1.0',
      wsl2: 'ok',
    });
    expect(checks.find((check) => check.id === 'disk')?.status).toBe('warn');
    const gate = createRequirementsGate();
    gate.record({
      checks,
      passed: allRequirementsPassed(checks),
      system: { os: 'linux' },
    });
    expect(gate.isPassed()).toBe(true);
    expect(() => {
      gate.assertPassed();
    }).not.toThrow();
  });
});
