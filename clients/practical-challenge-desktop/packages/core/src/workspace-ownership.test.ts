import { describe, expect, it } from 'vitest';
import { attemptLabels, sessionLabels } from './labels';
import { workspaceVolumeLabels } from './session-resource-cleaner';
import { isVolumeUsableBy } from './workspace-ownership';

describe('isVolumeUsableBy (the widened mount ownership rule, DSK-017)', () => {
  it('accepts a volume of the same session, as before', () => {
    expect(isVolumeUsableBy(sessionLabels('s1'), sessionLabels('s1'))).toBe(true);
  });

  it('refuses a volume of another session that carries no attempt', () => {
    expect(isVolumeUsableBy(sessionLabels('s1'), sessionLabels('s2'))).toBe(false);
  });

  it('accepts the workspace volume of the same attempt created by an earlier session', () => {
    const volume = workspaceVolumeLabels('s1', 'a-77');
    expect(isVolumeUsableBy(volume, attemptLabels('s2', 'a-77'))).toBe(true);
  });

  it('refuses the workspace volume of another attempt', () => {
    const volume = workspaceVolumeLabels('s1', 'a-77');
    expect(isVolumeUsableBy(volume, attemptLabels('s2', 'a-78'))).toBe(false);
  });

  it('refuses a volume that is not a workspace volume even when the attempt matches', () => {
    const volume = attemptLabels('s1', 'a-77');
    expect(isVolumeUsableBy(volume, attemptLabels('s2', 'a-77'))).toBe(false);
  });

  it('refuses when the owner carries no attempt label, whatever the volume says', () => {
    const volume = workspaceVolumeLabels('s1', 'a-77');
    expect(isVolumeUsableBy(volume, sessionLabels('s2'))).toBe(false);
  });

  it('refuses a blank attempt on both sides', () => {
    const volume = { 'tpi.session': 's1', 'tpi.role': 'workspace', 'tpi.attempt': ' ' };
    expect(isVolumeUsableBy(volume, { 'tpi.session': 's2', 'tpi.attempt': ' ' })).toBe(false);
  });

  it('refuses when neither side carries a session', () => {
    expect(isVolumeUsableBy({}, {})).toBe(false);
  });
});
