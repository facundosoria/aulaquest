import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../core/models/problem-details.model';
import { EphemeralNote, NoteIdentity, NotePerson, NotesSnapshot, NoteTile } from './notes.models';

export const NOTES_PEER_LIMIT = 20;
export const NOTES_TEXT_LIMIT = 40;

export function reconcileNotes(
  current: NotesSnapshot,
  incoming: readonly EphemeralNote[],
  readRevision: number,
  ownerId: string,
): NotesSnapshot {
  const notes =
    readRevision < current.ownRevision
      ? [
          ...current.notes.filter(note => note.authorId === ownerId),
          ...incoming.filter(note => note.authorId !== ownerId),
        ]
      : incoming;
  return { notes, ownRevision: current.ownRevision };
}

export function liveNotes(notes: readonly EphemeralNote[], now: number): readonly EphemeralNote[] {
  return notes.filter(note => Date.parse(note.expiresAt) > now);
}

export function isNoteUuid(value: string | null | undefined): value is string {
  return !!value && /^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i.test(value);
}

/** Candidate hints only. Users independently authorizes every requested person. */
export function noteCandidates(people: readonly NotePerson[], ownerId: string): readonly string[] {
  return [
    ...new Set(
      people
        .filter(
          person =>
            person.userId.toLowerCase() !== ownerId.toLowerCase() &&
            isNoteUuid(person.userId) &&
            (person.role === 'STUDENT' || person.role === 'PROFESSOR'),
        )
        .map(person => person.userId.toLowerCase()),
    ),
  ];
}

export function noteTiles(
  notes: readonly EphemeralNote[],
  owner: NoteIdentity,
  people: readonly NotePerson[],
  unknownName: string,
): readonly NoteTile[] {
  return [
    {
      authorId: owner.id,
      name: `${owner.firstName} ${owner.lastName}`.trim() || unknownName,
      avatarUrl: owner.avatarUrl?.trim() ? owner.avatarUrl.trim() : undefined,
      own: true,
      note: notes.find(note => note.authorId === owner.id) ?? null,
    },
    ...notes
      .filter(note => note.authorId !== owner.id)
      .map(note => {
        const name = people.find(person => person.userId === note.authorId)?.name.trim();
        return {
          authorId: note.authorId,
          name: name && name !== note.authorId ? name : unknownName,
          own: false,
          note,
        };
      }),
  ];
}

export function notesProblemKey(error: unknown): string {
  const problem: unknown =
    error instanceof ApiError
      ? error.problem
      : error instanceof HttpErrorResponse
        ? error.error
        : null;
  const type =
    problem && typeof problem === 'object' && 'type' in problem && typeof problem.type === 'string'
      ? problem.type.split('/').pop()
      : null;
  let key: string;
  switch (type) {
    case 'notes-unavailable':
    case 'service-unavailable':
      key = 'unavailable';
      break;
    case 'too-many-attempts':
      key = 'rateLimited';
      break;
    case 'access-denied':
    case 'invalid-audience':
      key = 'forbidden';
      break;
    case 'validation':
    case 'validation-failed':
      key = 'validation';
      break;
    case 'pending-account':
    case 'password-change-required':
    case 'onboarding-pending':
    case 'terms-pending':
    case 'not-authenticated':
    case 'session-closed':
    case 'session-superseded':
      key = 'account';
      break;
    default:
      key = 'generic';
  }
  return `chat.notes.errors.${key}`;
}

const graphemes = new Intl.Segmenter(undefined, { granularity: 'grapheme' });
const nonTextElements = new Set([
  'SCRIPT',
  'STYLE',
  'TEMPLATE',
  'NOSCRIPT',
  'HEAD',
  'TITLE',
  'IFRAME',
  'OBJECT',
  'EMBED',
  'SVG',
  'MATH',
  'CANVAS',
  'AUDIO',
  'VIDEO',
  'SELECT',
]);
const separatingElements = new Set([
  'BR',
  'HR',
  'ADDRESS',
  'ARTICLE',
  'ASIDE',
  'BLOCKQUOTE',
  'DIV',
  'DL',
  'DT',
  'DD',
  'FIELDSET',
  'FIGCAPTION',
  'FIGURE',
  'FOOTER',
  'FORM',
  'H1',
  'H2',
  'H3',
  'H4',
  'H5',
  'H6',
  'HEADER',
  'LI',
  'MAIN',
  'NAV',
  'OL',
  'P',
  'PRE',
  'SECTION',
  'TABLE',
  'TD',
  'TH',
  'TR',
  'UL',
]);

/** Extract plain text in an inert fragment; untrusted nodes never enter the document. */
export function normalizeNoteText(text: string): string {
  const collapse = (value: string): string => value.replace(/\s+/gu, ' ').trim();
  let current = collapse(text);
  // Oversized input stays invalid without spending time parsing arbitrary pasted documents.
  if (text.length > 4096) return current;
  const read = (node: Node): string => {
    if (node.nodeType === Node.TEXT_NODE) return node.textContent ?? '';
    if (!(node instanceof HTMLElement)) return '';
    if (
      nonTextElements.has(node.tagName) ||
      node.hidden ||
      node.hasAttribute('inert') ||
      node.getAttribute('aria-hidden')?.toLowerCase() === 'true' ||
      node.style.display === 'none' ||
      ['hidden', 'collapse'].includes(node.style.visibility) ||
      node.style.opacity === '0'
    )
      return ' ';
    const content = Array.from(node.childNodes, read).join('');
    return separatingElements.has(node.tagName) ? ` ${content} ` : content;
  };
  // Decoded nested markup must also be removed, keeping repeated normalization idempotent.
  while (current.includes('<')) {
    const fragment = document.createElement('template');
    fragment.innerHTML = current;
    if (!Array.from(fragment.content.childNodes).some(node => node.nodeType !== Node.TEXT_NODE))
      break;
    const next = collapse(Array.from(fragment.content.childNodes, read).join(''));
    if (next === current) break;
    current = next;
  }
  return current;
}

export function noteLength(text: string): number {
  return [...graphemes.segment(normalizeNoteText(text))].length;
}

/** Validate the effective text and bound the original input; the server remains authoritative. */
export function validNoteText(text: string): boolean {
  return prepareNoteText(text).valid;
}

/** Prepare one consistent counter, validation result and plain-text mutation payload. */
export function prepareNoteText(text: string): { text: string; length: number; valid: boolean } {
  const normalized = normalizeNoteText(text);
  const length = [...graphemes.segment(normalized)].length;
  const valid =
    text.length <= 4096 &&
    !/[\p{Cc}\p{Cs}]/u.test(text.replace(/[\t\n\r]/gu, '')) &&
    length <= NOTES_TEXT_LIMIT &&
    /[^\s\p{Cf}\p{Cc}\p{Cs}\p{M}]/u.test(normalized) &&
    !/[\p{Cc}\p{Cs}]/u.test(normalized);
  return { text: normalized, length, valid };
}
