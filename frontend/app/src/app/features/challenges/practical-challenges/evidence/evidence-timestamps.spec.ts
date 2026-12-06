import {
  formatEvidenceTick,
  formatEvidenceTime,
  formatEvidenceTimestamp,
} from './evidence-timestamps';

describe('evidence timestamps', () => {
  const formatter = {
    dateTime: (value: string): string => `date-time:${value}`,
    time: (value: string): string => `time:${value}`,
    timeWithSeconds: (value: string): string => `time-with-seconds:${value}`,
  };

  it('formats an instant with the active regional date-time settings', () => {
    const value = '2026-01-01T10:00:00Z';

    expect(formatEvidenceTimestamp(value, formatter)).toBe(`date-time:${value}`);
  });

  it('falls back to a placeholder when there is nothing to format', () => {
    expect(formatEvidenceTimestamp(null, formatter)).toBe('?');
    expect(formatEvidenceTimestamp(undefined, formatter)).toBe('?');
    expect(formatEvidenceTimestamp('', formatter)).toBe('?');
  });

  it('formats a trail time with seconds and a chart tick as a time', () => {
    const value = '2026-01-01T10:00:00Z';

    expect(formatEvidenceTime(value, formatter)).toBe(`time-with-seconds:${value}`);
    expect(formatEvidenceTick(value, formatter)).toBe(`time:${value}`);
  });
});
