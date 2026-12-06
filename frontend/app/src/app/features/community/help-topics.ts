import type { HelpTopic } from '../../core/ui/help-hint/help-hint.models';

/**
 * Contextual help topics for the community screens.
 */
export const COMMUNITY_HELP_TOPICS: Readonly<
  Record<
    | 'community'
    | 'reports'
    | 'audit'
    | 'moderators'
    | 'answers'
    | 'yourAnswer'
    | 'firstResponse'
    | 'forums'
    | 'validation',
    HelpTopic
  >
> = {
  community: {
    id: 'community',
    titleKey: 'community.help.community.title',
    stepKeys: ['community.help.community.step1', 'community.help.community.step2'],
    staffKey: 'community.help.community.staff',
  },
  reports: {
    id: 'reports',
    titleKey: 'community.help.reports.title',
    stepKeys: [
      'community.help.reports.step1',
      'community.help.reports.step2',
      'community.help.reports.step3',
    ],
    staffKey: 'community.help.reports.staff',
  },
  audit: {
    id: 'audit',
    titleKey: 'community.help.audit.title',
    stepKeys: [
      'community.help.audit.step1',
      'community.help.audit.step2',
      'community.help.audit.step3',
    ],
    staffKey: 'community.help.audit.staff',
  },
  moderators: {
    id: 'moderators',
    titleKey: 'community.help.moderators.title',
    stepKeys: [
      'community.help.moderators.step1',
      'community.help.moderators.step2',
      'community.help.moderators.step3',
    ],
    staffKey: 'community.help.moderators.staff',
  },
  answers: {
    id: 'answers',
    titleKey: 'community.help.answers.title',
    stepKeys: ['community.help.answers.step1', 'community.help.answers.step2'],
  },
  yourAnswer: {
    id: 'yourAnswer',
    titleKey: 'community.help.yourAnswer.title',
    stepKeys: ['community.help.yourAnswer.step1', 'community.help.yourAnswer.step2'],
  },
  firstResponse: {
    id: 'firstResponse',
    titleKey: 'community.help.firstResponse.title',
    stepKeys: ['community.help.firstResponse.step1'],
  },
  forums: {
    id: 'forums',
    titleKey: 'community.help.forums.title',
    stepKeys: [
      'community.help.forums.step1',
      'community.help.forums.step2',
      'community.help.forums.step3',
    ],
  },
  validation: {
    id: 'validation',
    titleKey: 'community.help.validation.title',
    stepKeys: ['community.help.validation.step1', 'community.help.validation.step2'],
  },
};
