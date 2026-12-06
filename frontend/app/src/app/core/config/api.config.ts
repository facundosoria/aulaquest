/**
 * The one true door: everything goes through the API Gateway, nothing else is
 * reachable.
 *
 * Empty on purpose — every URL below is RELATIVE, so the browser sends it to
 * whatever origin served the app. That origin is the reverse proxy (`:3000`),
 * which forwards `/api/**` to the Gateway. Three consequences:
 *
 *   1. No CORS, ever. Same origin means no preflight, in dev and in prod alike.
 *   2. No per-environment build. The same bundle works behind any host name.
 *   3. The Gateway stops publishing a port, so nothing can bypass the proxy.
 *
 * An absolute `http://localhost:8080` here used to be the value, and it stopped
 * working the day the Gateway went behind the proxy: 8080 is not published any
 * more and the browser gets a connection refused.
 *
 * For `ng serve` on :4200, `proxy.conf.json` forwards `/api`
 * to `:8080` so relative URLs keep working without a separate build.
 */
export const API_BASE = '';

export const API = {
  publicOrganization: (slug: string) =>
    `${API_BASE}/api/users/public/organizations/${encodeURIComponent(slug)}`,
  login: `${API_BASE}/api/users/public/auth/login`,
  verify2fa: `${API_BASE}/api/users/public/auth/2fa/verify`,
  platformLogin: `${API_BASE}/api/users/public/platform/login`,
  platformVerify2fa: `${API_BASE}/api/users/public/platform/2fa/verify`,
  refresh: `${API_BASE}/api/users/public/auth/refresh`,
  platformRefresh: `${API_BASE}/api/users/public/platform/refresh`,
  // Platform twins of the public recovery and sign-in flows; the organization ones need a slug.
  platformGoogleLogin: `${API_BASE}/api/users/public/platform/google`,
  platformAlternateCode: `${API_BASE}/api/users/public/platform/2fa/alternate`,
  platformPasswordReset: `${API_BASE}/api/users/public/platform/password/reset`,
  platformPasswordResetSecondary: `${API_BASE}/api/users/public/platform/password/reset/secondary`,
  platformPasswordResetConfirm: `${API_BASE}/api/users/public/platform/password/reset/confirm`,
  logout: `${API_BASE}/api/users/auth/logout`,
  sessions: `${API_BASE}/api/users/auth/sessions`,
  session: (id: string) => `${API_BASE}/api/users/auth/sessions/${id}`,
  trustedDevices: `${API_BASE}/api/users/auth/trusted-devices`,
  // Professor's personal access tokens for AI agents (MCP): create, list, revoke.
  agentTokens: `${API_BASE}/api/users/auth/agent-tokens`,
  agentToken: (id: string) => `${API_BASE}/api/users/auth/agent-tokens/${id}`,
  trustedDevice: (id: string) => `${API_BASE}/api/users/auth/trusted-devices/${id}`,
  passwordChange: `${API_BASE}/api/users/auth/password/change`,
  passwordReset: `${API_BASE}/api/users/public/auth/password/reset`,
  passwordResetConfirm: `${API_BASE}/api/users/public/auth/password/reset/confirm`,
  registerStudent: `${API_BASE}/api/users/public/registration/student`,
  registerProfessor: `${API_BASE}/api/users/public/registration/professor`,
  registerGestor: `${API_BASE}/api/users/public/registration/gestor`,
  staffInvitationPeek: `${API_BASE}/api/users/public/staff-invitations/peek`,
  staffInvitationRegister: `${API_BASE}/api/users/public/staff-invitations/register`,
  staffInvitationAvatarUpload: `${API_BASE}/api/users/public/staff-invitations/avatar-upload`,
  staffInvitationVerifyOtp: `${API_BASE}/api/users/public/staff-invitations/verify-otp`,
  staffInvitationResendOtp: `${API_BASE}/api/users/public/staff-invitations/resend-otp`,
  notificationPreferences: `${API_BASE}/api/users/me/notification-preferences`,
  notificationPreference: (key: string) =>
    `${API_BASE}/api/users/me/notification-preferences/${encodeURIComponent(key)}`,
  staffInvitationResend: (id: string) =>
    `${API_BASE}/api/users/staff-invitations/${encodeURIComponent(id)}/resend`,
  activate: `${API_BASE}/api/users/public/registration/activate`,
  secondaryEmailConfirm: `${API_BASE}/api/users/public/registration/secondary-email/confirm`,
  alternateCode: `${API_BASE}/api/users/public/auth/2fa/alternate`,
  passwordResetSecondary: `${API_BASE}/api/users/public/auth/password/reset/secondary`,
  secondaryEmail: `${API_BASE}/api/users/me/secondary-email`,
  // Authenticator app (TOTP): status, setup, confirm, disable, recovery codes.
  totp: `${API_BASE}/api/users/me/totp`,
  // Google account: sign in (public) and link / confirm / unlink (signed in).
  googleLogin: `${API_BASE}/api/users/public/auth/google`,
  googleLink: `${API_BASE}/api/users/me/google-link`,
  resendActivation: `${API_BASE}/api/users/public/registration/resend-activation`,
  terms: `${API_BASE}/api/users/public/legal/terms`,
  termsVersion: (versionCode: string) =>
    `${API_BASE}/api/users/public/legal/terms/${encodeURIComponent(versionCode)}`,
  termsHistory: `${API_BASE}/api/users/public/legal/terms/history`,
  myTermsHistory: `${API_BASE}/api/users/me/terms/history`,
  acceptTerms: `${API_BASE}/api/users/me/terms/accept`,
  dismissTermsNotice: `${API_BASE}/api/users/me/terms/dismiss-notice`,
  dismissCancelledTermsNotice: `${API_BASE}/api/users/me/terms/dismiss-cancelled-notice`,
  revokeTerms: `${API_BASE}/api/users/me/terms/revoke`,
  rejectTerms: `${API_BASE}/api/users/me/terms/reject`,
  withdrawPreAcceptance: `${API_BASE}/api/users/me/terms/withdraw-pre-acceptance`,
  adminTermsVersions: `${API_BASE}/api/users/admin/legal/terms-versions`,
  adminTermsVersion: (id: string) =>
    `${API_BASE}/api/users/admin/legal/terms-versions/${encodeURIComponent(id)}`,
  adminTermsVersionSchedule: (id: string) =>
    `${API_BASE}/api/users/admin/legal/terms-versions/${encodeURIComponent(id)}/schedule`,
  adminTermsVersionCancel: (id: string) =>
    `${API_BASE}/api/users/admin/legal/terms-versions/${encodeURIComponent(id)}/cancel`,
  adminTermsAudit: `${API_BASE}/api/users/admin/legal/terms-audit`,
  adminLegalSettings: `${API_BASE}/api/users/admin/legal/settings`,
  adminOrganizationGitIntegration: `${API_BASE}/api/backoffice/git-integrations/organization-repository`,
  // `git_link_required` of the signed-in organization (Users). The organization comes from the
  // session; there is no platform-wide switch any more.
  myOrganizationGitLinkSettings: `${API_BASE}/api/users/me/organization/settings/git-link`,
  // Mascot of the signed-in organization (Users): which one and where it shows.
  myOrganizationMascotSettings: `${API_BASE}/api/users/me/organization/settings/mascot`,
  myOrganizationTrustedDevicesSettings: `${API_BASE}/api/users/me/organization/settings/trusted-devices`,
  // Public cohort invitation flow. The invitation token travels in the URL
  // fragment (`/invitation#token=...`), never as a query parameter.
  invitationPeek: `${API_BASE}/api/users/public/invitations/peek`,
  invitationAvatarUpload: `${API_BASE}/api/users/public/invitations/avatar-upload`,
  invitationRegister: `${API_BASE}/api/users/public/invitations/register`,
  invitationVerifyOtp: `${API_BASE}/api/users/public/invitations/verify-otp`,
  invitationResendOtp: `${API_BASE}/api/users/public/invitations/resend-otp`,
  invitationRedeem: `${API_BASE}/api/users/public/invitations/redeem`,
  me: `${API_BASE}/api/users/me`,
  meCapabilities: `${API_BASE}/api/users/me/capabilities`,
  onboarding: `${API_BASE}/api/users/me/onboarding`,
  // Own extended profile (country, city, time zone, bio, e-mail visibility, access times).
  profileDetails: `${API_BASE}/api/users/me/profile-details`,
  // Own successful logins, newest first. Paged: `page` (zero-based) and `size`.
  accessHistory: `${API_BASE}/api/users/me/access-history`,
  avatarUploadUrl: `${API_BASE}/api/users/me/avatar/upload-url`,
  avatar: `${API_BASE}/api/users/me/avatar`,
  bannerUploadUrl: `${API_BASE}/api/users/me/banner/upload-url`,
  banner: `${API_BASE}/api/users/me/banner`,
  profile: (id: string) => `${API_BASE}/api/users/profile/${id}`,
  /**
   * Profile of a student of a cohort the caller teaches: name, e-mail and legajo. users-service
   * asks Courses for the teaching assignment and the enrollment on every read; any other pair is 403.
   */
  profileInCohort: (id: string, cohortId: string) =>
    `${API_BASE}/api/users/profile/${encodeURIComponent(id)}/cohorts/${encodeURIComponent(cohortId)}`,
  // Profile card of another account; any signed-in role may read it, a STUDENT included.
  /** Extended profile of another account (read only, scoped by the caller's role). */
  otherProfileDetails: (id: string) =>
    `${API_BASE}/api/users/profile/${encodeURIComponent(id)}/details`,
  miniProfile: (id: string) => `${API_BASE}/api/users/profile/${encodeURIComponent(id)}/mini`,
  // POST up to 200 ids at once; only active accounts are found, the rest answer `found: false`.
  miniProfilesByIds: `${API_BASE}/api/users/profile/mini/by-ids`,
  // GET /api/users is the ADMIN/GESTOR directory (active accounts, newest first).
  users: `${API_BASE}/api/users`,
  myOrganizationEmailDomainsImpact: `${API_BASE}/api/users/me/organization/allowed-email-domains/impact`,
  platformOrganizations: `${API_BASE}/api/users/platform/organizations`,
  platformOrganization: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}`,
  platformOrganizationEmailDomains: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/allowed-email-domains`,
  platformOrganizationGitLinkSettings: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/settings/git-link`,
  platformOrganizationBranding: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/branding`,
  platformOrganizationLogoUploadUrl: `${API_BASE}/api/users/platform/organizations/logo/upload-url`,
  platformOrganizationLogo: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/logo`,
  suspendPlatformOrganization: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/suspend`,
  reactivatePlatformOrganization: (id: string) =>
    `${API_BASE}/api/users/platform/organizations/${encodeURIComponent(id)}/reactivate`,
  platformAccounts: `${API_BASE}/api/users/platform/accounts`,
  platformAccountInvitations: `${API_BASE}/api/users/platform/accounts/invitations`,
  platformAccountInvitation: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/invitations/${encodeURIComponent(id)}`,
  resendPlatformAccountInvitation: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/invitations/${encodeURIComponent(id)}/resend`,
  platformAccount: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}`,
  suspendPlatformAccount: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/suspend`,
  reactivatePlatformAccount: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/reactivate`,
  platformAccountAccess: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/access`,
  platformAccountEffectivePermissions: (id: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/effective-permissions`,
  platformAccountPack: (id: string, packId: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/packs/${encodeURIComponent(packId)}`,
  platformAccountPermission: (id: string, code: string) =>
    `${API_BASE}/api/users/platform/accounts/${encodeURIComponent(id)}/permissions/${encodeURIComponent(code)}`,
  organizationPermissionCatalogue: `${API_BASE}/api/users/permissions/catalogue`,
  platformPermissionCatalogue: `${API_BASE}/api/users/platform/permissions/catalogue`,
  organizationPacks: `${API_BASE}/api/users/packs`,
  organizationPack: (id: string) => `${API_BASE}/api/users/packs/${encodeURIComponent(id)}`,
  copyOrganizationPack: (id: string) =>
    `${API_BASE}/api/users/packs/${encodeURIComponent(id)}/copy`,
  organizationPackPermissions: (id: string) =>
    `${API_BASE}/api/users/packs/${encodeURIComponent(id)}/permissions`,
  organizationPackDefault: (id: string) =>
    `${API_BASE}/api/users/packs/${encodeURIComponent(id)}/default`,
  organizationPermissionRole: (role: string) =>
    `${API_BASE}/api/users/permissions/roles/${encodeURIComponent(role)}`,
  platformPacks: `${API_BASE}/api/users/platform/packs`,
  platformPack: (id: string) => `${API_BASE}/api/users/platform/packs/${encodeURIComponent(id)}`,
  platformPackPermissions: (id: string) =>
    `${API_BASE}/api/users/platform/packs/${encodeURIComponent(id)}/permissions`,
  platformPackDefault: (id: string) =>
    `${API_BASE}/api/users/platform/packs/${encodeURIComponent(id)}/default`,
  platformPermissionRole: (role: string) =>
    `${API_BASE}/api/users/platform/permissions/roles/${encodeURIComponent(role)}`,
  platformBasePacks: `${API_BASE}/api/users/platform/base-packs`,
  platformBasePackCatalogue: `${API_BASE}/api/users/platform/base-packs/catalogue`,
  platformBasePackHistory: `${API_BASE}/api/users/platform/base-packs/history`,
  platformBasePackPermission: (key: string, code: string) =>
    `${API_BASE}/api/users/platform/base-packs/${encodeURIComponent(key)}/permissions/${encodeURIComponent(code)}`,
  organizationAccountAccess: (id: string) =>
    `${API_BASE}/api/users/access/${encodeURIComponent(id)}`,
  organizationAccountEffectivePermissions: (id: string) =>
    `${API_BASE}/api/users/access/${encodeURIComponent(id)}/effective-permissions`,
  organizationAccountPack: (id: string, packId: string) =>
    `${API_BASE}/api/users/access/${encodeURIComponent(id)}/packs/${encodeURIComponent(packId)}`,
  organizationAccountPermission: (id: string, code: string) =>
    `${API_BASE}/api/users/access/${encodeURIComponent(id)}/permissions/${encodeURIComponent(code)}`,
  usersPaged: `${API_BASE}/api/users/paged`,
  // GET: ADMIN audit log of users-service (accounts, whitelist, invitations, service clients...).
  usersAdminAudit: `${API_BASE}/api/users/admin/audit`,
  userById: (id: string) => `${API_BASE}/api/users/${id}`,
  userRole: (id: string) => `${API_BASE}/api/users/${id}/role`,
  // whitelist: POST (ADMIN/GESTOR direct add) / GET (whitelist contents) — DEC-29.
  whitelist: `${API_BASE}/api/users/whitelist`,
  whitelistRequests: `${API_BASE}/api/users/whitelist/requests`,
  // Per-status counts of the review queue (ADMIN/GESTOR), without downloading the queue itself.
  whitelistRequestsSummary: `${API_BASE}/api/users/whitelist/requests/summary`,
  // One filtered page of the review queue (ADMIN/GESTOR): `status`, `page`, `size` (max 100).
  whitelistRequestsPaged: `${API_BASE}/api/users/whitelist/requests/paged`,
  whitelistRequestById: (id: string) => `${API_BASE}/api/users/whitelist/requests/${id}`,
  // Git provider linking (SPEC-git-provider-linking §9.5). The provider in the
  // URL is an encoded enum name: GITHUB, BITBUCKET or GITLAB.
  gitLinks: `${API_BASE}/api/users/me/git-links`,
  gitLinkStart: (provider: string) =>
    `${API_BASE}/api/users/me/git-links/${encodeURIComponent(provider)}/start`,
  gitLinkCallback: (provider: string) =>
    `${API_BASE}/api/users/me/git-links/${encodeURIComponent(provider)}/callback`,
  gitLinkByProvider: (provider: string) =>
    `${API_BASE}/api/users/me/git-links/${encodeURIComponent(provider)}`,
  // Market auctions of one course (tpi-market). Staff reads drafts and scheduled ones on
  // `/drafts`, open ones on the collection, and any one with its version on `/{id}`.
  marketAuctions: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions`,
  marketAuctionDrafts: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/drafts`,
  // Every auction of the course for staff, filtered, ordered and paged by the server.
  marketAuctionManage: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/manage`,
  marketAuction: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}`,
  marketAuctionDetail: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/detail`,
  marketAuctionSchedule: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/schedule`,
  marketAuctionCancel: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/cancel`,
  marketAuctionClose: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/close`,
  // TODO(backend): POST /auctions/{id}/open (open a draft now) is not in tpi-market yet.
  marketAuctionOpen: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/open`,
  marketAuctionBids: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/bids`,
  // Bid ranking of one auction as a student may see it (own row only when blind).
  marketAuctionRanking: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/ranking`,
  marketAuctionOwnBid: (courseId: string, auctionId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/auctions/${encodeURIComponent(auctionId)}/bids/mine`,
  // Market chests (tpi-market, US-12002 / US-12003 / US-12004). Professor management on `/chests`,
  // student catalog on `/catalog/chests`, purchase orders on `/catalog/chests/{chestId}/orders`.
  marketChests: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/chests`,
  marketChest: (courseId: string, chestId: string | number) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/chests/${encodeURIComponent(String(chestId))}`,
  marketChestPublish: (courseId: string, chestId: string | number) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/chests/${encodeURIComponent(String(chestId))}/publish`,
  marketChestDeactivate: (courseId: string, chestId: string | number) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/chests/${encodeURIComponent(String(chestId))}/deactivate`,
  marketStudentChests: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/catalog/chests`,
  marketStudentChest: (courseId: string, chestId: string | number) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/catalog/chests/${encodeURIComponent(String(chestId))}`,
  marketStudentChestPurchase: (courseId: string, chestId: string | number) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/catalog/chests/${encodeURIComponent(String(chestId))}/orders`,
  // Platform Admin Global Dashboards (Module G: U1 Users, C1 Courses, A2 Economy, M1 Market)
  adminUserStats: `${API_BASE}/api/users/admin/stats`,
  courseCohortsSummary: `${API_BASE}/api/course/course-cohorts/summary`,
  accountingEconomySummary: `${API_BASE}/api/accounting/economy/summary`,
  accountingCourseEconomySummary: (courseId: string) =>
    `${API_BASE}/api/accounting/courses/${encodeURIComponent(courseId)}/economy/summary`,
  // Robot skins the student bought (tpi-market): `{ owned: ['ROBOT_SKIN_RED'] }`.
  marketMyRobotSkins: `${API_BASE}/api/market/students/me/robot-skins`,
  marketSalesSummary: `${API_BASE}/api/market/sales/summary`,
  marketCourseSalesSummary: (courseId: string) =>
    `${API_BASE}/api/market/courses/${encodeURIComponent(courseId)}/sales/summary`,
  // Help center: the manual of the person's audience, read-only (`llm-service /api/llm/v1/help/features`).
  helpFeatures: `${API_BASE}/api/llm/v1/help/features`,
  helpFeature: (number: string) =>
    `${API_BASE}/api/llm/v1/help/features/${encodeURIComponent(number)}`,
  helpStepImage: (id: string) =>
    `${API_BASE}/api/llm/v1/help/step-images/${encodeURIComponent(id)}/content`,
  // Help: global chatbot manuals, one per audience (`llm-service /api/llm/v1/help/**`).
  helpManuals: `${API_BASE}/api/llm/v1/help/manuals`,
  helpManual: (id: string) => `${API_BASE}/api/llm/v1/help/manuals/${encodeURIComponent(id)}`,
  helpManualFile: (id: string) =>
    `${API_BASE}/api/llm/v1/help/manuals/${encodeURIComponent(id)}/file`,
  // Help chat: one turn per POST; `DELETE` closes the session and erases its history.
  helpChat: `${API_BASE}/api/llm/v1/help/chat`,
  helpChatSession: (sessionId: string) =>
    `${API_BASE}/api/llm/v1/help/chat/${encodeURIComponent(sessionId)}`,
} as const;
