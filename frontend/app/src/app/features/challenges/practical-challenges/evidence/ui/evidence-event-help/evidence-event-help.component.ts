import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';

import { GenericPopover } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { evidenceEventText } from '../../evidence-catalog';
import { ConfidenceLabel } from '../../evidence-panel.models';

/** Inline help, outside row-selection controls; focus stays on its trigger. */
@Component({
  selector: 'app-evidence-event-help',
  imports: [GenericPopover],
  template: `
    <generic-popover
      [triggerLabel]="label()"
      [panelLabel]="name()"
      placement="top"
      alignment="center"
      [viewportMargin]="24"
      [gap]="10"
      [width]="360"
      [(open)]="open"
    >
      <svg
        popoverTrigger
        aria-hidden="true"
        width="16"
        height="16"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.75"
      >
        <circle cx="12" cy="12" r="9" />
        <path d="M12 11v6" />
        <circle cx="12" cy="7.5" r="0.5" fill="currentColor" />
      </svg>
      <div class="help__content">
        <strong>{{ name() }}</strong>
        <p [id]="helpId()">{{ help() }}</p>
        @if (confidenceHelp(); as explanation) {
          <p>{{ explanation }}</p>
        }
      </div>
    </generic-popover>
  `,
  styles: `
    :host {
      display: inline-flex;
      min-width: 0;
    }
    svg[popoverTrigger] {
      color: var(--tpi-text);
    }
    .help__content {
      padding: 1rem;
    }
    p {
      margin-block: 0.5rem 0;
      max-width: 70ch;
      color: var(--text-secondary);
      overflow-wrap: anywhere;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceEventHelpComponent {
  private readonly i18n = inject(I18nPort);
  readonly type = input.required<string>();
  readonly helpId = input.required<string>();
  readonly confidence = input<ConfidenceLabel | null>(null);
  readonly open = signal(false);
  readonly name = computed(() => evidenceEventText(this.i18n, this.type()));
  readonly help = computed(() => evidenceEventText(this.i18n, this.type(), 'help'));
  readonly confidenceHelp = computed(() => {
    this.i18n.lang();
    const label = this.confidence();
    if (!label) return '';
    const key = {
      ATTESTED: 'attested',
      CORROBORATED: 'corroborated',
      CLIENT_REPORTED: 'clientReported',
    }[label];
    return this.i18n.t(`evidencePanel.confidence.explanations.${key}`);
  });
  readonly label = computed(() => {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.catalog.helpFor', { name: this.name() });
  });
}
