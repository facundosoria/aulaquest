import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the system settings screen, one per group. The texts live in the
 * `admin.settings.help.*` dictionaries. Only what the platform does today is said: what the
 * report screens (S3-22, S3-24) and `core/format` (S3-12) will do is added when they ship. The
 * evidence behind each text is in `help-sources.ts`, which only the spec reads, so it does not
 * travel in the bundle.
 */
export const SYSTEM_SETTINGS_HELP_TOPICS: Readonly<
  Record<
    | 'overview'
    | 'organization'
    | 'region'
    | 'formats'
    | 'reportPeriod'
    | 'gitLink'
    | 'organizationGit'
    | 'trustedDevices'
    | 'viewMode',
    HelpTopic
  >
> = {
  organizationGit: {
    id: 'organizationGit',
    titleKey: 'admin.settings.organizationGit.title',
    stepKeys: [
      'admin.settings.help.organizationGit.step1',
      'admin.settings.help.organizationGit.step2',
      'admin.settings.help.organizationGit.step3',
    ],
    staffKey: 'admin.settings.help.organizationGit.staff',
  },
  overview: {
    id: 'overview',
    titleKey: 'admin.settings.help.overview.title',
    stepKeys: ['admin.settings.help.overview.step1', 'admin.settings.help.overview.step2'],
    staffKey: 'admin.settings.help.overview.staff',
  },
  organization: {
    id: 'organization',
    titleKey: 'admin.settings.help.organization.title',
    stepKeys: ['admin.settings.help.organization.step1', 'admin.settings.help.organization.step2'],
    staffKey: 'admin.settings.help.organization.staff',
  },
  region: {
    id: 'region',
    titleKey: 'admin.settings.help.region.title',
    stepKeys: ['admin.settings.help.region.step1', 'admin.settings.help.region.step2'],
    staffKey: 'admin.settings.help.region.staff',
  },
  formats: {
    id: 'formats',
    titleKey: 'admin.settings.help.formats.title',
    stepKeys: ['admin.settings.help.formats.step1', 'admin.settings.help.formats.step2'],
  },
  reportPeriod: {
    id: 'reportPeriod',
    titleKey: 'admin.settings.help.reportPeriod.title',
    stepKeys: ['admin.settings.help.reportPeriod.step1', 'admin.settings.help.reportPeriod.step2'],
    staffKey: 'admin.settings.help.reportPeriod.staff',
  },
  trustedDevices: {
    id: 'trustedDevices',
    titleKey: 'admin.settings.help.trustedDevices.title',
    stepKeys: [
      'admin.settings.help.trustedDevices.step1',
      'admin.settings.help.trustedDevices.step2',
      'admin.settings.help.trustedDevices.step3',
    ],
  },
  gitLink: {
    id: 'gitLink',
    titleKey: 'admin.settings.help.gitLink.title',
    stepKeys: [
      'admin.settings.help.gitLink.step1',
      'admin.settings.help.gitLink.step2',
      'admin.settings.help.gitLink.step3',
    ],
    staffKey: 'admin.settings.help.gitLink.staff',
  },
  viewMode: {
    id: 'viewMode',
    titleKey: 'admin.settings.help.viewMode.title',
    stepKeys: ['admin.settings.help.viewMode.step1', 'admin.settings.help.viewMode.step2'],
    staffKey: 'admin.settings.help.viewMode.staff',
  },
};
