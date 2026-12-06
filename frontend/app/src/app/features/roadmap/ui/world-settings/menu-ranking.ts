import { consecutiveCourseRows } from '../../../ranking/domain/ranking.rules';
import { anonymousAlias } from '../../../ranking/domain/anonymous-alias';
import type { LangCode } from '../../../../core/i18n/i18n.models';
import type { RankingView } from '../../../ranking/data-access/ranking.models';

export interface MenuStanding {
  position: number;
  label: string;
  points: number | null;
  own: boolean;
  sourceIndex?: number;
  /** Source row in the anonymous podium when backend positions are tied. */
  top3Index?: number;
  /** The source cannot identify which tied anonymous row belongs to the student. */
  detachedOwn?: boolean;
}

/** Use the full page's course order and anonymity; identify only the signed-in student's row. */
export function menuRankingRows(
  view: RankingView,
  courseId = '',
  lang: LangCode = 'es',
): MenuStanding[] {
  const points = (row: { xpTotal: number; avgScore?: number | null }): number | null =>
    view.rankingOrder === 'SCORE' ? (row.avgScore ?? null) : row.xpTotal;
  if (view.role === 'TEACHER') {
    return consecutiveCourseRows(view.rows, view.totalEnrolled)
      .slice(0, 10)
      .map(({ row, place, sourceIndex }) => ({
        position: place,
        sourceIndex,
        label: (row.name + ' ' + row.lastName).trim(),
        points: points(row),
        own: false,
      }));
  }
  if (view.list?.length) {
    const ordered = consecutiveCourseRows(view.list, view.totalEnrolled);
    let ownIndex = view.me?.studentId
      ? view.list.findIndex(row => 'studentId' in row && row.studentId === view.me?.studentId)
      : -1;
    // A position is a safe fallback only when exactly one anonymous row has it.
    if (ownIndex < 0 && view.me) {
      const matches = view.list
        .map((row, index) => ({ row, index }))
        .filter(({ row }) => row.position === view.me?.position);
      if (matches.length === 1 && !('studentId' in matches[0].row && matches[0].row.studentId))
        ownIndex = matches[0].index;
    }
    const selected = ordered.slice(0, 10);
    const ownEntry = ordered.find(entry => entry.sourceIndex === ownIndex);
    // The list keeps real places (1, 2, 3 … 41): the own row may already be among the first ten.
    if (ownEntry && !selected.includes(ownEntry)) selected.push(ownEntry);
    const rows: MenuStanding[] = selected.map(({ row, place, sourceIndex }) => ({
      position: place,
      sourceIndex,
      points: points(row),
      own: sourceIndex === ownIndex,
      label:
        sourceIndex === ownIndex && view.me
          ? (view.me.name + ' ' + view.me.lastName).trim()
          : ((courseId ? anonymousAlias(courseId, sourceIndex + 1, lang) : null) ??
            ('pseudonym' in row ? row.pseudonym : '#' + place)),
    }));
    if (view.me && ownIndex < 0)
      rows.push({
        position: view.me.position,
        points: points(view.me),
        label: (view.me.name + ' ' + view.me.lastName).trim(),
        own: true,
        detachedOwn: true,
      });
    return rows;
  }
  // Keep every podium entry: a Map keyed by backend position loses tied students.
  const orderedTop3 = consecutiveCourseRows(view.top3, view.totalEnrolled);
  const matchingOwnRows = view.me
    ? orderedTop3.filter(({ row }) => row.position === view.me?.position)
    : [];
  // The student's identity can only be inferred when exactly one anonymous row matches.
  const ownTop3Index = matchingOwnRows.length === 1 ? matchingOwnRows[0].sourceIndex : -1;
  const hasTiedPositions = new Set(view.top3.map(row => row.position)).size !== view.top3.length;
  const rows: MenuStanding[] = orderedTop3.map(({ row, place, sourceIndex }) => ({
    position: place,
    label:
      ownTop3Index === sourceIndex && view.me
        ? `${view.me.name} ${view.me.lastName}`.trim()
        : ((courseId ? anonymousAlias(courseId, place, lang) : null) ??
          (row.pseudonym || '#' + place)),
    points: ownTop3Index === sourceIndex && view.me ? points(view.me) : points(row),
    own: sourceIndex === ownTop3Index,
    ...(hasTiedPositions ? { top3Index: sourceIndex } : {}),
  }));
  // Preserve the student's row without assigning their identity to one of several tied peers.
  if (view.me && ownTop3Index < 0)
    rows.push({
      position: view.me.position,
      label: `${view.me.name} ${view.me.lastName}`.trim(),
      points: points(view.me),
      own: true,
      ...(matchingOwnRows.length > 1 ? { detachedOwn: true } : {}),
    });
  return rows;
}
