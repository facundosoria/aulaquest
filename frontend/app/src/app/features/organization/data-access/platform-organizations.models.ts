/** Lifecycle state exposed by the platform organization API. */
export type PlatformOrganizationStatus = 'ACTIVE' | 'SUSPENDED';

/** Invitation details returned when an organization is created or recovered. */
export interface InitialAdminInvitation {
  readonly id: string;
  readonly email: string;
  readonly role: string;
  readonly state: string;
  readonly expiresAt: string;
}

/** Organization fields returned by the platform API. Tokens are intentionally absent. */
export interface PlatformOrganization {
  readonly id: string;
  readonly slug: string;
  readonly name: string;
  readonly status: PlatformOrganizationStatus;
  readonly createdAt: string;
  readonly updatedAt: string;
  readonly initialAdminInvitationId: string | null;
  readonly initialAdminInvitation: InitialAdminInvitation | null;
  readonly allowedEmailDomains?: readonly string[];
  /** Branding fields are optional until Users ships them; consumers fall back to `name`. */
  readonly displayName?: string | null;
  readonly logoUrl?: string | null;
  readonly primaryColor?: string | null;
}

/** Name the tenant shows at sign-in: its display name when set, otherwise its registered name. */
export function organizationBrandName(organization: PlatformOrganization): string {
  const displayName = organization.displayName?.trim() ?? '';
  return displayName.length > 0 ? displayName : organization.name;
}

/** Logo URL for an avatar, or `undefined` when blank so the avatar falls back to initials. */
export function organizationLogoSrc(organization: PlatformOrganization): string | undefined {
  const logoUrl = organization.logoUrl?.trim() ?? '';
  return logoUrl.length > 0 ? logoUrl : undefined;
}

/** Request body for creating an organization and inviting its first administrator. */
export interface CreatePlatformOrganizationRequest {
  readonly slug: string;
  readonly name: string;
  readonly initialAdminEmail: string;
  readonly allowedEmailDomains?: readonly string[];
  readonly displayName?: string;
  /** Storage key of a logo already uploaded with a presigned url. */
  readonly logoKey?: string;
  /** Default accent as `#rrggbb`; without it the organization uses the theme's own. */
  readonly primaryColor?: string;
  /** Whether students must link a Git provider to finish onboarding; Users defaults to true when omitted. */
  readonly gitLinkRequired?: boolean;
}

/** Presigned upload target returned by users-service for an organization logo PUT. */
export interface OrganizationLogoUploadUrl {
  readonly url: string;
  readonly key: string;
  readonly expiresAt: string;
}

/**
 * Request body for PUT /platform/organizations/{id}/branding. Empty display name or color clear the field.
 * The logo is not part of it: omitting `logo_url` leaves the stored logo untouched (users-service keeps it),
 * so the logo changes only through the logo endpoints (upload, confirm, delete).
 */
export interface UpdatePlatformOrganizationBrandingRequest {
  readonly displayName: string | null;
  readonly primaryColor: string | null;
}

/** Direct paginated response from Users: GET /platform/organizations?page=&size=. */
export interface PlatformOrganizationPage {
  readonly items: readonly PlatformOrganization[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** Query controls for server-side platform organization pagination. */
export interface PlatformOrganizationsQuery {
  readonly page: number;
  readonly size: number;
}
