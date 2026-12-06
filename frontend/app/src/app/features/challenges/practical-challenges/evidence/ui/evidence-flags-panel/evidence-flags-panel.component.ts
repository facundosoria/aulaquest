import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { EvidenceFlag } from '../../evidence-panel.models';
import { evidenceText, evidenceValueText } from '../../evidence-catalog';
import { evidenceFlagTone } from '../../data-access/evidence-review-signals';

/** Translation key suffixes for known flag codes (CON-501). */
const FLAG_LABEL_KEYS: Readonly<Record<string, string>> = {
  CHAIN_BREAK: 'chainBreak',
  UNEXPLAINED_GAP: 'unexplainedGap',
  PUSH_WITHOUT_TELEMETRY: 'pushWithoutTelemetry',
  PASTE_BURST_VS_AI: 'pasteBurstVsAi',
  CLOCK_SKEW: 'clockSkew',
  UNEXPLAINED_DIFF_LINES: 'unexplainedDiffLines',
  IMAGE_DIGEST_MISMATCH: 'imageDigestMismatch',
  CAPTURE_DISABLED: 'captureDisabled',
  CAPTURE_LOST_WHILE_FILES_CHANGED: 'captureLostWhileFilesChanged',
  DEVICE_CHANGED: 'deviceChanged',
  EGRESS_BLOCKED: 'egressBlocked',
  EXTERNAL_PASTE: 'externalPaste',
  PASTE_AFTER_FOCUS_LOSS: 'pasteAfterFocusLoss',
  SUDDEN_COMPLETION: 'suddenCompletion',
  TYPING_PACE_EXCEEDED: 'typingPaceExceeded',
  EGRESS_TO_WATCHED_HOST: 'egressToWatchedHost',
  LARGE_INSERTION: 'largeInsertion',
  CUMULATIVE_EXTERNAL_PASTE: 'cumulativeExternalPaste',
  SHARED_EXTERNAL_PASTE: 'sharedExternalPaste',
  SHARED_DEVICE: 'sharedDevice',
  LINEAR_AUTHORSHIP: 'linearAuthorship',
  FIRST_RUN_SUCCESS: 'firstRunSuccess',
  RETURN_THEN_BURST: 'returnThenBurst',
  COPILOT_CUSTOMIZATION_IN_WORKSPACE: 'assistantCustomization',
  ASSISTANT_CUSTOMIZATION_IN_WORKSPACE: 'assistantCustomization',
  DELEGATED_STATEMENT: 'delegatedStatement',
  AI_REQUEST_UNRECOGNIZED_CLIENT: 'aiRequestUnrecognizedClient',
  AGENT_REVERT_THEN_PASTE: 'agentRevertThenPaste',
  LATE_AGENT_COMPLETION: 'lateAgentCompletion',
  AGENT_TEST_LOOP: 'agentTestLoop',
  SHARED_PROMPT: 'sharedPrompt',
};

/**
 * Presents the flags of an attempt (DSH-005). It states once that flags prompt
 * review and are not findings, and it never shows a score or a verdict (TML-020).
 */
@Component({
  selector: 'app-evidence-flags-panel',
  imports: [GenericBadge, GenericButtonStyle, GenericEmptyState, TPipe],
  template: `
    <section class="flags" [attr.aria-label]="'evidencePanel.flags.ariaLabel' | t">
      <p class="flags__notice" role="note">
        {{ 'evidencePanel.flags.notice' | t }}
      </p>
      @if (flags().length === 0) {
        <generic-empty-state
          [title]="'evidencePanel.flags.empty.title' | t"
          [description]="'evidencePanel.flags.empty.description' | t"
        />
      } @else {
        <ul class="flags__list">
          @for (flag of flags(); track flag.code + flag.severity) {
            <li>
              <button
                genericButton
                variant="quiet"
                type="button"
                class="flags__signal"
                [attr.aria-label]="evidenceAriaLabel(flag.code)"
                (click)="onFlagClick(flag)"
              >
                <span class="flags__head">
                  <generic-badge [tone]="tone(flag.code)">
                    {{ severity(flag.severity) }}
                  </generic-badge>
                </span>
                <span class="flags__text">{{ label(flag.code) }}</span>
                <span class="flags__go">{{ goLabel(flag) }}</span>
              </button>
            </li>
          }
        </ul>
      }
    </section>
  `,
  styles: `
    .flags__notice {
      margin: 0 0 0.75rem;
      color: var(--text-secondary);
      font-size: 0.8125rem;
    }
    .flags__list {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
    }
    /* One signal per row: severity and code on the first line, the sentence on
       its own line under them, and where it leads at the right. A fixed-height
       control with no wrapping (the kit's button) is what crammed the text. */
    .flags__signal {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      gap: 0.25rem 1rem;
      align-items: center;
      width: 100%;
      height: auto;
      min-width: 0;
      white-space: normal;
      padding: 0.75rem 0;
      border: 0;
      border-top: 1px solid var(--tpi-border);
      background: transparent;
      color: inherit;
      font: inherit;
      text-align: left;
      cursor: pointer;
    }
    .flags__list li:first-child .flags__signal {
      border-top: 0;
      padding-top: 0;
    }
    .flags__signal:hover .flags__text {
      text-decoration: underline;
      text-underline-offset: 0.2em;
    }
    .flags__signal:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }
    .flags__head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem;
      min-width: 0;
    }
    .flags__severity {
      flex: none;
      padding: 0.125rem 0.375rem;
      border: 1px solid var(--border-subtle);
      border-radius: 0.25rem;
      color: var(--text-secondary);
      font-size: 0.625rem;
      font-weight: 600;
      letter-spacing: 0.06em;
      text-transform: uppercase;
    }
    .flags__code {
      font-family: var(--tpi-font-mono, monospace);
      font-size: 0.75rem;
      font-weight: 500;
      overflow-wrap: anywhere;
    }
    .flags__text {
      grid-column: 1;
      min-width: 0;
      overflow-wrap: anywhere;
      color: var(--tpi-text);
      font-size: 0.875rem;
      line-height: 1.45;
    }
    .flags__go {
      grid-row: 1 / 3;
      grid-column: 2;
      align-self: center;
      color: var(--text-secondary);
      font-size: 0.75rem;
      white-space: nowrap;
    }
    @media (max-width: 35rem) {
      .flags__signal {
        grid-template-columns: minmax(0, 1fr);
      }
      .flags__go {
        grid-row: auto;
        grid-column: 1;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceFlagsPanelComponent {
  private readonly i18n = inject(I18nPort);

  /** The flags to present. */
  readonly flags = input.required<readonly EvidenceFlag[]>();

  /** Emitted when the user clicks a flag, so the container can scroll to the evidence. */
  readonly flagClicked = output<EvidenceFlag>();

  /**
   * The human text of a flag code, or the code verbatim when it is unknown
   * (CON-501).
   * @param code the flag code
   * @returns the text to show
   */
  label(code: string): string {
    if (!Object.hasOwn(FLAG_LABEL_KEYS, code)) return code;
    return evidenceText(this.i18n, `evidencePanel.flags.labels.${FLAG_LABEL_KEYS[code]}`);
  }

  /** The badge tone: the strongest for a grave signal, neutral for the rest. */
  tone(code: string): 'danger' | 'neutral' {
    return evidenceFlagTone(code);
  }

  severity(code: string): string {
    return evidenceValueText(this.i18n, 'severity', code);
  }

  /** Accessible label for opening the evidence associated with a flag. */
  evidenceAriaLabel(code: string): string {
    return this.i18n.t('evidencePanel.flags.viewEvidence', { label: this.label(code) });
  }

  /**
   * Where the signal leads when activated: the first evidence event it points
   * at, or the whole session when it points at none (CLOCK_SKEW, for instance).
   * @param flag the flag
   * @returns the localized destination text
   */
  goLabel(flag: EvidenceFlag): string {
    const eventId = flag.evidenceEventIds[0];
    return eventId
      ? this.i18n.t('evidencePanel.flags.goToEvent')
      : this.i18n.t('evidencePanel.flags.goToSession');
  }

  /**
   * Emits the clicked flag.
   * @param flag the flag that was clicked
   */
  onFlagClick(flag: EvidenceFlag): void {
    this.flagClicked.emit(flag);
  }
}
