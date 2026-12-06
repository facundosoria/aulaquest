import { effect, signal, Signal, untracked } from '@angular/core';

import { I18nPort } from '../../../../../core/i18n';

import { reasonGuide } from './ingestion-guidance';
import { eventLabel, sourceLabel } from './ingestion-labels';
import {
  IngestionFailureReason,
  IngestionSearch,
  IngestionSourceOverview,
  NO_SEARCH,
} from './ingestion-monitor.model';
import { foldText } from '../../../../../core/utils/fold-text';

/** Every failure reason, for the search by its visible name. */
const REASONS: readonly IngestionFailureReason[] = [
  'MALFORMED_ENVELOPE',
  'MISSING_IDENTIFIERS',
  'MISSING_PRODUCER',
  'ORGANIZATION_MISMATCH',
  'INVALID_PAYLOAD',
  'PROCESSING_ERROR',
];

/** How long the lists wait after the last key before they search. */
export const SEARCH_DEBOUNCE_MS = 300;

/**
 * The typed text once the admin stopped typing for `ms`, so each key does not send a request.
 * Clearing the field applies at once. Must be created in an injection context.
 */
export function debouncedText(source: () => string, ms = SEARCH_DEBOUNCE_MS): Signal<string> {
  const value = signal(untracked(source));
  effect(onCleanup => {
    const next = source();
    if (next.trim() === '') {
      value.set('');
      return;
    }
    const timer = setTimeout(() => value.set(next), ms);
    onCleanup(() => clearTimeout(timer));
  });
  return value.asReadonly();
}

/**
 * Turns what the admin typed into a search of the lists: the backend looks for the text in the
 * event type, and the sources, events and failure reasons whose name on screen contains it are
 * added as codes. The names are the ones the lists show, so the search finds what the admin reads,
 * never an identifier or a key. The events are the ones the sources had in the period.
 */
export function resolveIngestionSearch(
  typed: string,
  sources: readonly IngestionSourceOverview[],
  i18n: I18nPort,
): IngestionSearch {
  const text = typed.trim();
  if (text === '') {
    return NO_SEARCH;
  }
  const needle = foldText(text);
  const matches = (label: string): boolean => foldText(label).includes(needle);
  const types = new Set(sources.flatMap(source => source.eventTypes.map(count => count.eventType)));
  return {
    text,
    sourceTeams: sources
      .map(source => source.sourceTeam)
      .filter(team => matches(sourceLabel(team, i18n))),
    eventTypes: [...types].filter(type => matches(eventLabel(type, i18n))).sort(),
    reasons: REASONS.filter(reason => matches(i18n.t(reasonGuide(reason).labelKey))),
  };
}
