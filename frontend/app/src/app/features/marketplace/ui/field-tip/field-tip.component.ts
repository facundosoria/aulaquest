import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericButtonStyle, GenericStatusIcon, GenericTooltip } from '@2026-p4-fe/ui';

/**
 * Title of a form field that explains the field in a tooltip, with the mouse over the title or
 * the keyboard focus on it. It replaces the control's visible label: the control keeps its own
 * label for screen readers (`labelHidden`), so this one is decorative for them and only carries
 * the explanation. Same quiet "i" and tooltip as `StaffHintComponent`.
 */
@Component({
  selector: 'app-field-tip',
  standalone: true,
  imports: [GenericButtonStyle, GenericStatusIcon, GenericTooltip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-tooltip appearance="surface" position="top" [text]="tip()">
      <button
        genericButton
        variant="quiet"
        size="sm"
        type="button"
        class="title"
        [attr.aria-label]="label() + ': ' + tip()"
      >
        <span>{{ label() }}</span>
        @if (required()) {
          <span class="req" aria-hidden="true">*</span>
        }
        <generic-status-icon tone="info" [size]="12" />
      </button>
    </generic-tooltip>
  `,
  styleUrl: './field-tip.component.css',
})
export class FieldTipComponent {
  /** Visible title, already translated: the same text as the control's hidden label. */
  readonly label = input.required<string>();
  /** What the field does, already translated. */
  readonly tip = input.required<string>();
  readonly required = input(false);
}
