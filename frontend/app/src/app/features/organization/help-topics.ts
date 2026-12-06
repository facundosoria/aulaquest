import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/** Approved contextual help for organization access administration. */
export const ORGANIZATION_HELP_TOPICS: Readonly<
  Record<
    'accessExceptions' | 'defaultPack' | 'basePack' | 'organizationBasePacks' | 'managePacks',
    HelpTopic
  >
> = {
  accessExceptions: {
    id: 'accessExceptions',
    titleKey: 'organization.permissions.help.accessExceptions.title',
    stepKeys: ['organization.permissions.help.accessExceptions.step1'],
  },
  defaultPack: {
    id: 'defaultPack',
    titleKey: 'organization.permissions.help.defaultPack.title',
    stepKeys: [
      'organization.permissions.help.defaultPack.step1',
      'organization.permissions.help.defaultPack.step2',
    ],
  },
  basePack: {
    id: 'basePack',
    titleKey: 'organization.permissions.help.basePack.title',
    stepKeys: [
      'organization.permissions.help.basePack.step1',
      'organization.permissions.help.basePack.step2',
    ],
  },
  managePacks: {
    id: 'managePacks',
    titleKey: 'organization.permissions.help.managePacks.title',
    stepKeys: [
      'organization.permissions.help.managePacks.step1',
      'organization.permissions.help.managePacks.step2',
    ],
  },
  organizationBasePacks: {
    id: 'organizationBasePacks',
    titleKey: 'organization.permissions.help.organizationBasePacks.title',
    stepKeys: [
      'organization.permissions.help.organizationBasePacks.step1',
      'organization.permissions.help.organizationBasePacks.step2',
    ],
  },
};
