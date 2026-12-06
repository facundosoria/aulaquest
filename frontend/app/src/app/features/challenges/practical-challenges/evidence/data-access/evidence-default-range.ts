import { EvidenceSession } from '../evidence-panel.models';

/** A bounded initial view; the API returns the authoritative applied evidence period. */
export function evidenceDefaultRange(
  sessions: readonly EvidenceSession[],
  now: number,
): { from: string; to: string } {
  const starts = sessions.map(session => Date.parse(session.startedAt));
  const ends = sessions.map(session =>
    session.endedAt === null ? now : Date.parse(session.endedAt),
  );
  if (!sessions.length || ![now, ...starts, ...ends].every(Number.isFinite))
    return { from: '', to: '' };
  const end = Math.min(now, Math.max(...ends));
  const start = Math.max(Math.min(...starts), end - 7_200_000);
  return start < end
    ? { from: new Date(start).toISOString(), to: new Date(end).toISOString() }
    : { from: '', to: '' };
}
