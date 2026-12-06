import { describe, expect, it } from 'vitest';
import type { RankingView } from '../../../ranking/data-access/ranking.models';
import { menuRankingRows } from './menu-ranking';

describe('compact menu ranking', () => {
  it('renumbers teacher ties consecutively and keeps the source row index', () => {
    const view = {
      role: 'TEACHER',
      totalEnrolled: 20,
      rows: [
        { position: 1, name: 'A', lastName: '', xpTotal: 10 },
        { position: 2, name: 'B', lastName: '', xpTotal: 5 },
        { position: 2, name: 'C', lastName: '', xpTotal: 5 },
      ],
    } as unknown as RankingView;
    expect(menuRankingRows(view).map(r => [r.position, r.sourceIndex])).toEqual([
      [1, 0],
      [2, 1],
      [3, 2],
    ]);
  });
  it('does not identify somebody else when the own anonymous position is ambiguous', () => {
    const view = {
      role: 'STUDENT',
      totalEnrolled: 20,
      list: [1, 2, 2, 4].map(position => ({ position, xpTotal: 0 })),
      top3: [],
      me: { studentId: 'me', position: 2, name: 'Ana', lastName: '', xpTotal: 0 },
    } as unknown as RankingView;
    const rows = menuRankingRows(view);
    expect(rows.slice(0, 4).every(r => !r.own)).toBe(true);
    expect(rows.slice(0, 4).map(r => r.label)).not.toContain('Ana');
    expect(rows[4]).toMatchObject({ own: true, label: 'Ana', position: 2 });
  });
  it('does not collapse students sharing a backend position', () => {
    const list = Array.from({ length: 12 }, () => ({ position: 1, xpTotal: 0 }));
    const view = { role: 'STUDENT', list, top3: [], me: null } as unknown as RankingView;
    const rows = menuRankingRows(view);
    expect(rows).toHaveLength(10);
    expect(rows.map(row => row.position)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
  });
  it('keeps the ten real positions from the backend list and highlights the student', () => {
    const list = Array.from({ length: 12 }, (_, i) => ({ position: i + 1, xpTotal: 120 - i }));
    const view = {
      role: 'STUDENT',
      list,
      top3: [],
      me: { position: 6, name: 'Ana', lastName: '', xpTotal: 115 },
    } as unknown as RankingView;
    const rows = menuRankingRows(view);
    expect(rows).toHaveLength(10);
    expect(rows.map(row => row.position)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
    expect(rows[5].own).toBe(true);
  });
  it('lists the own row once in a trimmed list, at its real place', () => {
    // What a student out of the top ten receives: 1, 2, 3 … 10 … 41 … 91 … 98, 99, 100.
    const places = [1, 2, 3, 10, 41, 91, 98, 99, 100];
    const list = places.map(position =>
      position === 41
        ? { studentId: 'me', position, xpTotal: 50 }
        : { pseudonym: `p${position}`, position, xpTotal: 200 - position },
    );
    const view = {
      role: 'STUDENT',
      totalEnrolled: 100,
      list,
      top3: [],
      me: { studentId: 'me', position: 41, name: 'Ana', lastName: '', xpTotal: 50 },
    } as unknown as RankingView;
    const rows = menuRankingRows(view);
    expect(rows.filter(row => row.own)).toHaveLength(1);
    expect(rows.find(row => row.own)).toMatchObject({ position: 41, label: 'Ana' });
    expect(new Set(rows.map(row => `${row.position}:${row.own}`)).size).toBe(rows.length);
  });
  it('shows the anonymous podium and the current student without exposing other identities', () => {
    const view = {
      role: 'STUDENT',
      top3: [
        { position: 1, pseudonym: 'Estudiante A', xpTotal: 100 },
        { position: 2, pseudonym: 'Estudiante B', xpTotal: 90 },
        { position: 3, pseudonym: 'Estudiante C', xpTotal: 80 },
      ],
      me: { position: 8, name: 'Ana', lastName: 'Pérez', xpTotal: 20 },
    } as unknown as RankingView;
    expect(menuRankingRows(view)).toEqual([
      { position: 1, label: 'Estudiante A', points: 100, own: false },
      { position: 2, label: 'Estudiante B', points: 90, own: false },
      { position: 3, label: 'Estudiante C', points: 80, own: false },
      { position: 8, label: 'Ana Pérez', points: 20, own: true },
    ]);
  });

  it('keeps tied top-three rows distinct and does not guess which one is the student', () => {
    const view = {
      role: 'STUDENT',
      top3: [
        { position: 1, pseudonym: 'Top one', xpTotal: 100 },
        { position: 2, pseudonym: 'Tie one', xpTotal: 50 },
        { position: 2, pseudonym: 'Tie two', xpTotal: 50 },
      ],
      me: { studentId: 'me', position: 2, name: 'Ana', lastName: '', xpTotal: 50 },
    } as unknown as RankingView;

    const rows = menuRankingRows(view, 'course');
    const anonymous = rows.filter(row => !row.own);

    expect(anonymous).toHaveLength(3);
    expect(new Set(anonymous.map(row => row.label)).size).toBe(3);
    expect(anonymous.map(row => row.own)).toEqual([false, false, false]);
    expect(rows.filter(row => row.own)).toEqual([
      expect.objectContaining({ label: 'Ana', detachedOwn: true }),
    ]);
  });

  it('does not repeat the current student when already on the podium and respects score order', () => {
    const view = {
      role: 'STUDENT',
      rankingOrder: 'SCORE',
      top3: [{ position: 1, pseudonym: 'Anon', xpTotal: 100, avgScore: 90 }],
      me: { position: 1, name: 'Ana', lastName: '', xpTotal: 100, avgScore: 90 },
    } as unknown as RankingView;
    expect(menuRankingRows(view)).toEqual([{ position: 1, label: 'Ana', points: 90, own: true }]);
  });
});
