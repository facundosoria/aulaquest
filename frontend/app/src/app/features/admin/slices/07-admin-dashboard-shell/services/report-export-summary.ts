import { formatIsoDay } from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';
import { dimensionLabel, metricLabel } from '../../../data-access/report-labels';
import { ReportConfig } from '../../../data-access/reports.models';
import { riskLevelLabel } from '../../../data-access/risk-labels';

const SUMMARY_KEYS = 'admin.reportExport.dynamic.summary';

/**
 * What a dynamic metrics export holds, in words: the metrics, how they are grouped, the risk
 * levels it is limited to (when it is) and the period. The panel shows it so the admin knows which
 * report the file comes from, since the form that defined it is on another tab. The course is not
 * part of it: the panel shows it in its own field.
 *
 * @param config the report the export runs
 * @param i18n the translation layer, so the text and the dates follow the language of the person
 * @returns the sentences that describe the report
 */
export function reportDefinitionSummary(config: ReportConfig, i18n: I18nPort): string {
  const locale = i18n.locale();
  const day = (iso: string): string => formatIsoDay(iso, locale) ?? iso;
  const parts = [
    i18n.t(`${SUMMARY_KEYS}.metrics`, {
      metrics: config.metrics.map(metric => metricLabel(metric, i18n)).join(', '),
    }),
    config.groupBy.length > 0
      ? i18n.t(`${SUMMARY_KEYS}.grouping`, {
          grouping: config.groupBy.map(dimension => dimensionLabel(dimension, i18n)).join(', '),
        })
      : i18n.t(`${SUMMARY_KEYS}.ungrouped`),
  ];
  if (config.riskLevels.length > 0) {
    parts.push(
      i18n.t(`${SUMMARY_KEYS}.risk`, {
        levels: config.riskLevels.map(level => riskLevelLabel(level, i18n)).join(', '),
      }),
    );
  }
  parts.push(i18n.t(`${SUMMARY_KEYS}.period`, { from: day(config.from), to: day(config.to) }));
  return parts.join(' ');
}
