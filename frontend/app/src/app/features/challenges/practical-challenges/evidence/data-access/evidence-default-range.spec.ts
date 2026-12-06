import { EvidenceSession } from '../evidence-panel.models';
import { evidenceDefaultRange } from './evidence-default-range';

describe('evidenceDefaultRange', () => {
  const now = Date.parse('2026-10-01T12:00:00Z');
  const session = (startedAt: string, endedAt: string | null): EvidenceSession => ({
    sessionId: 's',
    state: 'ACTIVE',
    startedAt,
    endedAt,
    chainVerdict: 'OK',
  });
  it('bounds active windows to two hours and never returns an invalid date', () => {
    expect(evidenceDefaultRange([session('2026-10-01T08:00:00Z', null)], now)).toEqual({
      from: '2026-10-01T10:00:00.000Z',
      to: '2026-10-01T12:00:00.000Z',
    });
    expect(evidenceDefaultRange([session('2026-10-01T11:00:00Z', null)], now).from).toBe(
      '2026-10-01T11:00:00.000Z',
    );
  });
  it('anchors historical windows at the latest session closure', () => {
    expect(
      evidenceDefaultRange(
        [
          session('2026-09-01T08:00:00Z', '2026-09-01T09:00:00Z'),
          session('2026-09-01T09:00:00Z', '2026-09-01T11:00:00Z'),
        ],
        now,
      ),
    ).toEqual({ from: '2026-09-01T09:00:00.000Z', to: '2026-09-01T11:00:00.000Z' });
  });
  it('fails closed for missing, malformed, reversed or future-only periods', () => {
    for (const sessions of [
      [],
      [session('invalid', null)],
      [session('2026-10-01T08:00:00Z', 'invalid')],
      [session('2026-10-02T08:00:00Z', null)],
      [session('2026-10-01T11:00:00Z', '2026-10-01T10:00:00Z')],
    ]) {
      expect(evidenceDefaultRange(sessions, now)).toEqual({ from: '', to: '' });
    }
    expect(evidenceDefaultRange([session('2026-10-01T08:00:00Z', null)], NaN)).toEqual({
      from: '',
      to: '',
    });
  });
});
