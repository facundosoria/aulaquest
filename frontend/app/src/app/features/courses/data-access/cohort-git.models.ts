import { GenericSelectOption } from '@2026-p4-fe/ui';

/**
 * Supported Git provider for course cohorts (currently GitHub).
 */
export type GitProvider = 'GITHUB';

/**
 * Standard dropdown options for selecting a Git provider.
 */
export const GIT_PROVIDER_OPTIONS: GenericSelectOption[] = [
  { value: '', label: 'Sin integración Git' },
  { value: 'GITHUB', label: 'GitHub' },
];

/**
 * Representation of a cohort's safe Git configuration returned by
 * GET /api/course/course-cohorts/{courseCohortId}/git.
 */
export interface CohortGitConfigResponse {
  provider: GitProvider;
  organization?: string | null;
  configured: boolean;
  enabled: boolean;
  apiBaseUrl?: string;
}

/**
 * Response of POST /api/course/course-cohorts/{courseCohortId}/git/installations/github/start.
 * The browser navigates to `redirectUrl` to let the user choose and install the GitHub App.
 */
export interface CohortGitInstallationStartResponse {
  flowId: string;
  redirectUrl: string;
  expiresAt: string;
}

/**
 * Helper to determine whether a Git configuration response represents an active/configured integration.
 */
export function isCohortGitConfigured(config: CohortGitConfigResponse | null | undefined): boolean {
  if (!config) {
    return false;
  }
  return Boolean(config.configured && config.organization && config.organization.trim().length > 0);
}
