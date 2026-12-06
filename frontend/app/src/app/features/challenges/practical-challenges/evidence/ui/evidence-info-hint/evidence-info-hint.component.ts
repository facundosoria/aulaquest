import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericButtonStyle, GenericStatusIcon, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

/**
 * A small "i" that explains a panel in a tooltip, so the explanation is one hover or one focus away instead
 * of a paragraph on the screen. The text is already translated.
 */
@Component({
  selector: 'app-evidence-info-hint',
  imports: [GenericButtonStyle, GenericStatusIcon, GenericTooltip, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-tooltip [text]="text()" position="right">
      <button
        type="button"
        genericButton
        variant="quiet"
        size="sm"
        iconOnly
        [attr.aria-label]="'evidencePanel.integrity.hint' | t"
      >
        <generic-status-icon tone="info" [size]="18" />
      </button>
    </generic-tooltip>
  `,
  styles: `
    :host {
      display: inline-flex;
    }
  `,
})
export class EvidenceInfoHintComponent {
  /** What the panel shows and what it does not prove. */
  readonly text = input.required<string>();
}
