import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericCallout, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { FeedbackItem, FeedbackSeverity } from '../../data-access/attempt-feedback.models';
import { FindingGroup } from '../../data-access/attempt-feedback.rules';
import { findingLocation, findingText } from '../../data-access/finding-text';

interface FindingView {
  key: string;
  text: string;
  location: string | null;
}

interface BucketView {
  severity: FeedbackSeverity;
  tone: 'danger' | 'gold' | 'primary';
  findings: FindingView[];
}

interface GroupView {
  dimension: string;
  total: number;
  buckets: BucketView[];
}

const TONES: Readonly<Record<FeedbackSeverity, BucketView['tone']>> = {
  ERROR: 'danger',
  WARNING: 'gold',
  INFO: 'primary',
};

/**
 * Findings grouped by dimension and severity. A finding that carries a stable `code` is written
 * from that code and its `params`; one without a code shows the message the back sent, which for
 * legacy findings may be in another language and is shown as stored. It never branches on text.
 */
@Component({
  selector: 'app-findings-list',
  imports: [GenericBadge, GenericCallout, GenericTitle, TPipe],
  templateUrl: './findings-list.component.html',
  styleUrl: './findings-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FindingsListComponent {
  private readonly i18n = inject(I18nPort);

  readonly groups = input.required<readonly FindingGroup[]>();

  /** A lone passing-test result is a summary, not a hierarchy of findings. */
  readonly successSummary = computed(() => {
    this.i18n.lang();
    const items = this.groups().flatMap(group =>
      group.buckets.flatMap(bucket =>
        bucket.items.map(item => ({ item, severity: bucket.severity })),
      ),
    );
    const finding = items[0];
    return items.length === 1 &&
      finding.severity === 'INFO' &&
      finding.item.code === 'PRACTICAL_FEEDBACK_ALL_CASES_PASSED'
      ? this.textOf(finding.item)
      : null;
  });

  readonly views = computed<GroupView[]>(() => {
    this.i18n.lang();
    return this.groups().map(group => ({
      dimension: group.dimension,
      total: group.total,
      buckets: group.buckets.map(bucket => ({
        severity: bucket.severity,
        tone: TONES[bucket.severity],
        findings: bucket.items.map((item, index) => ({
          key: `${group.dimension}-${bucket.severity}-${index}`,
          text: this.textOf(item),
          location: this.locationOf(item),
        })),
      })),
    }));
  });

  private textOf(item: FeedbackItem): string {
    return findingText(this.i18n, item);
  }

  private locationOf(item: FeedbackItem): string | null {
    return findingLocation(this.i18n, item);
  }
}
