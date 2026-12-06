import { describe, expect, it } from 'vitest';

import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  LIBRARIAN,
  NPC_CAST,
  afterReadingLine,
  annexIdOf,
  castFor,
  challengeTalk,
  departureLine,
  librarianTalk,
  type NpcAnnex,
  type NpcChallengeContext,
} from './npc-dialogue';

const i18n = spanishI18n();

const annex = (id: string, read = false): NpcAnnex => ({
  id,
  title: `Anexo ${id}`,
  emoji: '📄',
  read,
});

const ctx = (over: Partial<NpcChallengeContext> = {}): NpcChallengeContext => ({
  character: NPC_CAST[0],
  sectionTitle: 'Introducción',
  challengeTitle: 'Variables',
  challenge: 'theoretical',
  passed: false,
  hasRealChallenge: false,
  annexes: [],
  unit: { annexesRead: 1, annexesTotal: 4, challengesPassed: 0, challengesTotal: 2 },
  ...over,
});

describe('castFor', () => {
  it('gives neighbouring challenges different characters and wraps around the cast', () => {
    expect(castFor(0)).not.toBe(castFor(1));
    expect(castFor(0).kind).not.toBe(castFor(1).kind);
    expect(castFor(NPC_CAST.length)).toBe(castFor(0));
  });

  it('tells apart the characters that share a model', () => {
    const byFile = new Map<string, Set<string>>();
    for (const c of NPC_CAST) {
      const looks = byFile.get(c.file) ?? new Set<string>();
      looks.add(`${c.tint ?? 'none'}:${c.size ?? 1}`);
      byFile.set(c.file, looks);
    }
    for (const c of NPC_CAST) {
      const sharing = NPC_CAST.filter(o => o.file === c.file).length;
      expect(byFile.get(c.file)!.size).toBe(sharing);
    }
  });
});

describe('challengeTalk', () => {
  it('introduces the character and its challenge, then the unit, then the challenge itself', () => {
    const [intro, unit, last] = challengeTalk(i18n, ctx());
    expect(intro.text).toContain(i18n.t(NPC_CAST[0].name));
    expect(intro.text).toContain('desafío teórico «Variables»');
    expect(challengeTalk(i18n, ctx({ challenge: 'practical' }))[0].text).toContain(
      'desafío práctico',
    );
    expect(unit.text).toContain('«Introducción»');
    expect([intro, unit].every(l => l.options.map(o => o.id).join() === 'next')).toBe(true);
    expect(last.options.map(o => o.id)).toEqual(['go', 'bye']);
  });

  it('tells what is left to complete the unit (singular and plural)', () => {
    const unit = (u: NpcChallengeContext['unit']): string =>
      challengeTalk(i18n, ctx({ unit: u }))[1].text;
    expect(
      unit({ annexesRead: 1, annexesTotal: 4, challengesPassed: 0, challengesTotal: 2 }),
    ).toContain(
      'llevás 1/4 anexos leídos y 0/2 desafíos superados. Para completarla te faltan 3 anexos y 2 desafíos',
    );
    expect(
      unit({ annexesRead: 4, annexesTotal: 4, challengesPassed: 1, challengesTotal: 2 }),
    ).toContain('te falta 1 desafío.');
    expect(
      unit({ annexesRead: 4, annexesTotal: 4, challengesPassed: 2, challengesTotal: 2 }),
    ).toContain('¡Completaste la unidad!');
  });

  it('hands only the unread annexes of its own challenge, one option each', () => {
    const last = challengeTalk(
      i18n,
      ctx({ annexes: [annex('a', true), annex('b'), annex('c')] }),
    ).at(-1)!;
    expect(last.text).toContain('estos 2 anexos');
    expect(last.options.map(o => o.id)).toEqual(['annex:b', 'annex:c', 'bye']);
    expect(last.options[0].label).toBe('📄 Anexo b');
    const one = challengeTalk(i18n, ctx({ annexes: [annex('a')] })).at(-1)!;
    expect(one.text).toContain('este anexo');
    expect(annexIdOf(one.options[0].id)).toBe('a');
    expect(annexIdOf('go')).toBeNull();
  });

  it('a practical keeper sends the student to its tower once the annexes are read', () => {
    const last = challengeTalk(
      i18n,
      ctx({ challenge: 'practical', annexes: [annex('a', true)] }),
    ).at(-1)!;
    expect(last.text).toContain('La torre «Variables» está abierta');
    expect(last.options.map(o => o.id)).toEqual(['bye']);
    const passed = challengeTalk(i18n, ctx({ challenge: 'practical', passed: true })).at(-1)!;
    expect(passed.text).toContain('Ya superaste la torre');
  });

  it('a theoretical keeper offers a retry once the challenge is passed', () => {
    const last = challengeTalk(i18n, ctx({ passed: true })).at(-1)!;
    expect(last.text).toContain('ya lo superaste');
    expect(last.options[0]).toEqual({ id: 'go', label: 'Intentarlo de nuevo' });
  });

  it('after an annex says where to see it again (the librarian) and what comes next', () => {
    const line = afterReadingLine(
      i18n,
      ctx({ annexes: [annex('a', true), annex('b')] }),
      'Anexo a',
    );
    expect(line.text).toContain('¡Listo! Guardé «Anexo a» en la Biblioteca');
    expect(line.text).toContain(i18n.t(LIBRARIAN.name));
    expect(line.options.map(o => o.id)).toEqual(['annex:b', 'bye']);
    const done = afterReadingLine(i18n, ctx({ annexes: [annex('a', true)] }), 'Anexo a');
    expect(done.options.map(o => o.id)).toEqual(['go', 'bye']);
  });

  it('says goodbye with no choices before leaving for the challenge', () => {
    const line = departureLine(i18n, ctx());
    expect(line.text).toContain('«Variables»');
    expect(line.options).toEqual([]);
  });

  it('offers feedback for a passed real practical challenge, but not a local tower', () => {
    const practical = challengeTalk(
      i18n,
      ctx({ challenge: 'practical', passed: true, hasRealChallenge: true }),
    );
    expect(practical.at(-1)?.options.map(option => option.id)).toContain('feedback');
    expect(practical.at(-1)?.options.find(option => option.id === 'feedback')?.label).toContain(
      'feedback',
    );

    const localTower = challengeTalk(
      i18n,
      ctx({ challenge: 'practical', passed: true, hasRealChallenge: false }),
    );
    expect(localTower.at(-1)?.options.map(option => option.id)).not.toContain('attempts');
  });

  it('offers attempts instead of going to a practical tower pending correction', () => {
    const last = challengeTalk(
      i18n,
      ctx({ challenge: 'practical', hasRealChallenge: true, pendingCorrection: true }),
    ).at(-1)!;
    expect(last.text).toContain('esperando la corrección del docente');
    expect(last.options.map(option => option.id)).toEqual(['attempts', 'bye']);
  });

  it('reports a failed challenge and still offers to go and warns about the life risk when no retries remain', () => {
    const last = challengeTalk(
      i18n,
      ctx({
        hasRealChallenge: true,
        attemptState: 'COUNTED',
        attemptVerdict: 'FAILED',
        attemptsLeft: 0,
      }),
    ).at(-1)!;
    expect(last.text).toContain('arriesga una vida');
    expect(last.options.map(option => option.id)).toEqual(['go', 'attempts', 'bye']);
  });

  it('warns about the life risk when retrying a passed challenge on its last attempt', () => {
    const base = {
      hasRealChallenge: true,
      passed: true,
      attemptState: 'COUNTED',
      attemptVerdict: 'PASSED',
      attemptsLeft: 1,
    };
    const risky = challengeTalk(i18n, ctx(base)).at(-1)!;
    expect(risky.text).toContain('arriesga una vida');
    expect(risky.options.map(option => option.id)).toContain('go');
    const recovery = challengeTalk(i18n, ctx({ ...base, livesPolicy: 'RECOVERY' })).at(-1)!;
    expect(recovery.text).not.toContain('arriesga una vida');
  });

  it('offers a theoretical review and attempts for a Motor-passed challenge', () => {
    const last = challengeTalk(
      i18n,
      ctx({
        hasRealChallenge: true,
        passed: true,
        attemptState: 'COUNTED',
        attemptVerdict: 'PASSED',
        attemptsLeft: 2,
        countedAttemptId: 'attempt-1',
      }),
    ).at(-1)!;
    expect(last.options.map(option => option.id)).toEqual(['review', 'attempts', 'go', 'bye']);
  });
});

describe('librarianTalk', () => {
  it('has nothing to show before any annex is read, and says where annexes come from', () => {
    const empty = { sectionTitle: 'Introducción', read: [], held: [] };
    const [intro, moon] = librarianTalk(i18n, { ...empty, annexSource: 'guardians' });
    expect(intro.text).toContain(i18n.t(LIBRARIAN.name));
    expect(intro.text).toContain('Biblioteca');
    expect(moon.text).toContain('Todavía no leíste ningún anexo');
    expect(moon.text).toContain('guardianes');
    expect(moon.options.map(o => o.id)).toEqual(['bye']);
    // Every other biome keeps its chests
    expect(librarianTalk(i18n, { ...empty, annexSource: 'chests' })[1].text).toContain('cofres');
    expect(librarianTalk(i18n, { ...empty, annexSource: 'none' })[1].text).not.toContain('cofres');
  });

  it('offers the annexes read again, and hands the unread ones of no challenge', () => {
    const last = librarianTalk(i18n, {
      sectionTitle: 'S',
      read: [annex('a', true)],
      held: [annex('a', true), annex('h')],
      annexSource: 'guardians',
    }).at(-1)!;
    expect(last.text).toContain('Tengo 1 anexo de la unidad para vos');
    expect(last.text).toContain('Tenés guardado 1 anexo:');
    expect(last.options.map(o => o.id)).toEqual(['annex:h', 'annex:a', 'bye']);
    expect(last.options[1].label).toBe('Releer 📄 Anexo a');
  });
});

describe('Archibaldo, the guide of every course', () => {
  it('the librarian introduces itself as Archibaldo', () => {
    const [intro] = librarianTalk(i18n, {
      character: LIBRARIAN,
      sectionTitle: 'Introducción',
      read: [],
      held: [],
      annexSource: 'chests',
    });
    expect(intro.text).toContain('Soy Archibaldo');
  });

  it('the keepers send the student to the librarian by that name', () => {
    const line = afterReadingLine(i18n, ctx(), 'Anexo a');
    expect(line.text).toContain('con Archibaldo, en la Biblioteca');
  });
});
