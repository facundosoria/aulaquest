import { describe, expect, it } from 'vitest';
import { atmosphereBlendAt } from './atmosphere-cycle';

const localTime = (hour: number, minute = 0): Date => new Date(2026, 0, 15, hour, minute);

describe('atmosphereBlendAt', () => {
  it('keeps the day palette steady before its transition hour', () => {
    expect(atmosphereBlendAt(localTime(16, 59))).toEqual({
      from: 'day',
      to: 'day',
      progress: 0,
    });
  });

  it('starts transitions at 17:00 and finishes them exactly at the next phase', () => {
    expect(atmosphereBlendAt(localTime(17))).toEqual({
      from: 'day',
      to: 'sunset',
      progress: 0,
    });
    expect(atmosphereBlendAt(localTime(18))).toEqual({
      from: 'sunset',
      to: 'sunset',
      progress: 0,
    });
    expect(atmosphereBlendAt(localTime(21))).toEqual({
      from: 'night',
      to: 'night',
      progress: 0,
    });
  });

  it('blends day into sunset over the hour before 18:00', () => {
    expect(atmosphereBlendAt(localTime(17, 30))).toEqual({
      from: 'day',
      to: 'sunset',
      progress: 0.5,
    });
  });

  it('blends sunset into night over the hour before 21:00', () => {
    expect(atmosphereBlendAt(localTime(20, 30))).toEqual({
      from: 'sunset',
      to: 'night',
      progress: 0.5,
    });
  });

  it('blends night into day over the hour before 07:00', () => {
    expect(atmosphereBlendAt(localTime(6, 30))).toEqual({
      from: 'night',
      to: 'day',
      progress: 0.5,
    });
  });

  it('uses stable presets rather than blends when reduced motion is requested', () => {
    expect(atmosphereBlendAt(localTime(17, 30), true)).toEqual({
      from: 'day',
      to: 'day',
      progress: 0,
    });
    expect(atmosphereBlendAt(localTime(20, 30), true)).toEqual({
      from: 'sunset',
      to: 'sunset',
      progress: 0,
    });
  });
});
