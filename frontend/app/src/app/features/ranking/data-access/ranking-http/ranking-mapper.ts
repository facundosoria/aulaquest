import { AvatarConfig } from '../../../roadmap/data-access/avatar/avatar.models';
import { sanitizeAvatarDance } from '../../../harbor/data-access/avatar-dances';
import { placeholderAvatar } from '../placeholder-avatar';
import {
  CelebrationLook,
  RankingAnonRow,
  RankingCutoff,
  RankingOrder,
  RankingRow,
  RankingView,
  TiebreakCriterion,
} from '../ranking.models';
import {
  BackendRankingCutoff,
  BackendRankingRow,
  BackendRankingView,
  BackendStudentRankingView,
  BackendTiebreak,
} from './backend-ranking.dto';

/** Name and file number of a student, as Courses lists the cohort (staff view only). */
export interface StudentIdentity {
  name: string;
  lastName: string;
  fileNumber: string;
  /** Profile photo from Users; null when the student has none. */
  photoUrl?: string | null;
}

/** What the session knows about the logged-in user, to complete their own row. */
export interface SelfProfile {
  id: string | null;
  name: string;
  lastName: string;
  fileNumber: string;
  avatar: AvatarConfig;
  /** Profile photo of the session user. */
  photoUrl?: string | null;
}

/**
 * Name shown for an identified row of somebody else when Courses did not list them. The ranking
 * endpoint only returns the student id; the staff view completes names and file numbers with the
 * cohort participants of Courses (`people`).
 */
const UNKNOWN_NAME = 'Estudiante';

const TIEBREAKS: Record<BackendTiebreak, TiebreakCriterion> = {
  badges: 'badges',
  lost_lives: 'lostLives',
  completed_exercises: 'completedExercises',
  reached_first: 'reachedFirst',
  shared: 'shared',
};

/** Keeps only the plain values of the look: anything else is not part of the contract. */
function lookOf(raw: Record<string, unknown> | null | undefined): CelebrationLook | null {
  if (!raw || typeof raw !== 'object') return null;
  const look = Object.fromEntries(
    Object.entries(raw).filter(
      ([, value]) => typeof value === 'string' || typeof value === 'boolean',
    ),
  ) as Record<string, string | boolean>;
  return Object.keys(look).length > 0 ? look : null;
}

/** Fields every row has, identified or not. Lives and coins are not part of this endpoint. */
function statsOf(row: BackendRankingRow, avatar: AvatarConfig): Omit<RankingAnonRow, 'pseudonym'> {
  return {
    celebrationDance: sanitizeAvatarDance(row.celebrationDance),
    celebrationAvatar: lookOf(row.celebrationAvatar),
    position: row.position,
    displayPosition: row.displayPosition,
    avatar,
    xpTotal: row.xpTotal ?? 0,
    levelProgressPct: row.stats.levelProgressPct ?? null,
    nodeLevel: row.stats.level ?? null,
    percentile: row.percentile ?? 0,
    zone: row.zone ?? 'none',
    badges: row.stats.badges ?? 0,
    lives: null,
    coins: null,
    lostLives: row.stats.lostLives,
    completedExercises: row.stats.completedExercises ?? 0,
    xpReachedAt: row.stats.xpReachedAt ?? null,
    ...(row.stats.rankingState && { rankingState: row.stats.rankingState }),
    mandatoryPassedPct: row.stats.mandatoryPassedPct ?? 0,
    mandatoryPassed: row.stats.mandatoryPassed ?? null,
    mandatoryTotal: row.stats.mandatoryTotal ?? null,
    avgScore:
      typeof row.stats.avgScore === 'number' ? Math.round(row.stats.avgScore * 10) / 10 : null,
    tiebreak: row.stats.tiebreak ? TIEBREAKS[row.stats.tiebreak] : null,
  };
}

function toIdentified(
  row: BackendRankingRow,
  studentId: string,
  self: SelfProfile,
  people?: ReadonlyMap<string, StudentIdentity>,
): RankingRow {
  const mine = studentId === self.id;
  const known = mine ? null : people?.get(studentId);
  // The profile the ranking brings (Users, with the scope that lets it read the file number)
  // fills what Courses and Users did not give the front.
  const profile = mine ? null : row.profile;
  const filled = (...values: (string | null | undefined)[]): string | undefined =>
    values.find(value => !!value?.trim()) ?? undefined;
  return {
    ...statsOf(row, mine ? self.avatar : placeholderAvatar(studentId)),
    studentId,
    cut: row.cut ?? null,
    gapBefore: row.gapBefore ?? false,
    name: mine ? self.name : (filled(known?.name, profile?.firstNames) ?? UNKNOWN_NAME),
    // Never a piece of the id: a student that neither Courses nor the profile names is "Estudiante".
    lastName: mine ? self.lastName : (filled(known?.lastName, profile?.lastNames) ?? ''),
    fileNumber: mine ? self.fileNumber : (filled(known?.fileNumber, profile?.fileNumber) ?? ''),
    photoUrl: mine ? (self.photoUrl ?? null) : (known?.photoUrl ?? profile?.avatarUrl ?? null),
  };
}

function toAnonymous(row: BackendRankingRow): RankingAnonRow {
  const pseudonym = row.pseudonym ?? '';
  return { ...statsOf(row, placeholderAvatar(pseudonym)), pseudonym };
}

function toCutoff(cutoff: BackendRankingCutoff, order: RankingOrder): RankingCutoff {
  const score = cutoff.stats?.avgScore;
  return {
    position: cutoff.position,
    zone: cutoff.zone,
    xpTotal: order === 'XP' ? (cutoff.xpTotal ?? null) : null,
    avgScore: order === 'SCORE' && score != null ? Math.round(score * 10) / 10 : null,
  };
}

/**
 * Legacy student responses keep peers anonymous. Configured responses may identify peers when
 * Roadmap disclosed their names; a redacted row has no student id and stays anonymous.
 */
function toRow(
  row: BackendRankingRow,
  self: SelfProfile,
  showPeerIdentity: boolean,
): RankingRow | RankingAnonRow {
  if (row.studentId && row.studentId === self.id) return toIdentified(row, row.studentId, self);
  if (row.studentId && showPeerIdentity) {
    return { ...toIdentified(row, row.studentId, self), fileNumber: '' };
  }
  return toAnonymous(row);
}

/** The old compact response is a consecutive window around the student's own row. */
function compactDisplayOffset(view: BackendStudentRankingView): number | undefined {
  const { list, me, totalEnrolled } = view;
  if (list.length === totalEnrolled) return 0;
  if (list.length !== 3 || !me?.studentId) return undefined;
  const ownIndex = list.findIndex(row => row.studentId === me.studentId);
  if (ownIndex < 0) return undefined;

  const anchor = list.findIndex(
    (row, index) =>
      row.displayPosition != null || (index > 0 && row.position > list[index - 1].position),
  );
  let offset: number | undefined;
  if (me.displayPosition != null) offset = me.displayPosition - ownIndex - 1;
  else if (anchor >= 0)
    offset = (list[anchor].displayPosition ?? list[anchor].position) - anchor - 1;
  else if (ownIndex === 0) offset = 0;
  else if (ownIndex === list.length - 1) offset = totalEnrolled - list.length;
  if (offset === undefined || offset < 0 || offset + list.length > totalEnrolled) return undefined;

  const start = offset;
  return list.every((row, index) => {
    const number = start + index + 1;
    const startsNewRank = index > 0 && row.position !== list[index - 1].position;
    return (
      (row.displayPosition ?? number) === number &&
      (startsNewRank ? row.position === number : row.position <= number)
    );
  })
    ? start
    : undefined;
}

/**
 * Backend ranking to the front model. The server already trimmed it by role: this only renames
 * fields and fills what the endpoint does not bring (avatars and identity).
 */
export function toRankingView(
  view: BackendRankingView,
  self: SelfProfile,
  people?: ReadonlyMap<string, StudentIdentity>,
): RankingView {
  const availableGroups = (view.availableGroups ?? []).map(g => ({ id: g.id, name: g.name }));
  if (view.role === 'STAFF') {
    return {
      role: 'TEACHER',
      rows: view.rows.map(row => toIdentified(row, row.studentId ?? '', self, people)),
      page:
        view.page === undefined
          ? undefined
          : {
              page: view.page,
              size: view.size ?? 0,
              totalElements: view.totalElements ?? 0,
              totalPages: view.totalPages ?? 0,
            },
      cutoffs: view.cutoffs,
      totalEnrolled: view.totalEnrolled,
      dataStatus: view.dataStatus,
      generatedAt: view.generatedAt,
      rules: view.rules,
      availableGroups,
      rankingOrder: view.rankingOrder ?? 'XP',
      roadmapId: view.roadmapId,
    };
  }
  const own: SelfProfile = { ...self, id: view.me?.studentId ?? self.id };
  const order = view.rankingOrder ?? 'XP';
  const mapRow = (row: BackendRankingRow): RankingRow | RankingAnonRow =>
    toRow(row, own, view.visibility === 'FULL');
  const offset =
    view.visibility === 'COMPACT'
      ? compactDisplayOffset(view)
      : view.visibility === 'FULL' && view.list.length === view.totalEnrolled
        ? 0
        : undefined;
  const list = view.list.map((row, index) =>
    mapRow(
      offset !== undefined && row.displayPosition == null
        ? { ...row, displayPosition: offset + index + 1 }
        : row,
    ),
  );
  const ownNumber =
    view.visibility === 'COMPACT'
      ? list.find(row => 'studentId' in row && row.studentId === own.id)?.displayPosition
      : undefined;
  return {
    role: 'STUDENT',
    visibility: view.visibility,
    hiddenFields: view.hiddenFields ?? [],
    me: view.me
      ? toIdentified(
          { ...view.me, displayPosition: view.me.displayPosition ?? ownNumber },
          own.id ?? '',
          own,
        )
      : null,
    top3: view.top3.map(toAnonymous),
    bottom3: view.bottom3.map(toAnonymous),
    cutoffs: view.cutoffs
      ? {
          p90: view.cutoffs.p90 ? toCutoff(view.cutoffs.p90, order) : null,
          p10: view.cutoffs.p10 ? toCutoff(view.cutoffs.p10, order) : null,
        }
      : null,
    list,
    totalEnrolled: view.totalEnrolled,
    dataStatus: view.dataStatus,
    generatedAt: view.generatedAt,
    rules: view.rules,
    availableGroups,
    rankingOrder: order,
    roadmapId: view.roadmapId,
  };
}
