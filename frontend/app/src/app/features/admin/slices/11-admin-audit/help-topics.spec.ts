import { describe, expect, it } from 'vitest';

import en from '../../../../../assets/i18n/en.json';
import es from '../../../../../assets/i18n/es.json';
import pt from '../../../../../assets/i18n/pt.json';
import { ADMIN_AUDIT_HELP_SOURCES } from './help-sources';
import { ADMIN_AUDIT_HELP_TOPICS } from './help-topics';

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

describe('ADMIN_AUDIT_HELP_TOPICS', () => {
  const topics = Object.values(ADMIN_AUDIT_HELP_TOPICS);

  it('has a help for exactly the concepts the person approved', () => {
    // GIVEN / WHEN
    const topicKeys = Object.keys(ADMIN_AUDIT_HELP_TOPICS).sort();

    // THEN
    expect(topicKeys).toEqual(['beforeAfter', 'overview']);
  });

  for (const topic of topics) {
    it(`has the title and each step of "${topic.id}" written in Spanish and in English`, () => {
      // GIVEN
      const keys = [topic.titleKey, ...topic.stepKeys, ...(topic.staffKey ? [topic.staffKey] : [])];

      // WHEN
      const missingSpanish = keys.filter(key => textOf(es, key) === '');
      const missingEnglish = keys.filter(key => textOf(en, key) === '');

      // THEN
      expect(missingSpanish).toEqual([]);
      expect(missingEnglish).toEqual([]);
    });

    it(`keeps "${topic.id}" brief (one to three steps) and backs it with a source`, () => {
      // GIVEN
      const sources = ADMIN_AUDIT_HELP_SOURCES[topic.id as keyof typeof ADMIN_AUDIT_HELP_SOURCES];

      // WHEN / THEN
      expect(topic.stepKeys.length).toBeGreaterThanOrEqual(1);
      expect(topic.stepKeys.length).toBeLessThanOrEqual(3);
      expect(sources).toBeDefined();
      expect(sources?.length).toBeGreaterThanOrEqual(1);
    });
  }

  it('has sources for the topics that exist and for no other', () => {
    // GIVEN
    const sourceKeys = Object.keys(ADMIN_AUDIT_HELP_SOURCES).sort();
    const topicKeys = Object.keys(ADMIN_AUDIT_HELP_TOPICS).sort();

    // THEN
    expect(sourceKeys).toEqual(topicKeys);
  });

  it('does not repeat the id or the keys of another topic', () => {
    // GIVEN
    const uniqueIds = new Set(topics.map(topic => topic.id));
    const allKeys = topics.flatMap(topic => [
      topic.titleKey,
      ...topic.stepKeys,
      ...(topic.staffKey ? [topic.staffKey] : []),
    ]);
    const uniqueKeys = new Set(allKeys);

    // THEN
    expect(uniqueIds.size).toBe(topics.length);
    expect(uniqueKeys.size).toBe(allKeys.length);
  });
});

/**
 * The audit reads the history of the parameters of the ADMIN's organization (the Backoffice asks
 * for the organization of the session), so the texts that introduce it never call it global or
 * of the platform.
 */
describe("the audit help and the 'recent changes' help word it as the organization's", () => {
  const GLOBAL_OR_PLATFORM = /global|globais|globales|platform|plataforma/i;
  const LOCALES: [string, unknown, RegExp][] = [
    ['es', es, /organización/i],
    ['en', en, /organization/i],
    ['pt', pt, /organização/i],
  ];
  const INTRODUCTIONS = [
    'admin.backoffice.audit.help.overview.step1',
    'admin.backoffice.audit.help.overview.step2',
    'admin.backoffice.audit.help.overview.step3',
    'admin.backoffice.home.help.recentChanges.step1',
  ];

  for (const [locale, dictionary, organization] of LOCALES) {
    it(`mentionsNoGlobalOrPlatformParameters_${locale}`, () => {
      // GIVEN the texts that introduce the audit
      const texts = INTRODUCTIONS.map(key => textOf(dictionary, key));

      // WHEN / THEN each one is written, and none of them says global or platform
      expect(texts.every(text => text !== '')).toBe(true);
      expect(texts.filter(text => GLOBAL_OR_PLATFORM.test(text))).toEqual([]);
    });

    it(`saysTheParametersAreTheOrganizations_${locale}`, () => {
      // GIVEN / WHEN
      const audit = textOf(dictionary, 'admin.backoffice.audit.help.overview.step1');
      const recent = textOf(dictionary, 'admin.backoffice.home.help.recentChanges.step1');

      // THEN
      expect(audit).toMatch(organization);
      expect(recent).toMatch(organization);
    });
  }
});
