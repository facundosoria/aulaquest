import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';

import {
  EvidenceTelemetry,
  EvidenceTelemetryReference,
} from '../../data-access/evidence-telemetry.models';
import { EVIDENCE_UUID } from '../../data-access/evidence-telemetry-query';
import { evidenceEventText, evidenceText, evidenceValueText } from '../../evidence-catalog';

/** Readable server-projected context, kept inside one disclosure without nested controls. */
@Component({
  selector: 'app-evidence-telemetry-context',
  imports: [TPipe],
  templateUrl: './evidence-telemetry-context.component.html',
  styleUrl: './evidence-telemetry-context.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTelemetryContextComponent {
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  readonly data = input.required<EvidenceTelemetry>();
  readonly referenceSelected = output<string>();
  readonly recordedSources = computed(() =>
    this.data().freshness.filter(source => source.latestRecordedAt !== null),
  );
  readonly emptySourceCount = computed(
    () => this.data().freshness.length - this.recordedSources().length,
  );
  readonly contexts = computed(() =>
    this.data().markers.filter(marker =>
      [
        'SEQ_GAP',
        'HEARTBEAT_GAP',
        'CAPTURE_INTERRUPTED',
        'CAPTURE_RESUMED',
        'BUFFER_RESUMED',
        'STATE_HISTORY_INCOMPLETE',
      ].includes(marker.markerType),
    ),
  );
  readonly unknownSpans = computed(() =>
    this.data().spans.filter(span => span.state === 'UNKNOWN'),
  );
  readonly sessionCount = computed(
    () => new Set(this.data().lanes.map(lane => lane.sessionId)).size,
  );
  readonly sourceNames = computed(() =>
    this.recordedSources()
      .map(source => this.value('source', source.source))
      .join(' · '),
  );
  readonly hasIncompleteHistory = computed(
    () => this.contexts().length > 0 || this.unknownSpans().length > 0,
  );

  sessionName(id: string): string {
    const index = this.data().lanes.findIndex(lane => lane.sessionId === id);
    return index < 0
      ? id
      : this.i18n.t('evidencePanel.contextSummary.sessionNumber', { number: index + 1 });
  }

  axis(code: string): string {
    return this.i18n.t(
      `evidencePanel.telemetry.axes.${['LIFECYCLE', 'LIVENESS', 'CAPTURE'].includes(code) ? code : 'UNKNOWN'}`,
    );
  }

  state(code: string): string {
    return this.i18n.t(
      `evidencePanel.telemetry.states.${['ACTIVE', 'ENDED', 'REVOKED', 'EXPIRED', 'SUPERSEDED', 'CLOSED', 'ONLINE', 'OFFLINE', 'INTERRUPTED'].includes(code) ? code : 'UNKNOWN'}`,
    );
  }

  canNavigate(reference: EvidenceTelemetryReference | null): boolean {
    return reference?.source === 'EVENTS' && EVIDENCE_UUID.test(reference.sourceId);
  }

  validPendingCount(value: number | null): boolean {
    return Number.isInteger(value) && value !== null && value >= 0 && value <= 999999999;
  }

  openReference(reference: EvidenceTelemetryReference | null): void {
    if (reference && this.canNavigate(reference)) this.referenceSelected.emit(reference.sourceId);
  }

  number(value: number): string {
    return this.regionalFormat.number(value);
  }

  time(value: string | null): string {
    const parsed = value === null ? Number.NaN : Date.parse(value);
    return Number.isFinite(parsed)
      ? this.regionalFormat.dateTime(value ?? '')
      : evidenceText(this.i18n, 'evidencePanel.telemetry.unknownTime');
  }

  value(family: string, code: string): string {
    return evidenceValueText(this.i18n, family, code);
  }

  precision(code: string): string {
    const keys: Readonly<Record<string, string>> = {
      OBSERVED: 'observed',
      OBSERVED_RECEIPT: 'observedReceipt',
      SEQUENCE_ONLY: 'sequenceOnly',
      CURRENT_METADATA_COMPARISON: 'currentMetadata',
    };
    return evidenceText(
      this.i18n,
      `evidencePanel.telemetry.precisionLabels.${Object.hasOwn(keys, code) ? keys[code] : 'unknown'}`,
    );
  }

  markerName(type: string): string {
    const keys: Readonly<Record<string, string>> = {
      SEQ_GAP: 'sequenceGap',
      HEARTBEAT_GAP: 'heartbeatGap',
      STATE_HISTORY_INCOMPLETE: 'incompleteHistory',
    };
    return Object.hasOwn(keys, type)
      ? evidenceText(this.i18n, `evidencePanel.telemetry.${keys[type]}`)
      : evidenceEventText(this.i18n, type);
  }

  referenceLabel(reference: EvidenceTelemetryReference | null): string {
    return reference ? evidenceEventText(this.i18n, reference.eventType) : '';
  }
}
