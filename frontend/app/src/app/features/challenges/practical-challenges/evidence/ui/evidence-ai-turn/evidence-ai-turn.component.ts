import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericChat,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { HttpGenericService } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import {
  AI_EDIT_CLASSIFICATIONS,
  AiToolCall,
  AiTurn,
  evidenceAiTurnEndpoint,
} from '../../data-access/evidence-ai-usage';
import { AiToolKind, buildAiConversation } from '../../data-access/evidence-ai-turn-view';

/** Badge tone of what became of an edit: kept as is, edited afterwards, thrown away, or unknown. */
const CLASSIFICATION_TONES: Readonly<Record<string, 'danger' | 'gold' | 'neutral' | 'success'>> = {
  AGENT_APPLIED: 'danger',
  AGENT_APPLIED_THEN_EDITED: 'gold',
  DISCARDED: 'neutral',
  HUMAN: 'success',
  UNKNOWN: 'neutral',
};

/** Milliseconds in a second, to tell a duration in seconds. */
const MS_PER_SECOND = 1000;

/**
 * One agent turn as the conversation the student had: the question, what the agent said and the
 * tools it used in each step, in order, then the answer. What the turn spent (steps, time and tokens)
 * leads, so the professor reads the cost before the conversation. It tells what happened and in which
 * order; it does not say whether the student should have accepted it.
 * A turn recorded before the conversation was kept shows only its tools.
 */
@Component({
  selector: 'app-evidence-ai-turn',
  imports: [GenericBadge, GenericButton, GenericChat, GenericEmptyState, GenericSkeleton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (turn.isLoading()) {
      <generic-skeleton variant="text" [lines]="3" />
    } @else if (turn.error()) {
      <generic-empty-state
        [title]="'evidencePanel.aiTurn.loadError.title' | t"
        [description]="'evidencePanel.aiTurn.loadError.description' | t"
      >
        <generic-button action variant="secondary" (click)="turn.reload()">
          {{ 'evidencePanel.retry' | t }}
        </generic-button>
      </generic-empty-state>
    } @else if (data()) {
      @if (contextText() || intent()) {
        <p class="turn__context">
          @if (contextText(); as context) {
            <generic-badge tone="neutral" size="sm" data-testid="turn-context">
              {{ context }}
            </generic-badge>
          }
          @if (intent(); as label) {
            <generic-badge tone="neutral" size="sm" data-testid="turn-intent">
              {{ label }}
            </generic-badge>
          }
        </p>
      }
      @if (spend(); as line) {
        <p class="turn__spend">{{ line }}</p>
      }
      @if (conversation().blocks.length === 0) {
        <p>{{ 'evidencePanel.aiTurn.noSteps' | t }}</p>
      }
      @for (block of conversation().blocks; track block.id) {
        @if (block.type === 'chat') {
          <generic-chat
            [name]="'evidencePanel.aiTurn.chat.name' | t"
            [status]="chatStatus()"
            [messages]="block.messages"
          />
        } @else {
          <ul class="turn__tools">
            @for (row of block.rows; track row.id) {
              <li class="turn__call" [attr.data-tool]="row.toolName">
                <span>{{ toolVerb(row.kind) }}</span>
                @if (row.kind === 'OTHER' && row.toolName) {
                  <code>{{ row.toolName }}</code>
                }
                @if (row.subject) {
                  <code>{{ row.subject }}</code>
                }
                @if (row.linesAdded || row.linesRemoved) {
                  <span>
                    {{
                      'evidencePanel.aiTurn.lines'
                        | t: { added: row.linesAdded ?? 0, removed: row.linesRemoved ?? 0 }
                    }}
                  </span>
                }
                @if (row.denied) {
                  <generic-badge tone="danger" size="sm">
                    {{ 'evidencePanel.aiTurn.denied' | t }}
                  </generic-badge>
                }
                @if (row.resolution; as resolution) {
                  <generic-badge tone="primary" size="sm">
                    {{ decisionText(resolution) }}
                  </generic-badge>
                }
                @if (row.classification; as classification) {
                  <generic-badge [tone]="classificationTone(classification)" size="sm">
                    {{ classificationText(classification) }}
                  </generic-badge>
                }
                @if (row.outputEventId; as eventId) {
                  <generic-button
                    variant="secondary"
                    size="sm"
                    data-testid="view-output"
                    (click)="eventSelected.emit(eventId)"
                  >
                    {{ 'evidencePanel.aiTurn.viewOutput' | t }}
                  </generic-button>
                }
              </li>
            }
          </ul>
        }
      }
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--space-2);
      padding: var(--space-2) var(--space-3);
      border-inline-start: 2px solid var(--tpi-border);
      min-width: 0;
    }
    .turn__context,
    .turn__spend,
    .turn__call {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
      margin: 0;
    }
    .turn__spend {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .turn__tools {
      display: grid;
      gap: var(--space-2);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .turn__call {
      font-size: var(--fs-small);
      overflow-wrap: anywhere;
    }
  `,
})
export class EvidenceAiTurnComponent {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  readonly attemptId = input.required<string>();
  readonly turnId = input.required<string>();

  /** Emitted with the command event of a command row, whose output the professor asked to see. */
  readonly eventSelected = output<string>();

  readonly turn = this.http.resource<AiTurn>(() => ({
    url: evidenceAiTurnEndpoint(this.attemptId(), this.turnId()),
    context: new HttpContext().set(SKIP_ERROR_TOAST, true),
  }));

  readonly data = computed(() => (this.turn.status() === 'error' ? undefined : this.turn.value()));

  /** The turn as the conversation to render. */
  readonly conversation = computed(() => {
    const value = this.data();
    return value ? buildAiConversation(value) : { blocks: [], context: undefined };
  });

  /** The one intent of the turn: the LLM's label, else the first step's, else none. */
  readonly intent = computed(() => {
    const value = this.data();
    const label = value?.intent;
    if (label) return label;
    const stepLabel = value?.steps?.find(step => step.intentLabel)?.intentLabel;
    return stepLabel ?? null;
  });

  /** The chip with the file the student had open when asking. */
  readonly contextText = computed(() => {
    this.i18n.lang();
    const context = this.conversation().context;
    if (!context) return null;
    const base = context.line
      ? this.i18n.t('evidencePanel.aiTurn.context.withLine', {
          file: context.file,
          line: context.line,
        })
      : this.i18n.t('evidencePanel.aiTurn.context.file', { file: context.file });
    return context.neighbours > 0
      ? `${base} ${this.i18n.t('evidencePanel.aiTurn.context.neighbours', { count: context.neighbours })}`
      : base;
  });

  /** Who started the turn, under the name of the chat; nothing when the wire does not say. */
  readonly chatStatus = computed(() => {
    this.i18n.lang();
    const initiator = this.data()?.initiator;
    if (!initiator) return '';
    const key = `evidencePanel.aiTurn.initiator.${initiator}`;
    return this.i18n.has(key) ? this.i18n.t(key) : initiator;
  });

  /** Steps, duration, tokens, model and reason, only the ones the turn carries. */
  /** What the turn spent: steps, time, tokens (input and output), the model and why it ended. */
  readonly spend = computed(() => {
    this.i18n.lang();
    const value = this.data();
    if (!value) return null;
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`evidencePanel.aiTurn.footer.${key}`, params);
    const steps = value.steps?.length ?? 0;
    const tokens = (value.promptTokens ?? 0) + (value.completionTokens ?? 0);
    const parts = [
      steps > 0 ? t('steps', { count: steps }) : '',
      value.durationMs
        ? t('duration', { value: (value.durationMs / MS_PER_SECOND).toFixed(1) })
        : '',
      tokens > 0
        ? t('tokens', {
            count: tokens,
            prompt: value.promptTokens ?? 0,
            completion: value.completionTokens ?? 0,
          })
        : '',
      value.model ?? '',
      value.reason ? this.reasonText(value.reason) : '',
    ].filter(part => part !== '');
    return parts.length > 0 ? parts.join(' · ') : null;
  });

  /** The verb of a tool row: what the agent did. */
  toolVerb(kind: AiToolKind): string {
    this.i18n.lang();
    return this.i18n.t(`evidencePanel.aiTurn.tool.${kind}`);
  }

  classificationTone(
    classification: AiToolCall['classification'],
  ): 'danger' | 'gold' | 'neutral' | 'success' {
    return CLASSIFICATION_TONES[classification ?? ''] ?? 'neutral';
  }

  /** What became of the edit; a classification this screen does not know is shown verbatim. */
  classificationText(classification: string): string {
    this.i18n.lang();
    return (AI_EDIT_CLASSIFICATIONS as readonly string[]).includes(classification)
      ? this.i18n.t(`evidencePanel.aiTurn.classification.${classification}`)
      : classification;
  }

  decisionText(decision: string): string {
    this.i18n.lang();
    const key = `evidencePanel.aiTurn.decision.${decision}`;
    return this.i18n.has(key) ? this.i18n.t(key) : decision;
  }

  reasonText(reason: string): string {
    this.i18n.lang();
    const key = `evidencePanel.aiUsage.turns.reasons.${reason}`;
    return this.i18n.has(key) ? this.i18n.t(key) : reason;
  }
}
