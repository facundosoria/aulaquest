import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for the Admin Dashboards (HC-07):
 * - overview: Consolidates platform indicators across courses, users, and institutional economy.
 * - coursesOverview: Details course catalog volume, cohorts, and active/planned/finished status.
 * - usersOverview: Explains account volume, role distribution, and identity activity statuses.
 * - accountingOverview: Summarizes economy health, ledger coin circulation, and available student lives.
 * - marketOverview: Outlines coins spent, confirmed and failed orders, and courses with sales.
 */
export const ADMIN_DASHBOARDS_HELP_TOPICS: Readonly<
  Record<
    'overview' | 'coursesOverview' | 'usersOverview' | 'accountingOverview' | 'marketOverview',
    HelpTopic
  >
> = {
  overview: {
    id: 'overview',
    titleKey: 'admin.dashboards.help.overview.title',
    stepKeys: [
      'admin.dashboards.help.overview.step1',
      'admin.dashboards.help.overview.step2',
      'admin.dashboards.help.overview.step3',
    ],
    staffKey: 'admin.dashboards.help.overview.staff',
  },
  coursesOverview: {
    id: 'coursesOverview',
    titleKey: 'admin.dashboards.help.coursesOverview.title',
    stepKeys: [
      'admin.dashboards.help.coursesOverview.step1',
      'admin.dashboards.help.coursesOverview.step2',
      'admin.dashboards.help.coursesOverview.step3',
    ],
    staffKey: 'admin.dashboards.help.coursesOverview.staff',
  },
  usersOverview: {
    id: 'usersOverview',
    titleKey: 'admin.dashboards.help.usersOverview.title',
    stepKeys: [
      'admin.dashboards.help.usersOverview.step1',
      'admin.dashboards.help.usersOverview.step2',
      'admin.dashboards.help.usersOverview.step3',
    ],
    staffKey: 'admin.dashboards.help.usersOverview.staff',
  },
  accountingOverview: {
    id: 'accountingOverview',
    titleKey: 'admin.dashboards.help.accountingOverview.title',
    stepKeys: [
      'admin.dashboards.help.accountingOverview.step1',
      'admin.dashboards.help.accountingOverview.step2',
      'admin.dashboards.help.accountingOverview.step3',
    ],
    staffKey: 'admin.dashboards.help.accountingOverview.staff',
  },
  marketOverview: {
    id: 'marketOverview',
    titleKey: 'admin.dashboards.help.marketOverview.title',
    stepKeys: [
      'admin.dashboards.help.marketOverview.step1',
      'admin.dashboards.help.marketOverview.step2',
      'admin.dashboards.help.marketOverview.step3',
    ],
    staffKey: 'admin.dashboards.help.marketOverview.staff',
  },
};
