import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { ORGANIZATION_HELP_TOPICS } from './help-topics';

const REPORT = 'TUP workspace: docs/entregables/reports6/A7.md (L61-L63)';
const OWNER = 'defined by the module team, 2026-10-18';
const DRAFT =
  'drafted from the permissions redesign mockup, pending approval by Manuel, 2026-10-29';
const SYSTEM_PACKS = 'tpi-users: SystemPackOverrides.java, BasePackAdministration.java';

/** Evidence for approved help copy; this file is read only by the help-topic spec. */
export const ORGANIZATION_HELP_SOURCES: Readonly<
  Record<keyof typeof ORGANIZATION_HELP_TOPICS, HelpSources>
> = {
  accessExceptions: [REPORT, OWNER],
  defaultPack: ['organization.permissions.setDefaultDescription (permissions page)', DRAFT],
  basePack: [SYSTEM_PACKS, DRAFT],
  organizationBasePacks: [SYSTEM_PACKS, DRAFT],
  managePacks: [SYSTEM_PACKS, DRAFT],
};
