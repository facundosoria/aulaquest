import type { GenericIconName } from '@2026-p4-fe/ui';

import type { CreditDirection, CreditMovementSource } from './ai-credit.models';

/** Who reads the movement: the student ("Te asignó el docente") or a teacher about a student. */
export type CreditMovementAudience = 'student' | 'teacher';

/** The fields of a movement, student or teacher projection, that decide how it is named. */
export interface CreditMovementLike {
  readonly direction: CreditDirection;
  readonly kind?: string;
  readonly domain: string | null;
  readonly source?: CreditMovementSource | null;
}

/** Translation key and icon of a movement, so it is recognized before it is read. */
export interface CreditMovementLabel {
  readonly key: string;
  readonly icon: GenericIconName;
}

const PREFIX = 'aiCredits.movements';

const SOURCE_ICONS: Readonly<Record<CreditMovementSource, GenericIconName>> = {
  INITIAL: 'star',
  PROFESSOR: 'user',
  ADMIN: 'plus',
  MARKET: 'store',
};

const DEBIT_DOMAIN_ICONS: Readonly<Record<string, GenericIconName>> = {
  tutor: 'bot',
  assistant: 'terminal',
};

const NOTEBOOK_USAGE = { domain: 'agent', icon: 'book' } as const;

const DEBIT_USAGE_BY_KIND: Readonly<
  Record<string, { readonly domain: string; readonly icon: GenericIconName }>
> = {
  NOTEBOOK_CONSUMPTION: NOTEBOOK_USAGE,
};

const USAGE_CATEGORY_ICONS: Readonly<Record<string, GenericIconName>> = {
  ...DEBIT_DOMAIN_ICONS,
  [NOTEBOOK_USAGE.domain]: NOTEBOOK_USAGE.icon,
};

/**
 * Plain name of a credit movement for the demo screens, without technical states:
 *
 * - an entry by its `source`: "Asignación inicial", "Te asignó el docente" (or "Asignación del
 *   docente" for a teacher), "Recarga" and "Compra en Mercado";
 * - a debit by its kind when known, then by its AI domain; other uses fall back to the generic label.
 * - an older llm-service without `source`: "Créditos recibidos" or "Uso de IA" by direction.
 *
 * @param movement the movement as the service sent it.
 * @param audience who reads it.
 * @returns its translation key and icon.
 */
export function creditMovementLabel(
  movement: CreditMovementLike,
  audience: CreditMovementAudience,
): CreditMovementLabel {
  const source = movement.source;
  if (source && Object.hasOwn(SOURCE_ICONS, source)) {
    const group = source === 'PROFESSOR' && audience === 'teacher' ? 'teacherSource' : 'source';
    return { key: `${PREFIX}.${group}.${source}`, icon: SOURCE_ICONS[source] };
  }
  if (movement.direction === 'DEBIT') {
    const { kind, domain } = movement;
    if (kind && Object.hasOwn(DEBIT_USAGE_BY_KIND, kind)) {
      const usage = DEBIT_USAGE_BY_KIND[kind];
      const group = audience === 'teacher' ? 'teacherUsage' : 'usage';
      return { key: `${PREFIX}.${group}.${usage.domain}`, icon: usage.icon };
    }
    return usageLabelByDomain(domain, DEBIT_DOMAIN_ICONS);
  }
  if (movement.direction === 'CREDIT') return { key: `${PREFIX}.received`, icon: 'plus' };
  return { key: `${PREFIX}.other`, icon: 'scroll' };
}

/**
 * Name of a category in the student's usage chart.
 *
 * @param domain the AI domain the service recorded (`tutor`, `assistant`...), if any.
 * @returns its translation key and icon; an unknown or missing domain is "Uso de IA".
 */
export function creditUsageLabel(domain: string | null | undefined): CreditMovementLabel {
  return usageLabelByDomain(domain, USAGE_CATEGORY_ICONS);
}

function usageLabelByDomain(
  domain: string | null | undefined,
  icons: Readonly<Record<string, GenericIconName>>,
): CreditMovementLabel {
  return domain && Object.hasOwn(icons, domain)
    ? { key: `${PREFIX}.usage.${domain}`, icon: icons[domain] }
    : { key: `${PREFIX}.usage.other`, icon: 'bot' };
}
