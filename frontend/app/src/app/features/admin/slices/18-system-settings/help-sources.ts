import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { SYSTEM_SETTINGS_HELP_TOPICS } from './help-topics';

/** Catalog migration of SYS-01..05, whose descriptions the definitions rest on. */
const CATALOG =
  'tpi-backoffice@5484a130:src/main/resources/db/migration/V36__system_parameters_catalog.sql';

/** Rules the backend applies to SYS-05 (min ≤ default ≤ max, each from 1 to 366 days). */
const RULES =
  'tpi-backoffice@5484a130:src/main/java/ar/edu/utn/frc/tup/p4/administration/services/impl/SystemSettingRules.java';

/** Migration of SYS-06 (institutional domain setting, tpi-backoffice PR #218). */
const SYS06_MIGRATION =
  'tpi-backoffice@ebdf19a0:src/main/resources/db/migration/V41__sys06_institutional_domain.sql';

/** Rule the backend applies to SYS-06 (domain format, tpi-backoffice PR #218). */
const SYS06_RULES =
  'tpi-backoffice@ebdf19a0:src/main/java/ar/edu/utn/frc/tup/p4/administration/services/impl/SystemSettingRules.java';

/** Endpoint of the settings: anyone signed in reads them, only an ADMIN changes them. */
const CONTROLLER =
  'tpi-backoffice@5484a130:src/main/java/ar/edu/utn/frc/tup/p4/administration/controllers/SystemSettingController.java';

/** Where each person's language choice is kept: their browser, not a profile. */
const LANG_PREFERENCE = '2026-PIV-TPI-FE@00103851:src/app/core/i18n/lang-preference.ts';

/** Where the format options are built, each one labelled with how it looks. */
const FORMAT_OPTIONS =
  '2026-PIV-TPI-FE:src/app/features/admin/slices/18-system-settings/pages/system-settings-page/system-settings-page.component.ts (dateTimeFormatOptions, numberLocaleOptions)';

/** The definitions were written and approved by the owner of the screen. */
const OWNER = 'defined by the module team (Backoffice), 2026-10-17';

/** The definition for SYS-06 was written and approved for el equipo del módulo. */
const SYS06_OWNER = 'defined by the module team (Backoffice), 2026-10-19';

/** Migration of the repository linking switch: on by default (tpi-users develop). */
const GIT_LINK_MIGRATION =
  'tpi-users@66938139:src/main/resources/db/migration/V122__platform_settings.sql';

/** A link is required only while the switch is on and some provider can produce one. */
const GIT_LINK_RULE =
  'tpi-users@66938139:src/main/java/ar/edu/utn/frc/tup/p4/usersservice/users/services/GitProviderLinkService.java';

/** Endpoint of the switch: the stored value and who wrote it, ADMIN only. */
const GIT_LINK_CONTROLLER =
  'tpi-users@66938139:src/main/java/ar/edu/utn/frc/tup/p4/usersservice/users/controllers/PlatformSettingsController.java';

/** Where onboarding ends with the tour alone when linking is optional. */
const GIT_LINK_ONBOARDING =
  '2026-PIV-TPI-FE@10c0c6ac0:src/app/features/onboarding/pages/github-link-page/github-link-page.component.ts';

/** The definition of repository linking was written and approved by the author of the switch. */
const GIT_LINK_OWNER = 'defined by the module team (users-service), 2026-10-19';

/** What a trusted device skips (the code, never the password) and for how long: 10 days. */
const TRUSTED_DEVICE_LOGIN =
  '2026-PIV-TPI-FE@55fd6947b:src/assets/i18n/es.json (auth.help.rememberDevice, profile.trustedDevices.lead)';

/** The organization value, 0 to 10, and the platform value (PAR-27) until the organization sets one. */
const TRUSTED_DEVICES_SETTING =
  '2026-PIV-TPI-FE@55fd6947b:src/app/features/admin/slices/18-system-settings/data-access/trusted-devices-settings.service.ts';

/** Lowering the maximum removes the oldest devices of each user, who sees it on their profile. */
const TRUSTED_DEVICES_TRIM =
  '2026-PIV-TPI-FE@55fd6947b:src/assets/i18n/es.json (profile.trustedDevices.trimmed, revoke)';

/**
 * Evidence behind the text of each help. Only the spec and the documentation read this file, so
 * nothing here travels in the bundle. The type asks for one entry per topic of
 * `SYSTEM_SETTINGS_HELP_TOPICS` and each entry for at least one source: a help without evidence
 * does not compile.
 */
export const SYSTEM_SETTINGS_HELP_SOURCES: Readonly<
  Record<keyof typeof SYSTEM_SETTINGS_HELP_TOPICS, HelpSources>
> = {
  organizationGit: [
    '2026-PIV-TPI-FE:src/app/features/admin/slices/18-system-settings/data-access/organization-git-integration.service.ts',
    '2026-PIV-TPI-FE:docs/SPEC-admin-organization-git-installation.md',
    'defined by the screen owner, approved in Spanish and English, 2026-10-25',
  ],
  overview: [`${CATALOG} (L2-4)`, `${CONTROLLER} (L106-107)`, OWNER],
  organization: [SYS06_MIGRATION, `${SYS06_RULES} (L80-81, L183-190)`, SYS06_OWNER],
  region: [`${CATALOG} (L33-34)`, `${LANG_PREFERENCE} (L6-18)`, OWNER],
  formats: [`${CATALOG} (L35-36)`, FORMAT_OPTIONS, OWNER],
  reportPeriod: [`${CATALOG} (L37)`, `${RULES} (L164, L186)`, OWNER],
  viewMode: [
    '2026-PIV-TPI-FE:src/app/core/utils/persisted-view-mode.util.ts',
    '2026-PIV-TPI-FE:src/app/features/admin/slices/18-system-settings/data-access/view-mode-settings.service.ts',
    'defined by the UI standardization guidelines, 2026-11-10',
  ],
  trustedDevices: [
    TRUSTED_DEVICE_LOGIN,
    TRUSTED_DEVICES_SETTING,
    TRUSTED_DEVICES_TRIM,
    'proposed for el equipo del módulo (Backoffice) by the fix task of 2026-11-06; to be approved by the screen owner',
  ],
  gitLink: [
    `${GIT_LINK_MIGRATION} (L1-6)`,
    `${GIT_LINK_RULE} (L86-94)`,
    `${GIT_LINK_CONTROLLER} (L52-53)`,
    `${GIT_LINK_ONBOARDING} (L72)`,
    GIT_LINK_OWNER,
  ],
};
