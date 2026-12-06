export interface OrganizationEmailDomains {
  readonly organizationId: string;
  readonly allowedEmailDomains: readonly string[];
}

export interface UpdateOrganizationEmailDomainsRequest {
  readonly allowedEmailDomains: readonly string[];
}

export interface UpdateMyOrganizationEmailDomainsRequest {
  readonly domains: readonly string[];
}

/** Optional impact fields added by M45; older servers may omit any of them. */
export interface OrganizationEmailDomainsImpact {
  readonly accountsTotal?: number;
  readonly accountsOutside?: number;
  readonly domainsInUseElsewhere?: Readonly<Record<string, number>>;
}

export interface ParsedEmailDomains {
  readonly domains: readonly string[];
  readonly invalid: readonly string[];
  readonly duplicates: readonly string[];
}

/** Normalizes one domain and validates the backend DNS-domain contract. */
export function normalizeAllowedEmailDomain(value: string): string | null {
  const domain = value.trim().toLowerCase().replace(/^@+/, '');
  return domain && isAllowedEmailDomain(domain) ? domain : null;
}

/** Normalizes an optional list and reports malformed and repeated DNS domains. */
export function parseAllowedEmailDomains(value: string | readonly string[]): ParsedEmailDomains {
  const entries = (typeof value === 'string' ? value.split(/[\r\n,]/) : value)
    .map(entry => entry.trim().toLowerCase().replace(/^@+/, ''))
    .filter(Boolean);
  const invalid = entries.filter(entry => !isAllowedEmailDomain(entry));
  const seen = new Set<string>();
  const duplicates = new Set<string>();
  for (const entry of entries) {
    if (!isAllowedEmailDomain(entry)) continue;
    if (seen.has(entry)) duplicates.add(entry);
    seen.add(entry);
  }
  return {
    domains: [...new Set(entries.filter(isAllowedEmailDomain))],
    invalid: [...new Set(invalid)],
    duplicates: [...duplicates],
  };
}

function isAllowedEmailDomain(value: string): boolean {
  if (value.length > 253) return false;
  const labels = value.split('.');
  return (
    labels.length > 1 &&
    labels.every(
      label =>
        label.length >= 1 && label.length <= 63 && /^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$/.test(label),
    )
  );
}
