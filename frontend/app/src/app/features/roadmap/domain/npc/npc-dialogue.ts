// Characters of the moon world (space biome): one guards each challenge of the section, hands the
// student its annexes (there are no chests on the moon) and sends them to the challenge; a librarian
// keeps every annex already read. Pure data and functions, no Angular nor 3D; the texts come from
// the dictionary through the translation port.

import type { I18nPort } from '../../../../core/i18n';
import { nextAttemptRisksLife } from '../../data-access/challenge-attempt/challenge-attempt.models';
import type { LivesPolicy } from '../../data-access/roadmap/roadmap.models';

/**
 * Model family: decides scale and clip names in the 3D engine. The kit ones come from the space
 * kit; an adventurer is built like the student's avatar (KayKit modular characters).
 */
export type NpcKind = 'alien' | 'astronaut' | 'mech' | 'adventurer';

export interface NpcCharacter {
  /** Dictionary key of its name. */
  name: string;
  displayName?: string;
  kind: NpcKind;
  /** File in the space decoration folder (gltf/decoration/space/); empty for an adventurer. */
  file: string;
  emoji: string;
  /** Dictionary key of how it opens every conversation. */
  greeting: string;
  /** Color multiplied over its texture, to tell apart characters sharing a model. */
  tint?: number;
  /** Size relative to the rest of its family (1 = default). */
  size?: number;
}

/**
 * Who guards the first, second, third... challenge of a section. Cycles through the
 * families so two neighbours never look alike. Only 5 model files (repo/download weight): the
 * characters sharing one are told apart by a tint and/or size.
 */
export const NPC_CAST: readonly NpcCharacter[] = [
  {
    name: 'npc.name.zorg',
    kind: 'alien',
    file: 'alien_npc.glb',
    emoji: '👽',
    greeting: 'npc.greeting.zorg',
  },
  {
    name: 'npc.name.nova',
    kind: 'astronaut',
    file: 'astronaut_1.glb',
    emoji: '🧑‍🚀',
    greeting: 'npc.greeting.nova',
  },
  {
    name: 'npc.name.r0b1',
    kind: 'mech',
    file: 'mech_1.glb',
    emoji: '🤖',
    greeting: 'npc.greeting.r0b1',
  },
  {
    name: 'npc.name.blip',
    kind: 'alien',
    file: 'alien_npc.glb',
    emoji: '👾',
    greeting: 'npc.greeting.blip',
    tint: 0xb98cff,
    size: 0.85,
  },
  {
    name: 'npc.name.vega',
    kind: 'astronaut',
    file: 'astronaut_2.glb',
    emoji: '🧑‍🚀',
    greeting: 'npc.greeting.vega',
  },
  {
    name: 'npc.name.k9000',
    kind: 'mech',
    file: 'mech_2.glb',
    emoji: '🤖',
    greeting: 'npc.greeting.k9000',
  },
  {
    name: 'npc.name.quorx',
    kind: 'alien',
    file: 'alien_npc.glb',
    emoji: '👽',
    greeting: 'npc.greeting.quorx',
    tint: 0xffa860,
    size: 1.15,
  },
  {
    name: 'npc.name.luna',
    kind: 'astronaut',
    file: 'astronaut_1.glb',
    emoji: '🧑‍🚀',
    greeting: 'npc.greeting.luna',
    tint: 0x9fd8ff,
  },
  {
    name: 'npc.name.z3ta',
    kind: 'mech',
    file: 'mech_1.glb',
    emoji: '🤖',
    greeting: 'npc.greeting.z3ta',
    tint: 0x9cffb0,
  },
  {
    name: 'npc.name.atlas',
    kind: 'mech',
    file: 'mech_2.glb',
    emoji: '🤖',
    greeting: 'npc.greeting.atlas',
    tint: 0xffd27a,
    size: 1.15,
  },
];

/** Character guarding the n-th challenge of a section (wraps around the cast). */
export function castFor(index: number): NpcCharacter {
  return NPC_CAST[index % NPC_CAST.length];
}

/**
 * Keeps the annexes already read, at the Biblioteca next to the start of the road, and hands loose
 * ones. Always the same character, a mage in the style of the student's own avatar (built by the
 * 3D engine with the modular avatar, not from the space kit: `file` is unused).
 */
export const LIBRARIAN: NpcCharacter = {
  name: 'npc.name.archibaldo',
  kind: 'adventurer',
  file: '',
  emoji: '🧙',
  greeting: 'npc.greeting.archibaldo',
};

/** Kind of challenge a character guards. */
export type NpcChallengeKind = 'theoretical' | 'practical';

/** An annex (content node) a character hands, and whether the student already read it. */
export interface NpcAnnex {
  id: string;
  title: string;
  emoji: string;
  read: boolean;
}

/** How far the student is in the whole unit (section). */
export interface NpcUnitProgress {
  annexesRead: number;
  annexesTotal: number;
  challengesPassed: number;
  challengesTotal: number;
}

/** Where the student stands with the challenge a character guards, and with the unit. */
export interface NpcChallengeContext {
  character: NpcCharacter;
  sectionTitle: string;
  challengeTitle: string;
  challenge: NpcChallengeKind;
  passed: boolean;
  /** False for the local practice towers that do not reference a real challenge. */
  hasRealChallenge: boolean;
  /** A practical challenge attempt is waiting for teacher correction. */
  pendingCorrection?: boolean;
  /** Latest counted attempt state from the Motor, when the challenge is real. */
  attemptState?: string | null;
  attemptVerdict?: string | null;
  attemptsLeft?: number | null;
  /** Node lives policy; only STANDARD (absent) attempts risk a life. */
  livesPolicy?: LivesPolicy;
  countedAttemptId?: string | null;
  /** Annexes of this challenge's stretch: they unlock it. */
  annexes: NpcAnnex[];
  unit: NpcUnitProgress;
}

/** What picking an option does: continue, go to the challenge, leave, or open an annex. */
export type NpcAction =
  'next' | 'go' | 'bye' | 'attempts' | 'feedback' | 'review' | `annex:${string}`;

export interface NpcLine {
  text: string;
  options: { id: NpcAction; label: string; hidden?: boolean }[];
}

const t = (i18n: I18nPort, key: string, params?: Record<string, string | number>): string =>
  i18n.t(`npc.talk.${key}`, params);

const next = (i18n: I18nPort): NpcLine['options'][0] => ({ id: 'next', label: t(i18n, 'next') });
const bye = (i18n: I18nPort): NpcLine['options'][0] => ({
  id: 'bye',
  label: t(i18n, 'bye'),
  hidden: true,
});

const annexCount = (i18n: I18nPort, n: number): string =>
  t(i18n, n === 1 ? 'annexOne' : 'annexMany', { n });

const challengeCount = (i18n: I18nPort, n: number): string =>
  t(i18n, n === 1 ? 'challengeOne' : 'challengeMany', { n });

/** Option that opens an annex. */
export const annexOption = (
  a: NpcAnnex,
  label = `${a.emoji} ${a.title}`,
): NpcLine['options'][0] => ({
  id: `annex:${a.id}`,
  label,
});

/** Annex id behind an option, or null for any other option. */
export function annexIdOf(action: string): string | null {
  return action.startsWith('annex:') ? action.slice('annex:'.length) : null;
}

/** What is left of the unit, or that it is done. */
function unitLine(i18n: I18nPort, ctx: NpcChallengeContext): string {
  const u = ctx.unit;
  const annexesLeft = u.annexesTotal - u.annexesRead;
  const challengesLeft = u.challengesTotal - u.challengesPassed;
  const progress = t(i18n, 'progress', {
    section: ctx.sectionTitle,
    annexesRead: u.annexesRead,
    annexesTotal: u.annexesTotal,
    passed: u.challengesPassed,
    total: u.challengesTotal,
  });
  if (annexesLeft <= 0 && challengesLeft <= 0) return t(i18n, 'complete', { progress });
  const left = [
    annexesLeft > 0 ? annexCount(i18n, annexesLeft) : '',
    challengesLeft > 0 ? challengeCount(i18n, challengesLeft) : '',
  ]
    .filter(Boolean)
    .join(t(i18n, 'and'));
  return t(i18n, annexesLeft + challengesLeft === 1 ? 'missingOne' : 'missingMany', {
    progress,
    left,
  });
}

/**
 * Where the talk ends: the annexes still unread of this challenge (one option each), then the
 * challenge itself: the theoretical one is taken from here, the practical one at its tower.
 */
function challengeStep(i18n: I18nPort, ctx: NpcChallengeContext): NpcLine {
  const unread = ctx.annexes.filter(a => !a.read);
  const title = ctx.challengeTitle;
  if (unread.length > 0) {
    const text =
      unread.length === 1
        ? t(i18n, 'oneAnnexFirst')
        : t(i18n, 'manyAnnexFirst', { n: unread.length });
    return {
      text,
      options: [...unread.map(a => annexOption(a)), { id: 'bye', label: t(i18n, 'later') }],
    };
  }
  if (ctx.hasRealChallenge && ctx.attemptState === 'COUNTED' && ctx.attemptVerdict === 'FAILED') {
    const risksLife = nextAttemptRisksLife(ctx.attemptsLeft, ctx.livesPolicy);
    return {
      text: t(i18n, risksLife ? 'quizFailedRisksLife' : 'quizFailed', { title }),
      options: [
        { id: 'go' as const, label: t(i18n, 'toQuiz') },
        { id: 'attempts', label: t(i18n, 'viewAttempts') },
        bye(i18n),
      ],
    };
  }
  if (ctx.hasRealChallenge && ctx.pendingCorrection) {
    return {
      text: t(i18n, 'towerPendingCorrection', { title }),
      options: [{ id: 'attempts', label: t(i18n, 'viewAttempts') }, bye(i18n)],
    };
  }
  if (ctx.challenge === 'practical') {
    return ctx.passed
      ? {
          text: t(i18n, 'towerPassed', { title }),
          options: [
            ...(ctx.hasRealChallenge
              ? [{ id: 'feedback' as const, label: t(i18n, 'viewFeedback') }]
              : []),
            bye(i18n),
          ],
        }
      : {
          text: t(i18n, 'towerOpen', { title }),
          options: [{ id: 'bye', label: t(i18n, 'toTower') }],
        };
  }
  return ctx.passed
    ? {
        text: t(
          i18n,
          ctx.hasRealChallenge && nextAttemptRisksLife(ctx.attemptsLeft, ctx.livesPolicy)
            ? 'quizPassedRisksLife'
            : 'quizPassed',
        ),
        options: [
          ...(ctx.hasRealChallenge && ctx.countedAttemptId
            ? [{ id: 'review' as const, label: t(i18n, 'viewReview') }]
            : []),
          ...(ctx.hasRealChallenge
            ? [{ id: 'attempts' as const, label: t(i18n, 'viewAttempts') }]
            : []),
          { id: 'go' as const, label: t(i18n, 'retry') },
          bye(i18n),
        ],
      }
    : {
        text: t(i18n, 'quizOpen', { title }),
        options: [
          { id: 'go', label: t(i18n, 'toQuiz') },
          { id: 'bye', label: t(i18n, 'notYet') },
        ],
      };
}

/**
 * The conversation, one line per step: who the character is, what is left of the unit, and then
 * its challenge (its annexes first). Every line but the last just continues.
 * @param i18n translation port
 * @param ctx where the student stands
 * @returns the lines of the talk
 */
export function challengeTalk(i18n: I18nPort, ctx: NpcChallengeContext): NpcLine[] {
  const intro: NpcLine = {
    text: t(i18n, 'intro', {
      greeting: i18n.t(ctx.character.greeting),
      name: i18n.t(ctx.character.name),
      kind: t(i18n, ctx.challenge === 'theoretical' ? 'kindTheoretical' : 'kindPractical'),
      title: ctx.challengeTitle,
    }),
    options: [next(i18n)],
  };
  return [intro, { text: unitLine(i18n, ctx), options: [next(i18n)] }, challengeStep(i18n, ctx)];
}

/** Back from reading an annex: where to see it again, and what comes next. */
export function afterReadingLine(
  i18n: I18nPort,
  ctx: NpcChallengeContext,
  annexTitle: string,
): NpcLine {
  const step = challengeStep(i18n, ctx);
  return {
    text: t(i18n, 'afterReading', {
      annex: annexTitle,
      librarian: i18n.t(LIBRARIAN.name),
      next: step.text,
    }),
    options: step.options,
  };
}

/** Last words before sending the student to the challenge (no choices: the page moves on). */
export function departureLine(
  i18n: I18nPort,
  ctx: Pick<NpcChallengeContext, 'challengeTitle'>,
): NpcLine {
  return { text: t(i18n, 'departure', { title: ctx.challengeTitle }), options: [] };
}

/** What the librarian knows: the annexes read in the unit and the ones of no challenge it holds. */
export interface LibrarianContext {
  character?: NpcCharacter;
  sectionTitle: string;
  /** Every annex of the unit already read: they can be opened again. */
  read: NpcAnnex[];
  /** Annexes of a section without challenges, which the librarian hands itself (moon only). */
  held: NpcAnnex[];
  /** Where unread annexes come from, or whether this zone has any source of annexes. */
  annexSource: 'chests' | 'guardians' | 'none';
}

/**
 * The librarian's talk: who it is, then the annexes to hand and the ones to see again.
 * @param i18n translation port
 * @param ctx what the librarian knows
 * @returns the lines of the talk
 */
export function librarianTalk(i18n: I18nPort, ctx: LibrarianContext): NpcLine[] {
  const character = ctx.character ?? LIBRARIAN;
  const intro: NpcLine = {
    text: t(i18n, 'libraryIntro', {
      greeting: i18n.t(character.greeting),
      name: i18n.t(character.name),
      section: ctx.sectionTitle,
    }),
    options: [next(i18n)],
  };
  const pending = ctx.held.filter(a => !a.read);
  const again = ctx.read.map(a =>
    annexOption(a, t(i18n, 'annexAgain', { title: `${a.emoji} ${a.title}` })),
  );
  if (pending.length === 0 && again.length === 0) {
    return [
      intro,
      {
        text: t(
          i18n,
          ctx.annexSource === 'chests'
            ? 'libraryEmptyChests'
            : ctx.annexSource === 'guardians'
              ? 'libraryEmptyGuards'
              : 'libraryEmptyNone',
        ),
        options: [bye(i18n)],
      },
    ];
  }
  const parts = [
    pending.length > 0
      ? t(i18n, 'libraryPending', { count: annexCount(i18n, pending.length) })
      : '',
    again.length > 0
      ? t(i18n, again.length === 1 ? 'libraryAgainOne' : 'libraryAgainMany', {
          count: annexCount(i18n, again.length),
        })
      : '',
  ].filter(Boolean);
  return [
    intro,
    {
      text: parts.join(' '),
      options: [...pending.map(a => annexOption(a)), ...again, bye(i18n)],
    },
  ];
}
