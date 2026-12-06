import { PlatformOrganization, organizationLogoSrc } from './platform-organizations.models';

/** Reasons an organization appears in the platform home review list, in display order. */
export type AttentionKind = 'incompleteBranding';

/** Organizations that share one review reason. */
export interface AttentionGroup {
  readonly kind: AttentionKind;
  readonly organizations: readonly PlatformOrganization[];
}

/** Organizations grouped by review reason, plus how many distinct organizations need a look. */
export interface Attention {
  readonly groups: readonly AttentionGroup[];
  readonly pending: number;
}

/**
 * Review reasons that hold for one organization, from the list fields alone.
 * A suspended organization is left out: its setup gaps wait until it is reactivated.
 */
function kindsOf(organization: PlatformOrganization): AttentionKind[] {
  if (organization.status === 'SUSPENDED') return [];
  const kinds: AttentionKind[] = [];
  if (!organizationLogoSrc(organization) || !organization.displayName?.trim()) {
    kinds.push('incompleteBranding');
  }
  return kinds;
}

/** Groups the organizations that need a look in one pass, skipping empty groups. */
export function attentionGroups(organizations: readonly PlatformOrganization[]): Attention {
  const buckets: Record<AttentionKind, PlatformOrganization[]> = {
    incompleteBranding: [],
  };
  let pending = 0;
  for (const organization of organizations) {
    const kinds = kindsOf(organization);
    if (kinds.length > 0) pending++;
    for (const kind of kinds) buckets[kind].push(organization);
  }
  const groups = (Object.keys(buckets) as AttentionKind[])
    .map(kind => ({ kind, organizations: buckets[kind] }))
    .filter(group => group.organizations.length > 0);
  return { groups, pending };
}
