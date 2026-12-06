import { ChangeDetectionStrategy, Component } from '@angular/core';

import { TPipe } from '../../../../../../core/i18n/t.pipe';

/** Legend of the timeline chart: one entry per dot mark (confidence) and per gap band kind. */
@Component({
  selector: 'app-evidence-timeline-legend',
  standalone: true,
  imports: [TPipe],
  template: `
    <div class="timeline__legend">
      <span>
        <i class="timeline__legend-mark timeline__legend-mark--server"></i>
        {{ 'evidencePanel.confidence.labels.attested' | t }}
      </span>
      <span>
        <i class="timeline__legend-mark timeline__legend-mark--match"></i>
        {{ 'evidencePanel.confidence.labels.corroborated' | t }}
      </span>
      <span>
        <i class="timeline__legend-mark"></i>
        {{ 'evidencePanel.confidence.labels.clientReported' | t }}
      </span>
      <span>
        <i class="timeline__legend-swatch timeline__legend-swatch--break"></i>
        {{ 'evidencePanel.timeline.gapBreak' | t }}
      </span>
      <span>
        <i class="timeline__legend-swatch timeline__legend-swatch--unexplained"></i>
        {{ 'evidencePanel.timeline.gapUnexplained' | t }}
      </span>
    </div>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .timeline__legend {
        display: flex;
        flex-wrap: wrap;
        justify-content: space-between;
        gap: 0.5rem 1rem;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-micro);
      }

      .timeline__legend span {
        display: inline-flex;
        align-items: center;
        gap: 0.375rem;
      }

      .timeline__legend-mark,
      .timeline__legend-swatch {
        width: 0.75rem;
        height: 0.75rem;
        flex: none;
        border: 2px solid var(--tpi-primary);
        border-radius: 50%;
        background: transparent;
      }

      .timeline__legend-mark--server {
        background: var(--tpi-primary);
      }

      .timeline__legend-mark--match {
        background: linear-gradient(90deg, var(--tpi-primary) 50%, transparent 50%);
      }

      .timeline__legend-swatch {
        height: 0.5rem;
        border-radius: 0.125rem;
      }

      .timeline__legend-swatch--break {
        border-style: dashed;
        background: color-mix(in srgb, var(--tpi-primary) 12%, var(--tpi-surface));
      }

      .timeline__legend-swatch--unexplained {
        border-color: var(--tpi-warning);
        background: color-mix(in srgb, var(--tpi-warning) 16%, var(--tpi-surface));
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTimelineLegendComponent {}
