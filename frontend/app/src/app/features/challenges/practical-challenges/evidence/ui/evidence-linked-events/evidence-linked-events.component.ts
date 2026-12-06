import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { evidenceEventText } from '../../evidence-catalog';
import { TimelineItem } from '../../evidence-panel.models';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';

/** Exact linked metadata, independent of timeline filters; never reads captured payloads. */
@Component({
  selector: 'app-evidence-linked-events',
  imports: [GenericButton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul [attr.aria-label]="'evidencePanel.linkedEvents.title' | t">
      @for (event of events(); track event.id) {
        <li>
          <div class="event-context">
            <strong>{{ event.name }}</strong>
            @if (event.timestamp) {
              <time [attr.datetime]="event.timestamp">{{ event.time }}</time>
            }
            @if (event.subject) {
              <span>{{ event.subject }}</span>
            }
          </div>
          <generic-button
            variant="ghost"
            size="sm"
            [ariaLabel]="
              'evidencePanel.linkedEvents.openNamed' | t: { name: event.name, time: event.time }
            "
            (click)="eventSelected.emit(event.id)"
          >
            {{ 'evidencePanel.linkedEvents.open' | t }}
          </generic-button>
        </li>
      } @empty {
        <li>{{ 'evidencePanel.linkedEvents.empty' | t }}</li>
      }
    </ul>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    ul {
      list-style: none;
      margin: 0;
      padding: var(--space-1);
      max-height: 16rem;
      overflow-y: auto;
      overscroll-behavior: contain;
      scrollbar-color: var(--tpi-border) var(--tpi-surface);
    }
    li {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-4);
      padding-block: var(--space-3);
    }
    li + li {
      border-top: 1px solid var(--tpi-border);
    }
    .event-context {
      display: grid;
      gap: var(--space-1);
      min-width: 0;
    }
    strong {
      font-family: var(--font-ui);
      font-size: var(--fs-body);
      color: var(--tpi-text);
    }
    time,
    span {
      font-size: var(--fs-small);
      color: var(--tpi-text-secondary);
      overflow-wrap: anywhere;
    }
    time {
      font-variant-numeric: tabular-nums;
    }
    generic-button {
      margin-inline-start: auto;
    }
  `,
})
export class EvidenceLinkedEventsComponent {
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  readonly eventIds = input.required<readonly string[]>();
  readonly metadata = input<readonly TimelineItem[]>([]);
  readonly eventSelected = output<string>();
  readonly events = computed(() => {
    const metadata = new Map(this.metadata().map(event => [event.eventId, event]));
    return [...new Set(this.eventIds())].map(id => {
      const event = metadata.get(id);
      return {
        id,
        name: event
          ? evidenceEventText(this.i18n, event.type)
          : this.i18n.t('evidencePanel.linkedEvents.unavailable'),
        timestamp: event?.serverTs ?? null,
        time: event ? formatEvidenceTimestamp(event.serverTs, this.regionalFormat) : '',
        subject: event?.preview?.subject ?? null,
      };
    });
  });
}
