import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/** Contextual help of the badges: the editable ones in the course catalog and what they are for. */
export const BADGES_CATALOG_HELP_TOPICS: Readonly<
  Record<
    'teacherBadge' | 'studentBadges' | 'teacherBadges' | 'suggestedBadges' | 'badgeStats',
    HelpTopic
  >
> = {
  teacherBadge: {
    id: 'teacherBadge',
    titleKey: 'badges.catalog.help.teacherBadge.title',
    stepKeys: ['badges.catalog.help.teacherBadge.step1'],
  },
  // What the badges are for, shown beside the title of the teacher's catalog.
  teacherBadges: {
    id: 'teacherBadges',
    titleKey: 'badges.catalog.help.purpose.title',
    stepKeys: ['badges.catalog.help.purpose.step1', 'badges.catalog.help.purpose.step2'],
    staffKey: 'badges.catalog.help.purpose.staff',
  },
  // What the suggested badges are, shown in the tools row of their dialog.
  suggestedBadges: {
    id: 'suggestedBadges',
    titleKey: 'badges.catalog.help.suggested.title',
    stepKeys: ['badges.catalog.help.suggested.step1', 'badges.catalog.help.suggested.step2'],
  },
  // What the badge statistics show, shown beside the title of their section.
  badgeStats: {
    id: 'badgeStats',
    titleKey: 'badges.catalog.help.stats.title',
    stepKeys: ['badges.catalog.help.stats.step1'],
  },
  // What the badges are for, shown beside the title of «Mis insignias».
  studentBadges: {
    id: 'studentBadges',
    titleKey: 'badges.mine.help.title',
    stepKeys: ['badges.mine.help.step1', 'badges.mine.help.step2'],
  },
};
