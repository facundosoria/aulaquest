import { OWNER_MICROSERVICE_KEYS } from './parameter-definition-creation.models';

/** Team code (`T03`) of a raw microservice code: `T03`, `T03_CHALLENGES` or `T03_ANYTHING`. */
const teamCodeOf = (normalized: string): string => normalized.split('_')[0];

/**
 * Formats a raw microservice code (e.g. 'T03', 'T03_CHALLENGES') into a readable label with its
 * team code ("Desafíos de Código (T03)"), named from the dictionaries through the owner options.
 * An unknown code is shown as it came.
 *
 * @param code raw code the parameter declares
 * @param translate i18n lookup of the label key of the team
 */
export function formatMicroserviceName(code: string, translate: (key: string) => string): string {
  const trimmed = code?.trim() ?? '';
  if (!trimmed) return '';
  const teamCode = teamCodeOf(trimmed.toUpperCase());
  const option = OWNER_MICROSERVICE_KEYS.find(opt => teamCodeOf(opt.value) === teamCode);
  if (!option) return trimmed;
  const label = translate(option.labelKey);
  return label && label !== option.labelKey ? `${label} (${teamCode})` : trimmed;
}

/**
 * Deduplicates and formats a list of microservices so that duplicate teams (e.g. ['T03', 'T03_CHALLENGES'])
 * produce only one readable item.
 *
 * @param codes raw codes the parameter declares
 * @param translate i18n lookup of the label key of each team
 */
export function formatMicroserviceList(
  codes: readonly string[],
  translate: (key: string) => string,
): string[] {
  const seen = new Set<string>();
  const result: string[] = [];

  for (const raw of codes) {
    if (!raw?.trim()) continue;
    // One item per team: 'T03' and 'T03_CHALLENGES' are the same one.
    const team = teamCodeOf(raw.trim().toUpperCase());
    if (!seen.has(team)) {
      seen.add(team);
      result.push(formatMicroserviceName(raw, translate));
    }
  }

  return result;
}
