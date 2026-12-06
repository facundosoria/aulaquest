import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericCallout, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  type SummaryPeriod,
  summaryPeriodLimits,
} from '../../data-access/organization-summary-report';

/**
 * Period form of the organization report: the two days, the problems with them and the button
 * that asks for the PDF. It owns no state and calls no service: the container reads the courses,
 * requests the export and saves the file.
 */
@Component({
  selector: 'app-organization-period-report-form',
  standalone: true,
  imports: [GenericButton, GenericCallout, GenericInput, TPipe],
  templateUrl: './organization-period-report-form.component.html',
  styleUrl: './organization-period-report-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrganizationPeriodReportFormComponent {
  /** The chosen period, two days as YYYY-MM-DD. */
  readonly period = input.required<SummaryPeriod>();
  /** i18n key of the problem with the period, or null when it can be generated. */
  readonly problemKey = input<string | null>(null);
  /** i18n key of the message when the courses could not be read; empty otherwise. */
  readonly courseErrorKey = input('');
  /** Message, already translated, of a refused or failed request; empty otherwise. */
  readonly requestError = input('');
  /** Courses are being read, the export is being sent or it is still being generated. */
  readonly busy = input(false);

  /**
   * The days each calendar offers: "Desde" up to "Hasta" and today, "Hasta" from "Desde" up to
   * today. A typed day outside them is still refused by the problem of the period.
   */
  protected readonly limits = computed(() => summaryPeriodLimits(this.period(), new Date()));

  readonly fromChange = output<string>();
  readonly toChange = output<string>();
  readonly generate = output<void>();
}
