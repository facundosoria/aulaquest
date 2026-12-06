import {
  CEILING_CRITICAL_PCT,
  CEILING_EXCEEDED_PCT,
  CEILING_WARNING_PCT,
  FULL_BAR,
  barValueOf,
  ceilingLevelOf,
} from './ceiling-level';

describe('thresholds of the monthly ceiling', () => {
  it('warns from 70 %, turns critical from 90 % and is exceeded from 100 %', () => {
    // GIVEN the thresholds the Backoffice agreed on
    // WHEN they are read
    // THEN
    expect(CEILING_WARNING_PCT).toBe(70);
    expect(CEILING_CRITICAL_PCT).toBe(90);
    expect(CEILING_EXCEEDED_PCT).toBe(100);
  });

  it('has a full bar of 100, the usage at which the ceiling is spent, in one place', () => {
    // GIVEN the bar a component draws and the level that says the ceiling is spent
    // WHEN both read the same value
    // THEN the full bar is the exceeded threshold, so it cannot drift from it
    expect(FULL_BAR).toBe(100);
    expect(FULL_BAR).toBe(CEILING_EXCEEDED_PCT);
  });
});

describe('ceilingLevelOf', () => {
  it('is ok below 70 %', () => {
    // GIVEN usage under the warning threshold
    // WHEN the level is read
    // THEN
    expect(ceilingLevelOf('0.00')).toBe('ok');
    expect(ceilingLevelOf('25.50')).toBe('ok');
    expect(ceilingLevelOf('69.99')).toBe('ok');
  });

  it('warns from exactly 70 % up to 89.99 %', () => {
    // GIVEN usage on and above the warning border
    // WHEN
    // THEN
    expect(ceilingLevelOf('70.00')).toBe('warning');
    expect(ceilingLevelOf('80')).toBe('warning');
    expect(ceilingLevelOf('89.99')).toBe('warning');
  });

  it('is critical from exactly 90 % while the ceiling still holds', () => {
    // GIVEN usage on and above the critical border, under the ceiling
    // WHEN the level is read
    // THEN
    expect(ceilingLevelOf('90.00')).toBe('critical');
    expect(ceilingLevelOf('99.99')).toBe('critical');
  });

  it('is exceeded from exactly 100 %, when the ceiling is reached or passed', () => {
    // GIVEN usage that spent the whole ceiling or went over it
    // WHEN the level is read
    // THEN it says so, instead of saying the ceiling is about to run out
    expect(ceilingLevelOf('100.00')).toBe('exceeded');
    expect(ceilingLevelOf('135.40')).toBe('exceeded');
  });

  it('is unknown when the service sends no usable percentage', () => {
    // GIVEN nothing, or text that is not a number
    // WHEN
    // THEN
    expect(ceilingLevelOf(null)).toBe('unknown');
    expect(ceilingLevelOf(undefined)).toBe('unknown');
    expect(ceilingLevelOf('')).toBe('unknown');
    expect(ceilingLevelOf('n/a')).toBe('unknown');
  });

  it('is unknown when the percentage is negative, since a usage cannot be below zero', () => {
    // GIVEN an anomaly of the service: a negative percentage
    // WHEN the level is read
    // THEN it is not shown as normal usage
    expect(ceilingLevelOf('-5.00')).toBe('unknown');
    expect(ceilingLevelOf('-0.01')).toBe('unknown');
  });
});

describe('barValueOf', () => {
  it('draws the usage as sent, up to the full bar', () => {
    // GIVEN usage inside the ceiling
    // WHEN the bar is filled
    // THEN
    expect(barValueOf('0.00')).toBe(0);
    expect(barValueOf('42.50')).toBe(42.5);
    expect(barValueOf('100.00')).toBe(100);
  });

  it('never overflows the bar when the ceiling is exceeded', () => {
    // GIVEN usage over the ceiling
    // WHEN
    // THEN
    expect(barValueOf('135.40')).toBe(100);
  });

  it('draws an empty bar when there is no usable percentage', () => {
    // GIVEN no usable value, or a negative one
    // WHEN
    // THEN
    expect(barValueOf(null)).toBe(0);
    expect(barValueOf('n/a')).toBe(0);
    expect(barValueOf('-5.00')).toBe(0);
  });
});
