import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../core/models/problem-details.model';
import {
  liveNotes,
  normalizeNoteText,
  noteCandidates,
  noteLength,
  notesProblemKey,
  noteTiles,
  reconcileNotes,
  validNoteText,
} from './notes.logic';
import { EphemeralNote } from './notes.models';

const OWNER = '00000000-0000-4000-8000-000000000001';
const PEER = '00000000-0000-4000-8000-000000000002';
const NOW = Date.parse('2026-10-21T12:00:00Z');
const note = (id: string, authorId = OWNER): EphemeralNote => ({
  id,
  authorId,
  text: 'Working on the exercise',
  createdAt: '2026-10-20T12:01:00Z',
  expiresAt: '2026-10-21T12:01:00Z',
});

describe('Notes text guidance', () => {
  it('counts extended graphemes, not UTF-16 units, including flags and ZWJ emoji', () => {
    expect(noteLength('e\u0301🇦🇷👨‍👩‍👧‍👦')).toBe(3);
    expect(validNoteText('👨‍👩‍👧‍👦'.repeat(40))).toBe(true);
    expect(validNoteText('👨‍👩‍👧‍👦'.repeat(41))).toBe(false);
  });
  it.each([
    ' ',
    '\u200b',
    '\u0301',
    '<script>hidden()</script>',
    '\ud800',
    'hello\u0000',
    'a'.repeat(41),
    'a' + ' '.repeat(4096),
  ])('rejects invalid plain text %j', value => {
    expect(validNoteText(value)).toBe(false);
  });

  it.each([
    ['  One\n\nTwo\rThree\r\nFour  ', 'One Two Three Four'],
    ['  One\t Two\u00a0Three  ', 'One Two Three'],
    ['<b>Hello</b><br><div>world 👩🏽‍💻</div>', 'Hello world 👩🏽‍💻'],
    ['<script>alert(1)</script><style>secret</style><p>Visible</p>', 'Visible'],
    [
      '<template>hidden</template><span hidden>secret</span><span aria-hidden="true">secret</span>OK',
      'OK',
    ],
    ['<span style="display:none">secret</span><img src="/never-fetch" onerror="alert(1)">OK', 'OK'],
    ['<svg><text>hidden</text></svg><iframe>secret</iframe>OK', 'OK'],
    ['<b>&lt;script&gt;hidden()&lt;/script&gt;Visible</b>', 'Visible'],
    ['<!-- secret --><div>Hello<br>world', 'Hello world'],
    ['2 < 3 > 1; a < b; x > y; a < b > c', '2 < 3 > 1; a < b; x > y; a < b > c'],
    ['e\u0301 🇦🇷 👨‍👩‍👧‍👦', 'e\u0301 🇦🇷 👨‍👩‍👧‍👦'],
  ])('normalizes safely and consistently: %j', (raw, expected) => {
    expect(normalizeNoteText(raw)).toBe(expected);
    expect(normalizeNoteText(expected)).toBe(expected);
    expect(noteLength(raw)).toBe(noteLength(expected));
    expect(validNoteText(raw)).toBe(true);
  });

  it('uses the effective normalized limit instead of markup and pasted whitespace length', () => {
    expect(validNoteText('<b>' + '👩🏽‍💻'.repeat(40) + '</b>\n\n')).toBe(true);
    expect(noteLength('<b>' + '👩🏽‍💻'.repeat(40) + '</b>\n\n')).toBe(40);
    expect(validNoteText('<b>' + '👩🏽‍💻'.repeat(41) + '</b>')).toBe(false);
    expect(document.querySelector('img[src="/never-fetch"]')).toBeNull();
  });
});

describe('Notes read reconciliation', () => {
  it('R01: a pre-publication GET cannot replace a confirmed publication', () => {
    const confirmed = note('new');
    const result = reconcileNotes(
      { notes: [confirmed], ownRevision: 2 },
      [note('old'), note('peer', PEER)],
      1,
      OWNER,
    );
    expect(result.notes.find(item => item.authorId === OWNER)).toEqual(confirmed);
    expect(result.notes.find(item => item.authorId === PEER)?.id).toBe('peer');
  });

  it('R01: a pre-deletion GET cannot resurrect the deleted own note', () => {
    expect(
      reconcileNotes({ notes: [], ownRevision: 3 }, [note('deleted')], 2, OWNER).notes,
    ).toEqual([]);
  });

  it('accepts a read started after confirmation, including a change from another tab', () => {
    expect(
      reconcileNotes({ notes: [note('old')], ownRevision: 2 }, [note('other-tab')], 2, OWNER)
        .notes[0].id,
    ).toBe('other-tab');
  });

  it('R02: expires at the exclusive boundary, including after a long idle period', () => {
    const expiring = note('expiring');
    expect(liveNotes([expiring], NOW)).toHaveLength(1);
    expect(liveNotes([expiring], NOW + 60_000)).toEqual([]);
    expect(liveNotes([expiring], NOW + 86_400_000)).toEqual([]);
  });
});

describe('Notes cohort candidates', () => {
  it('keeps the full stable candidate cursor and excludes self, nonacademic and malformed ids', () => {
    const people = [
      { userId: OWNER, name: 'Self', role: 'STUDENT' },
      { userId: 'bad-id', name: 'Unknown', role: 'PROFESSOR' },
      { userId: PEER, name: 'Admin', role: 'ADMIN' },
      ...Array.from({ length: 23 }, (_, index) => ({
        userId: `00000000-0000-4000-8000-${String(index + 10).padStart(12, '0')}`,
        name: 'Peer',
        role: 'STUDENT',
      })),
    ];
    people.splice(4, 0, people[3]);
    const result = noteCandidates(people, OWNER);
    expect(result).toHaveLength(23);
    expect(new Set(result).size).toBe(23);
    expect(result).not.toContain(OWNER);
    expect(result).not.toContain(PEER);
    expect(result).not.toContain('bad-id');
  });
});

describe('Notes identity', () => {
  it('R04: uses the existing authenticated avatar and always places its author first', () => {
    const rows = noteTiles(
      [note('peer', PEER), note('own')],
      { id: OWNER, firstName: 'Ana', lastName: 'Pérez', avatarUrl: '/existing-photo' },
      [{ userId: PEER, name: 'Lee', role: 'STUDENT' }],
      'Participant',
    );
    expect(rows[0]).toMatchObject({
      authorId: OWNER,
      name: 'Ana Pérez',
      avatarUrl: '/existing-photo',
      own: true,
    });
    expect(rows[1].name).toBe('Lee');
  });

  it('R04: leaves the kit initials fallback available without a photo or profile request', () => {
    const rows = noteTiles(
      [],
      { id: OWNER, firstName: 'Ana', lastName: 'Pérez', avatarUrl: null },
      [],
      'Participant',
    );
    expect(rows).toHaveLength(1);
    expect(rows[0].avatarUrl).toBeUndefined();
    expect(rows[0].name).toBe('Ana Pérez');
    expect(rows[0].note).toBeNull();
  });
});

describe('Notes typed problems', () => {
  it.each([
    ['notes-unavailable', 'unavailable'],
    ['too-many-attempts', 'rateLimited'],
    ['access-denied', 'forbidden'],
    ['validation', 'validation'],
    ['pending-account', 'account'],
  ])('R03: maps interceptor ApiError %s to localized copy', (slug, key) => {
    const problem = {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: 'Technical title',
      detail: 'Do not display this',
      status: 503,
    } as ProblemDetails;
    expect(notesProblemKey(new ApiError(problem, null))).toBe(`chat.notes.errors.${key}`);
    expect(notesProblemKey(new HttpErrorResponse({ status: 503, error: problem }))).toBe(
      `chat.notes.errors.${key}`,
    );
  });

  it('uses a localized fallback for unknown and network errors', () => {
    expect(notesProblemKey(new Error('private technical detail'))).toBe(
      'chat.notes.errors.generic',
    );
  });
});
