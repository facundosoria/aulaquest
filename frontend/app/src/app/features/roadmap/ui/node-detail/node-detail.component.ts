import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge, GenericCallout, GenericIcon } from '@2026-p4-fe/ui';
import type { GenericIconName } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { NodeDetail, UnlockedNodeDetail } from '../../data-access/roadmap/roadmap.models';

/**
 * Detail of a content node for the student (HU-05). Every state is written in text, never only
 * as an icon or color: "Leído"/"Pendiente de lectura" and the obligation go inside a badge, so the panel
 * keeps only what the student needs at a glance.
 * A locked node only says that it exists — it never receives a title to show (CA2).
 */
@Component({
  selector: 'app-node-detail',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericCallout, GenericIcon, TPipe],
  styleUrl: './node-detail.component.css',
  template: `
    @if (unlocked(); as d) {
      <section class="node-detail">
        <p class="node-detail-title">{{ displayTitle(d.title) }}</p>
        @if (availabilityLabel()) {
          <!-- Right under the title, tinted by urgency: it is the first thing the student reads. -->
          <p
            class="node-detail-availability"
            [class.node-detail-availability-gold]="availabilityTone() === 'gold'"
            [class.node-detail-availability-danger]="availabilityTone() === 'danger'"
          >
            <generic-icon [name]="availabilityIcon()" [size]="16" />
            {{ availabilityLabel() }}
          </p>
        }
        <div class="node-detail-badges">
          <generic-badge [tone]="d.isMandatory ? 'gold' : 'neutral'" size="sm">
            {{ (d.isMandatory ? 'nodeDetail.mandatory' : 'nodeDetail.optional') | t }}
          </generic-badge>
          <generic-badge
            [tone]="d.readByMe ? 'success' : 'neutral'"
            size="sm"
            class="node-status-badge"
          >
            {{ (d.readByMe ? 'studentNodeStatus.read' : 'studentNodeStatus.pendingReading') | t }}
          </generic-badge>
        </div>
      </section>
    } @else {
      <generic-callout tone="warning" [title]="lockedTitle() || ('nodeDetail.lockedTitle' | t)">
        {{ lockedBody() || ('nodeDetail.lockedBody' | t) }}
      </generic-callout>
    }
  `,
})
export class NodeDetailComponent {
  readonly detail = input.required<NodeDetail>();
  readonly availabilityLabel = input<string>();
  readonly availabilityIcon = input<GenericIconName>('calendar');
  readonly availabilityTone = input<'neutral' | 'gold' | 'danger'>('neutral');
  readonly lockedTitle = input<string>();
  readonly lockedBody = input<string>();

  protected readonly unlocked = computed((): UnlockedNodeDetail | undefined => {
    const detail = this.detail();
    return detail.status === 'unlocked' ? detail : undefined;
  });

  private static readonly DOCUMENT_EXTENSION =
    /\.(pdf|docx?|pptx?|xlsx?|odt|ods|odp|txt|md|csv|zip|rar|7z|mp4|mp3|png|jpe?g|gif|webp)$/i;

  /** Backend titles are material file names: drop the extension and the " (2)" copy suffix. */
  protected displayTitle(title: string): string {
    const cleaned = title
      .replace(/\s*\(\d+\)$/, '')
      .replace(NodeDetailComponent.DOCUMENT_EXTENSION, '')
      .trim();
    return cleaned || title;
  }
}
