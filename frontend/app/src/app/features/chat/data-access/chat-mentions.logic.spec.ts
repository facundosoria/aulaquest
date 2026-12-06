import { describe, expect, it } from 'vitest';

import {
  MAX_MENTIONS,
  MentionCandidate,
  activeMentionQuery,
  filterMentionCandidates,
  insertMention,
  linkSegments,
  mentionSegments,
  mentionedUserIds,
} from './chat-mentions.logic';

const bruno: MentionCandidate = { userId: 'u-bruno', name: 'Bruno Pérez', role: 'STUDENT' };
const brenda: MentionCandidate = { userId: 'u-brenda', name: 'Brenda Gil', role: 'PROFESSOR' };
const ana: MentionCandidate = { userId: 'u-ana', name: 'Ana Álvarez', role: 'STUDENT' };

describe('chat mentions', () => {
  describe('activeMentionQuery', () => {
    it('reads the word typed after an @ that starts the text or follows a space', () => {
      expect(activeMentionQuery('@br', 3)).toEqual({ start: 0, query: 'br' });
      expect(activeMentionQuery('hola @br', 8)).toEqual({ start: 5, query: 'br' });
      expect(activeMentionQuery('hola @', 6)).toEqual({ start: 5, query: '' });
    });

    it('only looks at the text before the caret', () => {
      expect(activeMentionQuery('hola @bruno mirá', 8)).toEqual({ start: 5, query: 'br' });
    });

    it('ignores an e-mail address, a finished word and a missing caret', () => {
      expect(activeMentionQuery('usuario57@example.com', 11)).toBeNull();
      expect(activeMentionQuery('@bruno hola', 11)).toBeNull();
      expect(activeMentionQuery('sin arroba', 10)).toBeNull();
      expect(activeMentionQuery('@br', null)).toBeNull();
      expect(activeMentionQuery('@br', 0)).toBeNull();
    });
  });

  describe('filterMentionCandidates', () => {
    it('matches the start of any word of the name, ignoring case and accents', () => {
      expect(filterMentionCandidates([bruno, brenda, ana], 'BR')).toEqual([brenda, bruno]);
      expect(filterMentionCandidates([bruno, brenda, ana], 'alv')).toEqual([ana]);
      expect(filterMentionCandidates([bruno, brenda, ana], 'perez')).toEqual([bruno]);
    });

    it('lists everybody for an empty query, without the people already mentioned', () => {
      expect(filterMentionCandidates([bruno, brenda, ana], '', new Set(['u-bruno']))).toEqual([
        ana,
        brenda,
      ]);
    });

    it('caps the number of suggestions', () => {
      expect(filterMentionCandidates([bruno, brenda, ana], '', new Set(), 2)).toHaveLength(2);
    });
  });

  describe('insertMention', () => {
    it('replaces the typed query with the full name and a trailing space', () => {
      const result = insertMention('hola @br', 8, { start: 5, query: 'br' }, 'Bruno Pérez');

      expect(result).toEqual({ text: 'hola @Bruno Pérez ', caret: 18 });
    });

    it('keeps the text after the caret without doubling the space', () => {
      const result = insertMention('@br mirá', 3, { start: 0, query: 'br' }, 'Bruno Pérez');

      expect(result).toEqual({ text: '@Bruno Pérez mirá', caret: 13 });
    });
  });

  describe('mentionedUserIds', () => {
    const picked = new Map([
      ['u-bruno', 'Bruno Pérez'],
      ['u-ana', 'Ana Álvarez'],
    ]);

    it('keeps the people the text still mentions, also before punctuation', () => {
      expect(mentionedUserIds('@Bruno Pérez, mirá esto @Ana Álvarez!', picked)).toEqual([
        'u-bruno',
        'u-ana',
      ]);
    });

    it('drops a mention whose name was edited or removed', () => {
      expect(mentionedUserIds('@Bruno mirá esto', picked)).toEqual([]);
      expect(mentionedUserIds('mirá esto @Ana Álvarez', picked)).toEqual(['u-ana']);
    });

    it('never sends more than the maximum', () => {
      const many = new Map(
        Array.from({ length: MAX_MENTIONS + 2 }, (_, index) => [`u-${index}`, `Persona ${index}`]),
      );
      const text = [...many.values()].map(name => `@${name}`).join(' ');

      expect(mentionedUserIds(text, many)).toHaveLength(MAX_MENTIONS);
    });
  });

  describe('mentionSegments', () => {
    it('marks the people a message mentions, including back-to-back mentions', () => {
      expect(
        mentionSegments('hola @Bruno Pérez @Ana Álvarez, mirá', ['Bruno Pérez', 'Ana Álvarez']),
      ).toEqual([
        { text: 'hola ', mention: null },
        { text: '@Bruno Pérez', mention: 'Bruno Pérez' },
        { text: ' ', mention: null },
        { text: '@Ana Álvarez', mention: 'Ana Álvarez' },
        { text: ', mirá', mention: null },
      ]);
    });

    it('prefers the longer name and leaves unknown @words as text', () => {
      expect(mentionSegments('@Ana Gil y @Pedro', ['Ana', 'Ana Gil'])).toEqual([
        { text: '@Ana Gil', mention: 'Ana Gil' },
        { text: ' y @Pedro', mention: null },
      ]);
    });

    it('returns the whole text when nobody is mentioned', () => {
      expect(mentionSegments('mail usuario57@example.com', [])).toEqual([
        { text: 'mail usuario57@example.com', mention: null },
      ]);
    });
  });

  describe('linkSegments', () => {
    it('turns an http address into a link and keeps the punctuation after it', () => {
      expect(linkSegments('Mirá https://utn.edu.ar/guia, después.')).toEqual([
        { text: 'Mirá ', mention: null, href: null },
        { text: 'https://utn.edu.ar/guia', mention: null, href: 'https://utn.edu.ar/guia' },
        { text: ', después.', mention: null, href: null },
      ]);
    });

    it('leaves a mail address as text', () => {
      expect(linkSegments('escribí a usuario57@example.com')).toEqual([
        { text: 'escribí a usuario57@example.com', mention: null, href: null },
      ]);
    });
  });
});
