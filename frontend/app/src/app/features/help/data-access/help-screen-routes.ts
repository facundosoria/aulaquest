import { HelpAudience } from './help-manual.models';

/**
 * Screen each manual guide describes, by manual number: the manual only says where a screen is in
 * words, so the app keeps the route. A guide with no entry shows no "open screen" button. Paths
 * are relative to the organization.
 */
export const HELP_SCREEN_ROUTES: Readonly<
  Partial<Record<HelpAudience, Readonly<Record<string, string>>>>
> = {
  ADMIN: {
    '12.1': '/admin',
    '12.2': '/admin/alerts',
    '12.3': '/admin/alerts',
    '12.5': '/admin/ingestion',
    '12.6': '/admin/reports/academic-summary',
    '12.7': '/admin/reports/teacher',
    '12.8': '/admin/reports/teacher',
    '12.9': '/admin/reports/kpis',
    '12.10': '/admin/reports/builder',
    '12.11': '/admin/reports/builder',
    '12.12': '/admin/audit',
    '12.15': '/admin/parameters',
    '12.16': '/admin/settings',
  },
};

export function helpScreenRoute(audience: HelpAudience, number: string): string | null {
  return HELP_SCREEN_ROUTES[audience]?.[number] ?? null;
}
