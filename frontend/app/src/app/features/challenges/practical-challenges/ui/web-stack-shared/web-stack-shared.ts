import type { GenericIconName } from '@2026-p4-fe/ui';

import type { I18nPort } from '../../../../../core/i18n';
import type { StackBlockCode } from '../../data-access/selection-compatibility';
import type { WebStackOption } from '../../data-access/technology-selection.models';

/** Glyph of the option that clears the choice: it names no stack of its own. */
export const NO_STACK_GLYPH: GenericIconName = 'minus';

/** Glyph of a stack whose framework is missing or one the screen draws no brand mark for. */
export const DEFAULT_STACK_GLYPH: GenericIconName = 'terminal';

/**
 * Brand mark of each framework family, so the two stacks the platform offers are told apart at a
 * glance. The kit glyph set carries no brand marks, so the marks are drawn as images.
 */
export const FRAMEWORK_BRANDS: Readonly<Record<string, string>> = {
  spring_boot: 'assets/icons/spring.svg',
  aspnet_core: 'assets/icons/dotnet.svg',
};

/** Copy of each framework the screen names, by its wire code. */
export const FRAMEWORK_KEYS: Readonly<Record<string, string>> = {
  spring_boot: 'webStackSelector.framework.springBoot',
  aspnet_core: 'webStackSelector.framework.aspNetCore',
};

/** Copy of a persistence the platform publishes no database for. */
export const NO_PERSISTENCE_KEY = 'webStackSelector.persistence.none';

/** Copy of each persistence the screen names; `none` is a value the backend publishes, not a gap. */
export const PERSISTENCE_KEYS: Readonly<Record<string, string>> = {
  none: NO_PERSISTENCE_KEY,
  jpa_h2: 'webStackSelector.persistence.jpaH2',
  efcore_sqlite: 'webStackSelector.persistence.efcoreSqlite',
};

/** Copy of a persistence the screen does not name yet: it never falls back to the wire code. */
export const UNKNOWN_PERSISTENCE_KEY = 'webStackSelector.persistence.unspecified';

/** Keys that move the choice, and the step they move it by. */
export const ARROW_STEPS: Readonly<Record<string, number>> = {
  ArrowDown: 1,
  ArrowRight: 1,
  ArrowUp: -1,
  ArrowLeft: -1,
};

/**
 * Wire code of a framework or a persistence, as the backend spells it: `spring-boot` and
 * `spring_boot` name the same stack, so the separators do not matter here.
 * @param value the value the stack publishes, or null when it publishes none
 * @returns the code to look up; empty when there is no value
 */
export function codeOf(value: string | null): string {
  return (value ?? '').trim().toLowerCase().replaceAll('-', '_');
}

/** Brand mark of the stack, by the framework family that identifies it; null when none does. */
export function brandOf(stack: WebStackOption): string | null {
  return FRAMEWORK_BRANDS[codeOf(stack.framework)] ?? null;
}

/**
 * Name of the framework, or null when the stack has none or the screen does not know its code
 * yet: callers then fall back to the language, and the wire code is never shown.
 */
export function frameworkNameOf(i18n: I18nPort, framework: string | null): string | null {
  const key = FRAMEWORK_KEYS[codeOf(framework)];
  return key ? i18n.t(key) : null;
}

/** Name of the persistence, in words; an absent value is no database, never an empty label. */
export function persistenceNameOf(i18n: I18nPort, persistence: string | null): string {
  const code = codeOf(persistence);
  if (!code) return i18n.t(NO_PERSISTENCE_KEY);
  return i18n.t(PERSISTENCE_KEYS[code] ?? UNKNOWN_PERSISTENCE_KEY);
}

/** The framework names the stack; a stack that publishes none reads as its language. */
export function stackTitleOf(i18n: I18nPort, stack: WebStackOption): string {
  return frameworkNameOf(i18n, stack.framework) ?? stack.technology;
}

/** Language and persistence in words, so the author compares stacks without reading codes. */
export function stackSummaryOf(i18n: I18nPort, stack: WebStackOption): string {
  return i18n.t('webStackSelector.summary', {
    language: stack.technology,
    persistence: persistenceNameOf(i18n, stack.persistence),
  });
}

/**
 * Why the platform does not offer a stack. The backend sends a code, so it is translated here; a code
 * this screen does not know yet reads as a generic "not available now".
 */
export function stackUnavailableReasonOf(i18n: I18nPort, stack: WebStackOption): string {
  const code = stack.reasonCode;
  if (!code) return i18n.t('webStackSelector.notOffered');
  const key = `webStackSelector.reasons.${code}`;
  return i18n.has(key) ? i18n.t(key) : i18n.t('webStackSelector.unavailable');
}

/**
 * Why a stack contradicts the current pick, in words: the language it runs is not the one the author
 * chose, or the project already uses a database this stack does not carry.
 * @param i18n translations
 * @param stack the stack being drawn
 * @param code the reason derived from the current selection
 * @returns the translated reason
 */
export function stackCompatibilityReasonOf(
  i18n: I18nPort,
  stack: WebStackOption,
  code: StackBlockCode,
): string {
  const key = `webStackSelector.compatibility.${code}`;
  return i18n.has(key)
    ? i18n.t(key, { technology: stack.technology })
    : i18n.t('webStackSelector.unavailable');
}

/** Full name of a stack: its framework (or language) and its persistence, e.g. "Spring Boot · JPA + H2". */
export function stackFullNameOf(i18n: I18nPort, stack: WebStackOption): string {
  return i18n.t('webStackChips.fullName', {
    framework: stackTitleOf(i18n, stack),
    persistence: persistenceNameOf(i18n, stack.persistence),
  });
}
