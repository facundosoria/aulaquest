import en from '../../../assets/i18n/en.json';
import es from '../../../assets/i18n/es.json';
import pt from '../../../assets/i18n/pt.json';
import { COMMUNITY_HELP_SOURCES } from './help-sources';
import { COMMUNITY_HELP_TOPICS } from './help-topics';

/** Reads a dot-separated key out of a nested dictionary; `undefined` when it is not there. */
function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
}

/** The text of a key, or an empty string when it is missing or not a text. */
function textOf(dictionary: unknown, key: string): string {
  const value = lookup(dictionary, key);
  return typeof value === 'string' ? value.trim() : '';
}

describe('COMMUNITY_HELP_TOPICS', () => {
  const topics = Object.values(COMMUNITY_HELP_TOPICS);

  it('has a help for exactly the concepts that exist', () => {
    expect(Object.keys(COMMUNITY_HELP_TOPICS).sort()).toEqual([
      'answers',
      'audit',
      'community',
      'firstResponse',
      'forums',
      'moderators',
      'reports',
      'validation',
      'yourAnswer',
    ]);
  });

  for (const topic of topics) {
    it(`has the title and each step of "${topic.id}" written in Spanish and in English`, () => {
      const keys = [topic.titleKey, ...topic.stepKeys, ...(topic.staffKey ? [topic.staffKey] : [])];
      expect(keys.filter(key => textOf(es, key) === '')).toEqual([]);
      expect(keys.filter(key => textOf(en, key) === '')).toEqual([]);
    });

    it(`keeps "${topic.id}" brief (one to three steps)`, () => {
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
    });
  }

  it('has the first response help written in Portuguese too', () => {
    const topic = COMMUNITY_HELP_TOPICS.firstResponse;
    const keys = [topic.titleKey, ...topic.stepKeys, ...(topic.staffKey ? [topic.staffKey] : [])];
    expect(keys.filter(key => textOf(pt, key) === '')).toEqual([]);
  });

  it('backs the first response help with the owner as source', () => {
    expect(COMMUNITY_HELP_SOURCES.firstResponse).toEqual([
      'defined by the module team, 2026-11-04',
    ]);
  });

  it('labels the first response stat without the statistical word', () => {
    expect(textOf(es, 'community.about.stats.median')).toBe('Primera respuesta');
    expect(textOf(en, 'community.about.stats.median')).toBe('First response');
    expect(textOf(pt, 'community.about.stats.median')).toBe('Primeira resposta');
  });

  it('backs the moderators help with a source', () => {
    expect(COMMUNITY_HELP_SOURCES.moderators.length).toBeGreaterThanOrEqual(1);
  });

  it('backs the forums and validation helps with sources', () => {
    expect(COMMUNITY_HELP_SOURCES.forums.length).toBeGreaterThanOrEqual(1);
    expect(COMMUNITY_HELP_SOURCES.validation.length).toBeGreaterThanOrEqual(1);
  });

  it('clarifies that only the question author accepts an answer', () => {
    expect(textOf(es, 'community.help.answers.step2')).toContain('Solo el autor de la pregunta');
    expect(textOf(en, 'community.help.answers.step2')).toContain('Only the question author');
    expect(textOf(pt, 'community.help.answers.step2')).toContain('Apenas o autor da pergunta');
  });

  // The `community` topic predates the sources file and belongs to another team.
  it('has sources only for the topics added with evidence', () => {
    expect(Object.keys(COMMUNITY_HELP_SOURCES)).toEqual([
      'reports',
      'audit',
      'moderators',
      'firstResponse',
      'forums',
      'validation',
    ]);
  });

  it('does not repeat the id or the keys of another topic', () => {
    const keys = topics.flatMap(topic => [
      topic.titleKey,
      ...topic.stepKeys,
      ...(topic.staffKey ? [topic.staffKey] : []),
    ]);
    expect(new Set(topics.map(topic => topic.id)).size).toBe(topics.length);
    expect(new Set(keys).size).toBe(keys.length);
  });
});
