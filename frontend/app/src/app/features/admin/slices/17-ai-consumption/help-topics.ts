import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the AI consumption screens, beside each heading. The texts live in the
 * `admin.aiConsumption.help.*` dictionaries. Only what the platform does today is said. The
 * evidence behind each text is in `help-sources.ts`, which only the spec reads, so it does not
 * travel in the bundle.
 *
 * `monthSummary`, `monthMetrics`, `ceilingUsage` and `providersBalance` are the ones of the month
 * summary: the page heading and the three blocks under it. `balanceByProvider` is the one of the
 * providers screen and `domainUsage` the one of the domains screen; each closes with the note that
 * the amounts are estimated, which had a help of its own before. `courseUsage` is the one of the
 * courses and professors screen: what it shows and that its amounts are estimated. `systems` is the
 * one of the "Systems" tab: what it gathers, how the tokens add up and what p50 / p95 mean.
 */
export const AI_CONSUMPTION_HELP_TOPICS: Readonly<
  Record<
    | 'balanceByProvider'
    | 'courseUsage'
    | 'creditsBalance'
    | 'creditsCourse'
    | 'creditsCommitments'
    | 'creditsUsage'
    | 'domainUsage'
    | 'monthSummary'
    | 'monthMetrics'
    | 'ceilingUsage'
    | 'providersBalance'
    | 'systems',
    HelpTopic
  >
> = {
  balanceByProvider: {
    id: 'balanceByProvider',
    titleKey: 'admin.aiConsumption.help.balanceByProvider.title',
    stepKeys: [
      'admin.aiConsumption.help.balanceByProvider.step1',
      'admin.aiConsumption.help.balanceByProvider.step2',
      'admin.aiConsumption.help.balanceByProvider.step3',
    ],
    staffKey: 'admin.aiConsumption.help.balanceByProvider.staff',
  },
  courseUsage: {
    id: 'courseUsage',
    titleKey: 'admin.aiConsumption.help.courseUsage.title',
    stepKeys: [
      'admin.aiConsumption.help.courseUsage.step1',
      'admin.aiConsumption.help.courseUsage.step2',
    ],
    staffKey: 'admin.aiConsumption.help.courseUsage.staff',
  },
  creditsBalance: {
    id: 'creditsBalance',
    titleKey: 'admin.aiConsumption.help.creditsBalance.title',
    stepKeys: [
      'admin.aiConsumption.help.creditsBalance.step1',
      'admin.aiConsumption.help.creditsBalance.step2',
      'admin.aiConsumption.help.creditsBalance.step3',
    ],
    staffKey: 'admin.aiConsumption.help.creditsBalance.staff',
  },
  creditsCourse: {
    id: 'creditsCourse',
    titleKey: 'admin.aiConsumption.help.creditsCourse.title',
    stepKeys: [
      'admin.aiConsumption.help.creditsCourse.step1',
      'admin.aiConsumption.help.creditsCourse.step2',
    ],
    staffKey: 'admin.aiConsumption.help.creditsCourse.staff',
  },
  creditsCommitments: {
    id: 'creditsCommitments',
    titleKey: 'admin.aiConsumption.help.creditsCommitments.title',
    stepKeys: [
      'admin.aiConsumption.help.creditsCommitments.step1',
      'admin.aiConsumption.help.creditsCommitments.step2',
    ],
    staffKey: 'admin.aiConsumption.help.creditsCommitments.staff',
  },
  creditsUsage: {
    id: 'creditsUsage',
    titleKey: 'admin.aiConsumption.help.creditsUsage.title',
    stepKeys: [
      'admin.aiConsumption.help.creditsUsage.step1',
      'admin.aiConsumption.help.creditsUsage.step2',
      'admin.aiConsumption.help.creditsUsage.step3',
    ],
    staffKey: 'admin.aiConsumption.help.creditsUsage.staff',
  },
  domainUsage: {
    id: 'domainUsage',
    titleKey: 'admin.aiConsumption.help.domainUsage.title',
    stepKeys: [
      'admin.aiConsumption.help.domainUsage.step1',
      'admin.aiConsumption.help.domainUsage.step2',
      'admin.aiConsumption.help.domainUsage.step3',
    ],
    staffKey: 'admin.aiConsumption.help.domainUsage.staff',
  },
  monthSummary: {
    id: 'monthSummary',
    titleKey: 'admin.aiConsumption.help.monthSummary.title',
    stepKeys: [
      'admin.aiConsumption.help.monthSummary.step1',
      'admin.aiConsumption.help.monthSummary.step2',
      'admin.aiConsumption.help.monthSummary.step3',
    ],
    staffKey: 'admin.aiConsumption.help.monthSummary.staff',
  },
  monthMetrics: {
    id: 'monthMetrics',
    titleKey: 'admin.aiConsumption.help.monthMetrics.title',
    stepKeys: [
      'admin.aiConsumption.help.monthMetrics.step1',
      'admin.aiConsumption.help.monthMetrics.step2',
      'admin.aiConsumption.help.monthMetrics.step3',
    ],
    staffKey: 'admin.aiConsumption.help.monthMetrics.staff',
  },
  ceilingUsage: {
    id: 'ceilingUsage',
    titleKey: 'admin.aiConsumption.help.ceilingUsage.title',
    stepKeys: [
      'admin.aiConsumption.help.ceilingUsage.step1',
      'admin.aiConsumption.help.ceilingUsage.step2',
      'admin.aiConsumption.help.ceilingUsage.step3',
    ],
    staffKey: 'admin.aiConsumption.help.ceilingUsage.staff',
  },
  providersBalance: {
    id: 'providersBalance',
    titleKey: 'admin.aiConsumption.help.providersBalance.title',
    stepKeys: [
      'admin.aiConsumption.help.providersBalance.step1',
      'admin.aiConsumption.help.providersBalance.step2',
      'admin.aiConsumption.help.providersBalance.step3',
    ],
    staffKey: 'admin.aiConsumption.help.providersBalance.staff',
  },
  systems: {
    id: 'systems',
    titleKey: 'admin.aiConsumption.help.systems.title',
    stepKeys: [
      'admin.aiConsumption.help.systems.step1',
      'admin.aiConsumption.help.systems.step2',
      'admin.aiConsumption.help.systems.step3',
    ],
    staffKey: 'admin.aiConsumption.help.systems.staff',
  },
};
