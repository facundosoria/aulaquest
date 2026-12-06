import { AiDomain } from './ai-consumption.models';

/**
 * Translation keys of the domains: the dictionaries use camelCase keys, the service snake_case
 * values. The names follow `admin.llm.functions.<code>.name` whenever the domain runs through a
 * model function (tutor, agent, moderation — the chat moderator —, evaluator, generator, authoring, both graders, rag
 * and `assistant`, the domain of the code agent), so the same function is named the same way in
 * every screen; the rest name a scope (`personalizedChallenge`, `platform`) or the missing one
 * (`unattributed`).
 */
const DOMAIN_KEYS: Readonly<Record<AiDomain, string>> = {
  tutor: 'tutor',
  agent: 'agent',
  personalized_challenge: 'personalizedChallenge',
  evaluator: 'evaluator',
  rag: 'rag',
  moderation: 'moderation',
  generator: 'generator',
  authoring: 'authoring',
  open_answer_grader: 'openAnswerGrader',
  practical_grader: 'practicalGrader',
  calibration_copilot: 'calibrationCopilot',
  assistant: 'assistant',
  platform: 'platform',
  unattributed: 'unattributed',
};

/** Translation key of the name of a domain the closed list knows. */
export function domainLabelKey(domain: string): string {
  const key = Object.hasOwn(DOMAIN_KEYS, domain) ? DOMAIN_KEYS[domain as AiDomain] : 'unknown';
  return `admin.aiConsumption.domains.${key}`;
}

/**
 * Name of a domain as the screens show it.
 *
 * @param domain domain as the service sends it.
 * @param i18n translator of the screen.
 * @returns its translated name; none reported reads as unattributed, and an unknown domain
 *   uses a neutral translated label rather than an internal code.
 */
export function domainLabel(domain: string, i18n: { t(key: string): string }): string {
  if (!domain) {
    return i18n.t(domainLabelKey('unattributed'));
  }
  return i18n.t(domainLabelKey(domain));
}
