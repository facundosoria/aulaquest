import { I18nPort } from '../../../../../core/i18n';
import { teamName } from '../../../data-access/team-names';

const EVENT_TYPES_KEY = 'admin.backoffice.ingestion.eventTypes';
const VOCABULARY_KEY = 'admin.backoffice.ingestion.vocabulary';

/** Event types are SCREAMING_SNAKE_CASE; anything else never becomes part of a dictionary key. */
const TOKEN = /^[A-Z0-9_]+$/;

function humanizeFallback(type: string, i18n: I18nPort): string {
  if (!type || typeof type !== 'string') {
    return '';
  }
  const clean = type.trim();
  const tokens = clean
    .replace(/([a-z])([A-Z])/g, '$1_$2')
    .split(/[_\\-\s]+/)
    .filter(Boolean);

  if (tokens.length === 0) {
    return clean;
  }

  const translatedWords = tokens.map(token => {
    const upper = token.toUpperCase();
    const key = `${VOCABULARY_KEY}.${upper}`;
    return TOKEN.test(upper) && i18n.has(key) ? i18n.t(key) : token.toLowerCase();
  });

  const fullSentence = translatedWords.join(' ');
  return fullSentence.charAt(0).toUpperCase() + fullSentence.slice(1);
}

/**
 * Readable name of a source team, from the names every admin screen shares; an unknown code is
 * shown as the backend sent it.
 */
export function sourceLabel(sourceTeam: string, i18n: I18nPort): string {
  return teamName(sourceTeam, key => i18n.t(key));
}

/**
 * Readable name of an event type in the active language.
 * Known event types return exact canonical business labels.
 * Any unmapped event type is humanized and translated by vocabulary tokens
 * so that raw programming enums (SCREAMING_SNAKE_CASE) never leak to the UI.
 */
export function eventLabel(type: string, i18n: I18nPort): string {
  if (!type || typeof type !== 'string') {
    return '';
  }
  const key = `${EVENT_TYPES_KEY}.${type}`;
  return TOKEN.test(type) && i18n.has(key) ? i18n.t(key) : humanizeFallback(type, i18n);
}
