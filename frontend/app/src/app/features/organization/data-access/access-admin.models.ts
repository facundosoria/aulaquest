export type AccessScope = 'organization' | 'platform';

/** Role values accepted by the Users permission catalogue endpoints. */
export type PermissionRole = 'STUDENT' | 'PROFESSOR' | 'GESTOR' | 'ADMIN' | 'PLATFORM_SUPER_ADMIN';

export type PermissionEffect = 'ALLOW' | 'DENY';

export interface PermissionCatalogueItem {
  readonly code: string;
  readonly label: string;
  readonly description: string;
  readonly scope: string;
  readonly service: string;
  readonly labelEn?: string;
  readonly descriptionEn?: string;
}

export interface PermissionPack {
  readonly id: string;
  readonly key: string;
  readonly name: string;
  readonly description: string | null;
  readonly kind: string;
  readonly holderKind: string;
  readonly organizationId: string | null;
  readonly copiedFromPackId: string | null;
  readonly permissions: readonly string[];
  readonly nameEs?: string;
  readonly nameEn?: string;
  readonly descriptionEs?: string;
  readonly descriptionEn?: string;
  readonly defaultForRole?: PermissionRole | boolean | null;
  /** True when the caller's organization overrides this factory pack. */
  readonly customized?: boolean;
}

export type PermissionSourceType = 'ROLE_PACK' | 'PACK' | 'DIRECT';

export interface PermissionAccessSource {
  readonly type: PermissionSourceType;
  readonly packId?: string;
  readonly packName?: string;
  readonly effect?: PermissionEffect;
}

export interface PermissionAccountSummary {
  readonly displayName?: string;
  readonly email?: string;
  readonly role?: PermissionRole;
  readonly status?: string;
}

export interface RolePermissionPack {
  readonly role: PermissionRole;
  readonly pack: PermissionPack;
}

export interface PermissionCodeGroup {
  readonly key: string;
  readonly codes: readonly string[];
}

/** Groups permission codes by their `segment.entity` namespace, retaining each full action code. */
export function groupPermissionCodes(codes: readonly string[]): PermissionCodeGroup[] {
  const groups = new Map<string, string[]>();
  for (const code of [...new Set(codes)].sort((left, right) => left.localeCompare(right))) {
    const segments = code.split('.');
    const key = segments.length >= 3 ? segments.slice(0, 2).join('.') : code;
    const group = groups.get(key) ?? [];
    group.push(code);
    groups.set(key, group);
  }
  return [...groups].map(([key, groupedCodes]) => ({ key, codes: groupedCodes }));
}

export interface AccountAccess {
  readonly userId: string;
  readonly packs: readonly PermissionPack[];
  readonly extras: readonly string[];
  readonly denials: readonly string[];
  readonly account?: PermissionAccountSummary;
  readonly sources?: Readonly<Record<string, readonly PermissionAccessSource[]>>;
}

export interface EffectivePermissions {
  readonly userId: string;
  readonly organizationId: string | null;
  readonly version: number;
  readonly permissions: readonly string[];
}

export interface CreateOrganizationPackRequest {
  readonly name: string;
  readonly description: string;
  readonly permissions: readonly string[];
}

export interface CopyOrganizationPackRequest {
  readonly name: string;
}

export interface PlatformAccount {
  readonly id: string;
  readonly email: string;
  readonly role: 'ADMIN';
  readonly status: 'ACTIVE' | 'SUSPENDED';
  readonly organizationId: null;
  readonly createdAt: string;
}

export interface PlatformAccountPage {
  readonly items: readonly PlatformAccount[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** The person registers from the link in the mail and picks their own name and password. */
export interface InvitePlatformAccountRequest {
  readonly email: string;
  /** Platform packs given once the account registers. */
  readonly packIds: readonly string[];
}

/** An invitation that has not been redeemed yet. */
export interface PlatformAccountInvitation {
  readonly id: string;
  readonly email: string;
  readonly state: 'ISSUED' | 'REGISTERING' | 'OTP_PENDING';
  readonly packIds: readonly string[];
  readonly expiresAt: string;
  readonly createdAt: string;
}

export interface PlatformAccountsQuery {
  readonly page: number;
  readonly size: number;
}

/** What happened to a base pack permission: by a platform administrator, or seeded from the registry. */
export type BasePackHistoryAction = 'ADDED' | 'REMOVED' | 'SEEDED';

/** One change to a base pack, newest first in the history. */
export interface BasePackHistoryEntry {
  readonly id: string;
  readonly packKey: string | null;
  readonly code: string;
  readonly action: BasePackHistoryAction;
  readonly actorId: string | null;
  readonly actorName: string | null;
  readonly createdAt: string;
}
