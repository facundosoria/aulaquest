import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the satisfaction KPI screen: one beside the page heading (what the four cards say, the
 * anonymity of the answers and when the values are hidden) and one beside the distribution heading. The texts live in the
 * `admin.kpiDashboard.help.*` dictionaries. The cards have no help of their own because the kit
 * draws their labels inside, so the page heading explains them. The period of the CSV has none
 * until the export of the KPIs is defined: the backend does not apply a period to them. The
 * evidence behind each text is in `help-sources.ts`, which only the spec reads, so it does not
 * travel in the bundle.
 */
export const KPI_DASHBOARD_HELP_TOPICS: Readonly<
  Record<'satisfactionKpis' | 'starDistribution' | 'npsDistribution', HelpTopic>
> = {
  satisfactionKpis: {
    id: 'satisfactionKpis',
    titleKey: 'admin.kpiDashboard.help.satisfactionKpis.title',
    stepKeys: [
      'admin.kpiDashboard.help.satisfactionKpis.step1',
      'admin.kpiDashboard.help.satisfactionKpis.step2',
      'admin.kpiDashboard.help.satisfactionKpis.step3',
    ],
    staffKey: 'admin.kpiDashboard.help.satisfactionKpis.staff',
  },
  starDistribution: {
    id: 'starDistribution',
    titleKey: 'admin.kpiDashboard.help.starDistribution.title',
    stepKeys: [
      'admin.kpiDashboard.help.starDistribution.step1',
      'admin.kpiDashboard.help.starDistribution.step2',
    ],
    staffKey: 'admin.kpiDashboard.help.starDistribution.staff',
  },
  npsDistribution: {
    id: 'npsDistribution',
    titleKey: 'admin.kpiDashboard.help.npsDistribution.title',
    stepKeys: [
      'admin.kpiDashboard.help.npsDistribution.step1',
      'admin.kpiDashboard.help.npsDistribution.step2',
    ],
    staffKey: 'admin.kpiDashboard.help.npsDistribution.staff',
  },
};
