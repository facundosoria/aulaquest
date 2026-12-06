import { describe, expect, it } from 'vitest';
import { STATUS_VIEW, statusView, type StatusFamily } from './status-tone';

const FAMILIES: readonly StatusFamily[] = ['done', 'running', 'attention', 'failed', 'idle'];

describe('status-tone', () => {
  it('defines a view for every family', () => {
    expect(Object.keys(STATUS_VIEW).sort()).toEqual([...FAMILIES].sort());
  });

  it('maps each family to its badge tone', () => {
    expect(statusView('done').tone).toBe('success');
    expect(statusView('running').tone).toBe('primary');
    expect(statusView('attention').tone).toBe('gold');
    expect(statusView('failed').tone).toBe('danger');
    expect(statusView('idle').tone).toBe('neutral');
  });

  it('uses the soft appearance except for idle, which is outline', () => {
    for (const family of FAMILIES) {
      expect(statusView(family).appearance).toBe(family === 'idle' ? 'outline' : 'soft');
    }
  });

  it('gives every family but idle an icon, so color is not the only signal', () => {
    for (const family of FAMILIES) {
      const { icon } = statusView(family);
      if (family === 'idle') {
        expect(icon).toBeNull();
      } else {
        expect(icon).toBeTruthy();
      }
    }
  });

  it('never uses a legacy tone or the deprecated solid appearance', () => {
    const legacy = ['cyan', 'magenta', 'green', 'red'];
    for (const family of FAMILIES) {
      const view = statusView(family);
      expect(legacy).not.toContain(view.tone);
      expect(view.appearance).not.toBe('solid' as never);
    }
  });

  it('maps each family to a distinct status label tone, with idle as null', () => {
    expect(statusView('done').labelTone).toBe('success');
    expect(statusView('running').labelTone).toBe('info');
    expect(statusView('attention').labelTone).toBe('warning');
    expect(statusView('failed').labelTone).toBe('danger');
    expect(statusView('idle').labelTone).toBeNull();
  });
});
