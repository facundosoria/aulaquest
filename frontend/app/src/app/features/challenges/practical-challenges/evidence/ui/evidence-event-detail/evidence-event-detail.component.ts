import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericChat,
  GenericCodeBlock,
  GenericDataList,
  GenericDisclosure,
  GenericEmptyState,
  GenericSpinner,
  GenericTable,
  GenericText,
  type GenericDataItem,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import {
  EvidenceDetailState,
  commandOutputCandidates,
  toEventDetail,
  type ConsoleLogEntryDetail,
  type DevtoolsCommandEventDetail,
} from '../../evidence-event-detail.state';
import {
  evidenceAssistanceText,
  evidenceClassifierStatusText,
  evidenceCredentialScopeText,
  evidenceEventText,
  evidenceEventSummary,
  evidencePreviewDetailText,
  evidenceSkippedKeyText,
  evidenceText,
  evidenceValueText,
} from '../../evidence-catalog';
import { EvidenceAiTurnComponent } from '../evidence-ai-turn/evidence-ai-turn.component';
import { EvidenceCommandOutputComponent } from '../evidence-command-output/evidence-command-output.component';
import { EvidenceEventHelpComponent } from '../evidence-event-help/evidence-event-help.component';
import { AI_POLICIES } from '../../data-access/evidence-ai-usage';
import { evidenceFlagReasonsOf } from '../../data-access/evidence-flag-reasons';
import {
  ConfidenceLabel,
  ErasureAuditPayload,
  EvidenceFlag,
  EvidenceSkippedKey,
  TimelineItem,
} from '../../evidence-panel.models';
import { formatEvidenceTimestamp } from '../../evidence-timestamps';
import {
  cleanTerminalText,
  consoleText,
  devtoolsCommandText,
} from '../../data-access/terminal-text';
import { eventFacts } from './evidence-event-facts';

/** Translation key suffixes for confidence labels (same keys as the timeline). */
const CONFIDENCE_LABEL_KEYS: Readonly<Record<ConfidenceLabel, string>> = {
  ATTESTED: 'attested',
  CORROBORATED: 'corroborated',
  CLIENT_REPORTED: 'clientReported',
};

/**
 * Translation keys of the structured field labels. A key outside the map is
 * rendered verbatim, so an unknown payload field is never blank.
 */
const FIELD_LABEL_KEYS: Readonly<Record<string, string>> = {
  path: 'families.fileChange.path',
  op: 'families.fileChange.op',
  linesAdded: 'families.fileChange.changes',
  linesRemoved: 'families.fileChange.changes',
  diff: 'families.fileChange.diff',
  contentHash: 'families.fileSnapshot.contentHash',
  content: 'families.fileSnapshot.content',
  command: 'families.terminalCommand.command',
  cwd: 'families.terminalCommand.cwd',
  startedAt: 'families.terminalCommand.startedAt',
  chunk: 'families.terminalOutput.chunk',
  runId: 'families.run.runId',
  kind: 'families.run.runKind',
  toolchainAlias: 'families.run.toolchainAlias',
  imageDigest: 'families.run.imageDigest',
  exitCode: 'families.run.exitCode',
  durationMs: 'families.run.durationMs',
  terminatedBy: 'families.run.terminatedBy',
  testSummary: 'families.run.testSummary',
  ref: 'families.push.ref',
  oldSha: 'families.push.oldSha',
  newSha: 'families.push.newSha',
  commitCount: 'families.push.commitCount',
  packBytes: 'families.push.packBytes',
  changedFiles: 'families.push.changedFiles',
  addedLines: 'families.push.changes',
  removedLines: 'families.push.changes',
  clientTrigger: 'families.push.clientTrigger',
  reasonCode: 'families.push.reasonCode',
  claimedOldSha: 'families.push.claimedOldSha',
  claimedNewSha: 'families.push.claimedNewSha',
  clientRequestId: 'families.ai.request.clientRequestId',
  interactionKey: 'families.ai.interactionKey',
  aiPolicy: 'families.ai.request.aiPolicy',
  attemptMode: 'families.ai.request.attemptMode',
  hintStep: 'families.ai.request.hintStep',
  intentLabel: 'families.ai.request.intentLabel',
  client: 'families.ai.request.client',
  initiator: 'families.ai.request.initiator',
  contextFiles: 'families.ai.request.contextFiles',
  launchedBy: 'families.run.launchedBy',
  message: 'families.ai.message',
  contextDigest: 'families.ai.request.contextDigest',
  state: 'families.ai.response.state',
  conversationId: 'families.ai.response.conversationId',
  latencyMs: 'families.ai.response.latencyMs',
  llmInteractionId: 'families.ai.response.llmInteractionId',
  provider: 'families.ai.response.provider',
  model: 'families.ai.response.model',
  credentialScope: 'families.ai.response.credential',
  tokens: 'families.ai.response.tokens',
  guardAction: 'families.ai.response.guardAction',
  toolName: 'families.ai.toolCall.toolName',
  skippedKeys: 'families.ai.skippedKeys',
  classifierStatus: 'families.ai.classifier',
  deniedReason: 'families.ai.denied.reason',
  deniedPolicy: 'families.ai.denied.policy',
  deniedLevel: 'families.ai.denied.level',
  usedTokens: 'families.ai.denied.used',
  capTokens: 'families.ai.denied.cap',
  deniedClient: 'families.ai.denied.client',
  deniedTool: 'families.ai.denied.tool',
  payload: 'families.fields.payload',
  question: 'families.ai.question',
  response: 'families.ai.answer',
  file: 'families.clipboard.file',
  clipboardLines: 'families.clipboard.lines',
  clipboardCharacters: 'families.clipboard.characters',
  applied: 'families.clipboard.applied',
  textHash: 'families.clipboard.textHash',
  range: 'families.clipboard.range',
  recordedBytes: 'families.clipboard.bytes',
};

/** Translation key suffixes of the enum codes rendered as values. */
const VALUE_LABEL_KEYS: Readonly<Record<string, Readonly<Record<string, string>>>> = {
  op: { CREATE: 'create', MODIFY: 'modify', DELETE: 'delete', RENAME: 'rename' },
  runKind: { BUILD: 'build', RUN: 'run', TEST: 'test' },
  terminatedBy: {
    EXIT: 'exit',
    TIMEOUT: 'timeout',
    OOM: 'oom',
    CANCELLED: 'cancelled',
    DAEMON_ERROR: 'daemonError',
  },
  aiState: { completed: 'completed', blocked: 'blocked', unavailable: 'unavailable' },
  pushReason: {
    FORBIDDEN_REF: 'forbiddenRef',
    FORCE_PUSH: 'forcePush',
    DELETION: 'deletion',
    ATTEMPT_NOT_ACTIVE: 'attemptNotActive',
    SESSION_NOT_ACTIVE: 'sessionNotActive',
    PACK_TOO_LARGE: 'packTooLarge',
  },
  clientTrigger: { STUDENT: 'student', AUTO_PERIODIC: 'autoPeriodic', SUBMIT: 'submit' },
};

/** Translation key suffixes of the erasure reasons (CON-008 audit). */
const ERASURE_REASON_LABEL_KEYS: Readonly<Record<string, string>> = {
  CREDENTIAL_EXPOSURE: 'credentialExposure',
  PERSONAL_DATA_EXPOSURE: 'personalDataExposure',
  SENSITIVE_DATA_EXPOSURE: 'sensitiveDataExposure',
};

/**
 * The inline detail of one timeline fact (#6579).
 *
 * It presents the lazy payload read of the container: the per-type structured
 * view when the payload is available, the erasure notice (with the permitted
 * audit) for a CON-008 marker, and the denied / not-found / disabled / error
 * states. Every value is read defensively and an unknown code renders verbatim.
 */
@Component({
  selector: 'app-evidence-event-detail',
  imports: [
    NgTemplateOutlet,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericChat,
    GenericCodeBlock,
    GenericDataList,
    GenericDisclosure,
    GenericEmptyState,
    GenericSpinner,
    GenericTable,
    GenericText,
    TPipe,
    EvidenceAiTurnComponent,
    EvidenceCommandOutputComponent,
    EvidenceEventHelpComponent,
  ],
  template: `
    <section
      class="detail"
      [class.detail--drawer]="contextual()"
      role="region"
      [attr.aria-label]="drawerTitle()"
    >
      @if (!contextual()) {
        <header class="detail__head">
          <div class="detail__heading">
            <span class="detail__type">{{ eventName() }}</span>
            <span class="detail__time">{{ timestamp(item().serverTs) }}</span>
          </div>
          <generic-button
            variant="ghost"
            size="sm"
            [ariaLabel]="'evidencePanel.detail.drawer.close' | t"
            (click)="closed.emit()"
          >
            {{ 'evidencePanel.detail.close' | t }}
          </generic-button>
        </header>
        <h2 class="detail__title">{{ eventName() }}</h2>
      }
      @if (!contextual()) {
        <p>{{ eventSummary() }}</p>
      } @else {
        <p class="detail__explanation">{{ eventHelp() }}</p>
      }
      @if (reasons().length > 0) {
        <generic-callout tone="warning" [title]="'evidencePanel.detail.flagged.title' | t">
          <ul class="detail__reasons">
            @for (reason of reasons(); track $index) {
              <li>
                <strong>{{ reason.verbatimTitle ?? (reason.titleKey | t) }}</strong>
                <span>
                  {{ reason.factsKey ? (reason.factsKey | t: reason.params) : (reason.whyKey | t) }}
                </span>
                <span class="detail__limit">{{ reason.limitKey | t }}</span>
              </li>
            }
          </ul>
        </generic-callout>
      }
      @switch (state()) {
        @case ('loading') {
          <generic-spinner size="sm" [label]="'evidencePanel.detail.states.loading' | t" />
        }
        @case ('ready') {
          @if (attemptId() && turnId()) {
            <app-evidence-ai-turn
              [attemptId]="attemptId() ?? ''"
              [turnId]="turnId() ?? ''"
              (eventSelected)="outputRequested.emit($event)"
            />
            <generic-disclosure
              density="compact"
              [title]="'evidencePanel.detail.turnRequest.title' | t"
              [summary]="'evidencePanel.detail.turnRequest.summary' | t"
            >
              <ng-container [ngTemplateOutlet]="readyContent" />
            </generic-disclosure>
          } @else {
            <ng-container [ngTemplateOutlet]="readyContent" />
          }
          <ng-template #readyContent>
            @if (detail(); as d) {
              @switch (d.kind) {
                @case ('file-change') {
                  <dl class="detail__fields">
                    @if (d.path) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('path') }}</dt>
                        <dd class="detail__mono">{{ d.path }}</dd>
                      </div>
                    }
                    @if (d.op) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('op') }}</dt>
                        <dd>{{ valueLabel('op', d.op) }}</dd>
                      </div>
                    }
                    @if (d.linesAdded !== undefined || d.linesRemoved !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('linesAdded') }}</dt>
                        <dd>{{ lineCounts(d.linesAdded, d.linesRemoved) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.diff; as diff) {
                    <generic-code-block [code]="diff" language="diff" [filename]="d.path ?? ''" />
                  }
                }
                @case ('file-snapshot') {
                  <dl class="detail__fields">
                    @if (d.path) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('path') }}</dt>
                        <dd class="detail__mono">{{ d.path }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.content; as content) {
                    <generic-code-block [code]="content" [filename]="d.path ?? ''" />
                  }
                }
                @case ('terminal-command') {
                  @if (d.launchedBy; as launcher) {
                    <p class="detail__launcher">
                      <generic-badge
                        [tone]="launcher === 'AGENT' ? 'gold' : 'neutral'"
                        size="sm"
                        data-testid="command-launcher"
                      >
                        {{ launcherBadge(launcher) }}
                      </generic-badge>
                    </p>
                  }
                  <dl class="detail__fields">
                    @if (d.cwd) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('cwd') }}</dt>
                        <dd class="detail__mono">{{ d.cwd }}</dd>
                      </div>
                    }
                    @if (d.startedAt) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('startedAt') }}</dt>
                        <dd>{{ timestamp(d.startedAt) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.command; as command) {
                    @if (attemptId(); as attempt) {
                      <app-evidence-command-output
                        [attemptId]="attempt"
                        [commandEventId]="item().eventId"
                        [command]="command"
                        [candidateIds]="outputCandidates()"
                      />
                    } @else {
                      <generic-code-block [code]="terminalText(command)" />
                    }
                  }
                }
                @case ('terminal-output') {
                  @if (d.commandEventId; as commandId) {
                    <generic-button
                      variant="secondary"
                      size="sm"
                      data-testid="view-command"
                      (click)="eventSelected.emit(commandId)"
                    >
                      {{ 'evidencePanel.detail.families.terminalOutput.viewCommand' | t }}
                    </generic-button>
                  }
                  @if (d.chunk; as chunk) {
                    <generic-code-block [code]="terminalText(chunk)" />
                  }
                  @if (d.truncated) {
                    <p class="detail__note" role="note">
                      {{ 'evidencePanel.detail.families.terminalOutput.truncatedNote' | t }}
                    </p>
                  }
                }
                @case ('run-started') {
                  <dl class="detail__fields">
                    @if (d.runKind) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('kind') }}</dt>
                        <dd>{{ valueLabel('runKind', d.runKind) }}</dd>
                      </div>
                    }
                    @if (d.launchedBy) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('launchedBy') }}</dt>
                        <dd>{{ launcherLabel(d.launchedBy) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.command; as command) {
                    <generic-code-block [code]="terminalText(command)" />
                  }
                }
                @case ('run-finished') {
                  <dl class="detail__fields">
                    @if (d.runKind) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('kind') }}</dt>
                        <dd>{{ valueLabel('runKind', d.runKind) }}</dd>
                      </div>
                    }
                    @if (d.exitCode !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('exitCode') }}</dt>
                        <dd>{{ d.exitCode }}</dd>
                      </div>
                    }
                    @if (d.durationMs !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('durationMs') }}</dt>
                        <dd>{{ durationLabel(d.durationMs) }}</dd>
                      </div>
                    }
                    @if (d.terminatedBy) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('terminatedBy') }}</dt>
                        <dd>{{ valueLabel('terminatedBy', d.terminatedBy) }}</dd>
                      </div>
                    }
                    @if (d.testSummary; as summary) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('testSummary') }}</dt>
                        <dd class="detail__counts">
                          @if (summary.passed !== undefined) {
                            <span>
                              {{ 'evidencePanel.detail.families.run.testsPassed' | t }}:
                              {{ summary.passed }}
                            </span>
                          }
                          @if (summary.failed !== undefined) {
                            <span>
                              {{ 'evidencePanel.detail.families.run.testsFailed' | t }}:
                              {{ summary.failed }}
                            </span>
                          }
                          @if (summary.skipped !== undefined) {
                            <span>
                              {{ 'evidencePanel.detail.families.run.testsSkipped' | t }}:
                              {{ summary.skipped }}
                            </span>
                          }
                        </dd>
                      </div>
                    }
                  </dl>
                  @if (d.command; as command) {
                    <generic-code-block [code]="terminalText(command)" />
                  }
                }
                @case ('ai-request') {
                  @if (d.continuation) {
                    <p class="detail__note" role="note">
                      {{ 'evidencePanel.detail.families.ai.continuationNote' | t }}
                    </p>
                  } @else if (d.message; as message) {
                    <generic-chat
                      [name]="'evidencePanel.detail.families.ai.tutorName' | t"
                      [status]="'evidencePanel.detail.families.ai.question' | t"
                      [messages]="[{ text: message, from: 'me' }]"
                    />
                  }
                  <dl class="detail__fields">
                    @if (d.aiPolicy) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('aiPolicy') }}</dt>
                        <dd>{{ policyLabel(d.aiPolicy) }}</dd>
                      </div>
                    }
                    @if (d.attemptMode) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('attemptMode') }}</dt>
                        <dd>{{ attemptModeLabel(d.attemptMode) }}</dd>
                      </div>
                    }
                    @if (d.hintStep !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('hintStep') }}</dt>
                        <dd>{{ d.hintStep }}</dd>
                      </div>
                    }
                    @if (d.intentLabel) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('intentLabel') }}</dt>
                        <dd>{{ d.intentLabel }}</dd>
                      </div>
                    }
                    @if (d.client) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('client') }}</dt>
                        <dd>{{ d.client }}</dd>
                      </div>
                    }
                    @if (d.initiator) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('initiator') }}</dt>
                        <dd>{{ d.initiator }}</dd>
                      </div>
                    }
                    @if (d.contextFiles?.length) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('contextFiles') }}</dt>
                        <dd class="detail__mono">{{ d.contextFiles?.join(', ') }}</dd>
                      </div>
                    }
                  </dl>
                }
                @case ('ai-tool-call') {
                  <dl class="detail__fields">
                    @if (d.toolName) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('toolName') }}</dt>
                        <dd class="detail__mono">{{ d.toolName }}</dd>
                      </div>
                    }
                    @if (d.path) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('path') }}</dt>
                        <dd class="detail__mono">{{ d.path }}</dd>
                      </div>
                    }
                    @if (d.linesAdded !== undefined || d.linesRemoved !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('linesAdded') }}</dt>
                        <dd>{{ lineCounts(d.linesAdded, d.linesRemoved) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.patch; as patch) {
                    <generic-code-block [code]="patch" language="diff" [filename]="d.path ?? ''" />
                    @if (d.patchTruncated) {
                      <p class="detail__note" role="note">
                        {{ 'evidencePanel.detail.families.ai.toolCall.truncatedNote' | t }}
                      </p>
                    }
                  }
                  @if (d.command; as command) {
                    <generic-code-block [code]="terminalText(command)" />
                  }
                }
                @case ('ai-response') {
                  @if (d.message; as message) {
                    <generic-chat
                      [name]="'evidencePanel.detail.families.ai.tutorName' | t"
                      [status]="'evidencePanel.detail.families.ai.answer' | t"
                      [messages]="[{ text: message, from: 'them' }]"
                    />
                  }
                  <dl class="detail__fields">
                    @if (d.aiState) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('state') }}</dt>
                        <dd>{{ valueLabel('aiState', d.aiState) }}</dd>
                      </div>
                    }
                    @if (d.latencyMs !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('latencyMs') }}</dt>
                        <dd>{{ durationLabel(d.latencyMs) }}</dd>
                      </div>
                    }
                    @if (d.provider) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('provider') }}</dt>
                        <dd>{{ d.provider }}</dd>
                      </div>
                    }
                    @if (d.model) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('model') }}</dt>
                        <dd>{{ d.model }}</dd>
                      </div>
                    }
                    @if (credentialLabel(d.credentialScope); as credential) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('credentialScope') }}</dt>
                        <dd>{{ credential }}</dd>
                      </div>
                    }
                    @if (d.tokens !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('tokens') }}</dt>
                        <dd>{{ d.tokens }}</dd>
                      </div>
                    }
                    @if (d.guardAction) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('guardAction') }}</dt>
                        <dd>{{ d.guardAction }}</dd>
                      </div>
                    }
                    @if (classifierLabel(d.classifierStatus); as classifier) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('classifierStatus') }}</dt>
                        <dd>{{ classifier }}</dd>
                      </div>
                    }
                    @for (skipped of d.skippedKeys ?? []; track $index) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('skippedKeys') }}</dt>
                        <dd>{{ skippedKeyLabel(skipped) }}</dd>
                      </div>
                    }
                  </dl>
                }
                @case ('ai-policy-denied') {
                  <dl class="detail__fields">
                    @if (d.reason) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('deniedReason') }}</dt>
                        <dd>{{ blockReasonLabel(d.reason) }}</dd>
                      </div>
                    }
                    @if (d.aiPolicy) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('deniedPolicy') }}</dt>
                        <dd>{{ policyLabel(d.aiPolicy) }}</dd>
                      </div>
                    }
                    @if (d.assistance) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('deniedLevel') }}</dt>
                        <dd>{{ assistanceLabel(d.assistance) }}</dd>
                      </div>
                    }
                    @if (d.tokenCap; as cap) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('usedTokens') }}</dt>
                        <dd>{{ cap.usedTokens }}</dd>
                      </div>
                      <div class="detail__field">
                        <dt>{{ fieldLabel('capTokens') }}</dt>
                        <dd>{{ cap.capTokens }}</dd>
                      </div>
                    }
                    @if (classifierLabel(d.classifierStatus); as classifier) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('classifierStatus') }}</dt>
                        <dd>{{ classifier }}</dd>
                      </div>
                    }
                    @if (d.client) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('deniedClient') }}</dt>
                        <dd>{{ d.client }}</dd>
                      </div>
                    }
                    @if (d.toolName) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('deniedTool') }}</dt>
                        <dd class="detail__mono">{{ d.toolName }}</dd>
                      </div>
                    }
                  </dl>
                }
                @case ('push-accepted') {
                  <dl class="detail__fields">
                    @if (d.ref) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('ref') }}</dt>
                        <dd class="detail__mono">{{ d.ref }}</dd>
                      </div>
                    }
                    @if (d.commitCount !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('commitCount') }}</dt>
                        <dd>{{ d.commitCount }}</dd>
                      </div>
                    }
                    @if (d.addedLines !== undefined || d.removedLines !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('addedLines') }}</dt>
                        <dd>{{ lineCounts(d.addedLines, d.removedLines) }}</dd>
                      </div>
                    }
                    @if (d.clientTrigger) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('clientTrigger') }}</dt>
                        <dd>{{ valueLabel('clientTrigger', d.clientTrigger) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.changedFiles; as files) {
                    @if (files.length > 0) {
                      <p class="detail__label">{{ fieldLabel('changedFiles') }}</p>
                      <ul class="detail__files">
                        @for (file of files; track file) {
                          <li class="detail__mono">{{ file }}</li>
                        }
                      </ul>
                    }
                  }
                }
                @case ('push-rejected') {
                  <dl class="detail__fields">
                    @if (d.ref) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('ref') }}</dt>
                        <dd class="detail__mono">{{ d.ref }}</dd>
                      </div>
                    }
                    @if (d.pushReason) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('reasonCode') }}</dt>
                        <dd>{{ valueLabel('pushReason', d.pushReason) }}</dd>
                      </div>
                    }
                  </dl>
                }
                @case ('editor-copy') {
                  <dl class="detail__fields">
                    @if (d.file) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('file') }}</dt>
                        <dd class="detail__mono">{{ d.file }}</dd>
                      </div>
                    }
                    @if (d.lines !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('clipboardLines') }}</dt>
                        <dd>{{ d.lines }}</dd>
                      </div>
                    }
                    @if (d.characters !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('clipboardCharacters') }}</dt>
                        <dd>{{ d.characters }}</dd>
                      </div>
                    }
                  </dl>
                  <p class="detail__note" role="note">
                    {{ 'evidencePanel.detail.families.clipboard.copyNote' | t }}
                  </p>
                }
                @case ('editor-paste') {
                  <dl class="detail__fields">
                    @if (d.file) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('file') }}</dt>
                        <dd class="detail__mono">{{ d.file }}</dd>
                      </div>
                    }
                    @if (d.applied !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('applied') }}</dt>
                        <dd>{{ appliedLabel(d.applied) }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.content; as content) {
                    <generic-code-block [code]="content" [filename]="d.file ?? ''" />
                  }
                  @if (d.truncated) {
                    <p class="detail__note" role="note">
                      {{ 'evidencePanel.detail.families.clipboard.truncatedNote' | t }}
                    </p>
                  }
                }
                @case ('egress-blocked') {
                  <dl class="detail__fields">
                    @if (d.destinationHost) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.destination' | t }}</dt>
                        <dd class="detail__mono">
                          {{ d.destinationHost
                          }}{{ d.destinationPort ? ':' + d.destinationPort : '' }}
                        </dd>
                      </div>
                    }
                    @if (d.protocol) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.protocol' | t }}</dt>
                        <dd class="detail__mono">{{ d.protocol }}</dd>
                      </div>
                    }
                    @if (d.count !== undefined) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.attempts' | t }}</dt>
                        <dd>{{ d.count }}</dd>
                      </div>
                    }
                    @if (d.origin === 'PREVIEW') {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.surface' | t }}</dt>
                        <dd>{{ 'evidencePanel.detail.families.preview.surfacePreview' | t }}</dd>
                      </div>
                    }
                  </dl>
                  <p class="detail__note" role="note">
                    {{ 'evidencePanel.detail.families.preview.egressNote' | t }}
                  </p>
                }
                @case ('preview-window') {
                  <dl class="detail__fields">
                    <div class="detail__field">
                      <dt>{{ 'evidencePanel.detail.families.preview.window' | t }}</dt>
                      <dd>
                        {{
                          (d.opened
                            ? 'evidencePanel.detail.families.preview.windowOpen'
                            : 'evidencePanel.detail.families.preview.windowClosed'
                          ) | t
                        }}
                      </dd>
                    </div>
                    @if (d.port !== undefined) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.port' | t }}</dt>
                        <dd class="detail__mono">{{ d.port }}</dd>
                      </div>
                    }
                    @if (d.durationMs !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('durationMs') }}</dt>
                        <dd>{{ durationLabel(d.durationMs) }}</dd>
                      </div>
                    }
                  </dl>
                  <p class="detail__note" role="note">
                    {{ 'evidencePanel.detail.families.preview.windowNote' | t }}
                  </p>
                }
                @case ('devtools') {
                  <dl class="detail__fields">
                    <div class="detail__field">
                      <dt>{{ 'evidencePanel.detail.families.preview.devtools' | t }}</dt>
                      <dd>
                        {{
                          (d.opened
                            ? 'evidencePanel.detail.families.preview.devtoolsOpen'
                            : 'evidencePanel.detail.families.preview.devtoolsClosed'
                          ) | t
                        }}
                      </dd>
                    </div>
                    @if (d.durationMs !== undefined) {
                      <div class="detail__field">
                        <dt>{{ fieldLabel('durationMs') }}</dt>
                        <dd>{{ durationLabel(d.durationMs) }}</dd>
                      </div>
                    }
                  </dl>
                  <p class="detail__note" role="note">
                    {{ 'evidencePanel.detail.families.preview.devtoolsNote' | t }}
                  </p>
                }
                @case ('console-summary') {
                  <dl class="detail__fields">
                    @if (d.errorCount !== undefined) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.errors' | t }}</dt>
                        <dd>{{ d.errorCount }}</dd>
                      </div>
                    }
                    @if (d.warningCount !== undefined) {
                      <div class="detail__field">
                        <dt>{{ 'evidencePanel.detail.families.preview.warnings' | t }}</dt>
                        <dd>{{ d.warningCount }}</dd>
                      </div>
                    }
                  </dl>
                  @if (d.errors.length > 0) {
                    <p class="detail__label">
                      {{ 'evidencePanel.detail.families.preview.mostFrequent' | t }}
                    </p>
                    <ul class="detail__files">
                      @for (error of d.errors; track $index) {
                        <li class="detail__mono">
                          {{ error.message }}{{ error.count ? ' (×' + error.count + ')' : '' }}
                        </li>
                      }
                    </ul>
                  }
                }
                @case ('devtools-command') {
                  <generic-code-block
                    [code]="devtoolsText(d)"
                    [filename]="'evidencePanel.detail.families.preview.devtoolsTitle' | t"
                  />
                  @if (d.truncated) {
                    <p class="detail__note" role="note">
                      {{ 'evidencePanel.detail.families.preview.devtoolsTruncated' | t }}
                    </p>
                  }
                  @if (d.droppedBefore > 0) {
                    <p class="detail__note" role="note">
                      {{
                        'evidencePanel.detail.families.preview.devtoolsDropped'
                          | t: { count: d.droppedBefore }
                      }}
                    </p>
                  }
                }
                @case ('console-log') {
                  @if (d.entries.length > 0) {
                    <generic-code-block
                      [code]="consoleText(d.entries)"
                      [filename]="'evidencePanel.detail.families.preview.logTitle' | t"
                    />
                    <generic-disclosure
                      density="compact"
                      [title]="'evidencePanel.detail.families.preview.viewAsTable' | t"
                      [summary]="'evidencePanel.detail.families.preview.viewAsTableSummary' | t"
                    >
                      <generic-table
                        [caption]="'evidencePanel.detail.families.preview.logTitle' | t"
                        [columns]="logColumns()"
                        [rows]="logRows(d.entries)"
                        rowKey="id"
                        [compact]="true"
                        [searchable]="false"
                        [pageSize]="10"
                        [rowTone]="logRowTone"
                      />
                    </generic-disclosure>
                  }
                  @if (d.dropped > 0) {
                    <p class="detail__note" role="note">
                      {{
                        'evidencePanel.detail.families.preview.logDropped' | t: { count: d.dropped }
                      }}
                    </p>
                  }
                  <p class="detail__note" role="note">
                    {{ 'evidencePanel.detail.families.preview.logNote' | t }}
                  </p>
                }
                @case ('fields') {
                  <p>{{ 'evidencePanel.detail.unclassifiedContent' | t }}</p>
                }
                @default {
                  @if (facts(); as view) {
                    @if (view.rows.length > 0) {
                      <dl class="detail__fields">
                        @for (row of view.rows; track $index) {
                          <div class="detail__field">
                            <dt>{{ row.label }}</dt>
                            <dd [class.detail__mono]="row.mono">{{ row.value }}</dd>
                          </div>
                        }
                      </dl>
                    }
                    @if (view.note; as note) {
                      <p class="detail__note" role="note">{{ note }}</p>
                    }
                    @if (view.technical.length > 0) {
                      <generic-disclosure
                        density="compact"
                        [title]="'evidencePanel.detail.technical.title' | t"
                        [summary]="'evidencePanel.detail.technical.summary' | t"
                      >
                        <generic-data-list [items]="view.technical" [dense]="true" />
                      </generic-disclosure>
                    }
                  }
                }
              }
            }
          </ng-template>
        }
        @case ('erased') {
          <section class="detail__erased" aria-labelledby="evidence-detail-erased-title">
            <h3 id="evidence-detail-erased-title">
              {{ 'evidencePanel.detail.erased.title' | t }}
            </h3>
            <p>{{ 'evidencePanel.detail.erased.notice' | t }}</p>
          </section>
          @if (audit(); as record) {
            <section class="detail__audit" aria-labelledby="evidence-detail-audit-title">
              <h4 id="evidence-detail-audit-title">
                {{ 'evidencePanel.detail.erased.auditTitle' | t }}
              </h4>
              <dl class="detail__fields">
                <div class="detail__field">
                  <dt>{{ 'evidencePanel.detail.erased.reason' | t }}</dt>
                  <dd>{{ erasureReasonLabel(record.reason) }}</dd>
                </div>
                <div class="detail__field">
                  <dt>{{ 'evidencePanel.detail.erased.erasedAt' | t }}</dt>
                  <dd>{{ timestamp(record.erasedAt) }}</dd>
                </div>
              </dl>
            </section>
          }
        }
        @case ('denied') {
          <generic-callout tone="danger" [title]="'evidencePanel.detail.states.denied.title' | t">
            <generic-text [muted]="false">
              {{ 'evidencePanel.detail.states.denied.description' | t }}
            </generic-text>
          </generic-callout>
        }
        @case ('notFound') {
          <generic-empty-state
            [title]="'evidencePanel.detail.states.notFound.title' | t"
            [description]="'evidencePanel.detail.states.notFound.description' | t"
          />
        }
        @case ('disabled') {
          <generic-callout
            tone="warning"
            [title]="'evidencePanel.detail.states.disabled.title' | t"
          >
            <generic-text [muted]="false">
              {{ 'evidencePanel.detail.states.disabled.description' | t }}
            </generic-text>
            <generic-button variant="ghost" size="sm" (click)="retry.emit()">
              {{ 'evidencePanel.retry' | t }}
            </generic-button>
          </generic-callout>
        }
        @case ('error') {
          <generic-callout tone="danger" [title]="'evidencePanel.detail.states.error.title' | t">
            <generic-text [muted]="false">
              {{ 'evidencePanel.detail.states.error.description' | t }}
            </generic-text>
            <generic-button variant="ghost" size="sm" (click)="retry.emit()">
              {{ 'evidencePanel.retry' | t }}
            </generic-button>
          </generic-callout>
        }
      }

      @if (!contextual()) {
        <app-evidence-event-help [type]="item().type" helpId="evidence-detail-help" />
      }

      <generic-data-list [items]="contextItems()" [dense]="true" />

      <p class="detail__confidence">{{ drawerSubtitle() }}</p>
      @if (contextual()) {
        <p class="detail__confidence">{{ confidenceHelp() }}</p>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
      container-type: inline-size;
    }
    .detail > * {
      min-width: 0;
      max-width: 100%;
    }
    .detail__literal {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .detail {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      min-width: 0;
      padding: 1.125rem;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-card);
      background: var(--tpi-surface);
    }
    .detail__head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 0.5rem 1rem;
    }
    .detail--drawer {
      padding: 0;
      border: 0;
    }
    .detail--drawer > p,
    .detail--drawer .detail__fields {
      margin: 0;
    }
    .detail--drawer .detail__field dt,
    .detail--drawer .detail__field dd {
      font-family: var(--font-body);
      font-size: var(--fs-small);
      line-height: 1.5;
    }
    .detail--drawer .detail__field dd.detail__mono,
    .detail--drawer .detail__field dd.detail__literal {
      font-family: var(--font-mono);
    }
    /* What the record is, read before its content: the mock's context note. */
    .detail__explanation {
      max-width: 65ch;
      margin: 0;
      padding: var(--space-3) var(--space-4);
      border-radius: var(--radius-control);
      background: var(--bg-surface-alt);
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      line-height: 1.6;
    }
    .detail--drawer {
      gap: var(--space-4);
    }
    .detail__heading {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: 0.5rem;
    }
    .detail__type {
      font-family: var(--tpi-font-mono, monospace);
      font-size: 0.75rem;
      color: var(--text-secondary);
      letter-spacing: 0.02em;
      overflow-wrap: anywhere;
    }
    .detail__time {
      font-family: var(--tpi-font-mono, monospace);
      font-size: 0.75rem;
      color: var(--text-secondary);
    }
    .detail__title {
      margin: 0;
      font-size: 1.125rem;
      font-weight: 600;
      line-height: 1.35;
    }
    .detail__confidence {
      margin: 0;
      color: var(--text-secondary);
      font-size: 0.8125rem;
    }
    .detail__fields {
      display: grid;
      gap: 0.625rem;
      margin: 0 0 1rem;
      border-top: 1px solid var(--tpi-border);
    }
    .detail__field {
      display: grid;
      grid-template-columns: minmax(0, 7.5rem) minmax(0, 1fr);
      gap: 0.25rem 0.625rem;
      align-items: baseline;
      padding: 0.5625rem 0;
      border-bottom: 1px solid var(--tpi-border, #dde3ea);
    }
    .detail__field dt {
      color: var(--text-secondary);
      font-family: var(--tpi-font-mono, 'IBM Plex Mono', monospace);
      font-size: 0.75rem;
      overflow-wrap: anywhere;
    }
    .detail__field dd {
      margin: 0;
      overflow-wrap: anywhere;
      font-family: var(--tpi-font-mono, 'IBM Plex Mono', monospace);
      font-size: 0.8125rem;
      font-weight: 500;
      line-height: 1.5;
    }
    .detail__field dd.text {
      font-family: var(--tpi-font-body, system-ui, sans-serif);
      font-size: 0.9375rem;
      font-weight: 500;
      line-height: 1.4;
    }
    .detail__mono {
      font-family: var(--tpi-font-mono, 'IBM Plex Mono', monospace);
    }
    .detail__reasons {
      display: grid;
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .detail__reasons li {
      display: grid;
      gap: var(--space-1);
    }
    .detail__limit {
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .detail__counts {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
    }
    .detail__launcher {
      margin: 0;
    }
    .detail__label {
      margin: 0.75rem 0 0.25rem;
      color: var(--text-secondary);
      font-size: 0.8125rem;
    }
    .detail__files {
      margin: 0;
      padding-left: 1.25rem;
    }
    .detail__note {
      margin: 0.5rem 0 0;
      padding: 0.5rem 0.75rem;
      border: 1px solid var(--tpi-border, #dde3ea);
      border-radius: 0.5rem;
      background: var(--tpi-surface, #ffffff);
      font-size: 0.8125rem;
    }
    .detail__erased h3,
    .detail__audit h4 {
      margin: 0 0 0.5rem;
      font-size: 1.125rem;
    }
    .detail__erased p {
      margin: 0;
    }
    .detail__audit {
      margin-top: 1rem;
      padding-top: 1rem;
      border-top: 1px solid var(--tpi-border, #dde3ea);
    }
    @container (max-width: 24rem) {
      .detail__field {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceEventDetailComponent {
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);

  /** What a terminal command or its output says, without the control sequences of the shell. */
  protected readonly terminalText = cleanTerminalText;

  /** The console of the preview as the text of a terminal, one line per message. */
  protected readonly consoleText = consoleText;

  /** The expression and its result as terminal lines. */
  protected devtoolsText(detail: DevtoolsCommandEventDetail): string {
    return devtoolsCommandText(
      detail,
      this.i18n.t('evidencePanel.detail.families.preview.devtoolsNoResult'),
    );
  }

  /** The timeline item whose detail is open. */
  readonly item = input.required<TimelineItem>();

  /** The attempt of the item; without it the conversation of the turn cannot be read. */
  readonly attemptId = input<string>();

  /** The loaded timeline items: where the output chunks of a command are looked for. */
  readonly timelineItems = input<readonly TimelineItem[]>([]);

  /** Emitted with the event a link of the detail points at (the command of an output chunk). */
  readonly eventSelected = output<string>();

  /** Emitted with a command of the turn whose output the professor asked to see. */
  readonly outputRequested = output<string>();

  /** The `PTY_OUTPUT` events of the loaded page that can belong to the open command. */
  protected readonly outputCandidates = computed(() =>
    commandOutputCandidates(this.timelineItems(), this.item().eventId),
  );

  readonly inDrawer = input(false);
  readonly embedded = input(false);
  readonly contextual = computed(() => this.inDrawer() || this.embedded());

  /** The state resolved by the container from the lazy payload read. */
  readonly state = input.required<EvidenceDetailState>();

  /** The payload read, or undefined while it is loading or failed. */
  readonly payload = input<unknown>(undefined);
  /**
   * Whether the request shows the conversation of its turn: true for the row of a turn. A request listed on
   * its own (a filter of the tutor narrowed to its requests) shows only what it carries.
   */
  readonly showTurn = input(true);

  /** The columns of the table of console messages, with their translated headers. */
  protected readonly logColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`evidencePanel.detail.families.preview.logColumns.${key}`);
    return [
      { key: 'level', header: header('level') },
      { key: 'message', header: header('message') },
      { key: 'count', header: header('count'), align: 'right' },
      { key: 'origin', header: header('origin') },
    ];
  });

  /** One row per distinct message; the level is shown in words, never by color alone. */
  protected logRows(entries: readonly ConsoleLogEntryDetail[]): GenericTableRow[] {
    return entries.map((entry, index) => ({
      id: String(index),
      level: this.logLevelText(entry.level),
      message: entry.message ?? '',
      count: entry.count ?? 1,
      origin: [entry.sourcePath, entry.line === undefined ? undefined : String(entry.line)]
        .filter(Boolean)
        .join(':'),
      tone: entry.level ?? '',
    }));
  }

  /** Errors are tinted danger and warnings gold; the level column says it in words too. */
  protected readonly logRowTone = (row: GenericTableRow): 'danger' | 'gold' | null =>
    row['tone'] === 'error' ? 'danger' : row['tone'] === 'warn' ? 'gold' : null;

  private logLevelText(level: string | undefined): string {
    const known = ['log', 'info', 'warn', 'error', 'debug'];
    return level !== undefined && known.includes(level)
      ? this.i18n.t(`evidencePanel.detail.families.preview.logLevels.${level}`)
      : (level ?? '');
  }

  /** The agent turn the event belongs to, when its payload says so. */
  /**
   * The turn whose conversation this detail offers. Only the request that opened the turn offers it: every
   * other event of the turn is part of that same conversation, so offering it again on each one repeats it.
   */
  protected readonly turnId = computed(() => {
    if (!this.showTurn() || this.item().type !== 'AI_REQUEST') return undefined;
    const d = this.detail();
    // A continuation is a further step of the turn, not the question that opened it.
    if ('continuation' in d && d.continuation) return undefined;
    return 'turnId' in d && d.turnId ? d.turnId : undefined;
  });

  /** The rows of the views that list facts; null for the kinds with their own template. */
  protected readonly facts = computed(() => {
    this.i18n.lang();
    return eventFacts(this.detail(), {
      t: (key, params) => this.i18n.t(key, params),
      has: key => this.i18n.has(key),
      time: value => this.timestamp(value),
    });
  });

  /** The signals of the attempt: the ones that point at this event explain why it was flagged. */
  readonly flags = input<readonly EvidenceFlag[]>([]);

  /** Why this event was flagged, one entry per signal that points at it. */
  readonly reasons = computed(() => evidenceFlagReasonsOf(this.flags(), this.item().eventId));

  /** The permitted erasure audit, or null when absent or unreadable. */
  readonly audit = input<ErasureAuditPayload | null>(null);

  /** Emitted when the detail is closed by any of its controls. */
  readonly closed = output<void>();

  /** Emitted when the professor retries a failed or disabled read. */
  readonly retry = output<void>();

  /** The per-type view model of the payload; never throws, whatever the payload is. */
  readonly detail = computed(() => toEventDetail(this.item().type, this.payload()));
  readonly eventName = computed(() => evidenceEventText(this.i18n, this.item().type));
  readonly eventSummary = computed(() => evidenceEventSummary(this.i18n, this.item()));
  readonly eventHelp = computed(() => evidenceEventText(this.i18n, this.item().type, 'help'));
  readonly sourceText = computed(() => evidenceValueText(this.i18n, 'source', this.item().source));

  /**
   * What the record is and when it was received. These are the facts a
   * professor reads before the content, never an identifier.
   */
  readonly contextItems = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const item = this.item();
    const items: GenericDataItem[] = [
      {
        key: 'source',
        label: this.i18n.t('evidencePanel.detail.context.source'),
        value: this.sourceText(),
      },
      {
        key: 'serverTime',
        label: this.i18n.t('evidencePanel.detail.context.serverTime'),
        value: this.timestamp(item.serverTs),
      },
    ];
    if (item.clientTs) {
      items.push({
        key: 'clientTime',
        label: this.i18n.t('evidencePanel.detail.context.clientTime'),
        value: this.timestamp(item.clientTs),
      });
    }
    return items;
  });

  readonly confidenceHelp = computed(() => {
    this.i18n.lang();
    const confidence = this.item().confidence;
    if (!confidence) return this.i18n.t('evidencePanel.dashboard.notSignedHelp');
    return this.i18n.t(
      `evidencePanel.confidence.explanations.${CONFIDENCE_LABEL_KEYS[confidence]}`,
    );
  });

  /**
   * The detail heading: the fact type and its timestamp, so the section's
   * `aria-label` identifies the concrete fact, per the frozen presentation
   * contract.
   */
  readonly drawerTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.detail.drawer.title', {
      type: this.eventName(),
      timestamp: this.timestamp(this.item().serverTs),
    });
  });

  /**
   * One backend instant, formatted for display with the active language locale.
   * @param value ISO-8601 instant, or null/blank when the wire carried none
   * @returns the formatted instant, or `?`
   */
  timestamp(value: string | null | undefined): string {
    return formatEvidenceTimestamp(value, this.regionalFormat);
  }

  /** The detail subtitle: how well the fact is proven. */
  readonly drawerSubtitle = computed(() => {
    this.i18n.lang();
    const confidence = this.item().confidence;
    return this.i18n.t('evidencePanel.detail.drawer.subtitle', {
      confidence: this.i18n.t(
        confidence
          ? `evidencePanel.confidence.labels.${CONFIDENCE_LABEL_KEYS[confidence]}`
          : 'evidencePanel.dashboard.notSigned',
      ),
    });
  });

  /**
   * The label of a payload field: the translated label of a known key, or the
   * raw payload key (a data name, never a wire code) so an unknown field is
   * readable instead of five identical placeholders.
   * @param key the payload key
   * @returns the label to show
   */
  fieldLabel(key: string): string {
    this.i18n.lang();
    const suffix = FIELD_LABEL_KEYS[key];
    return suffix ? evidenceText(this.i18n, `evidencePanel.detail.${suffix}`) : key;
  }

  /**
   * Whether the agent applied a pasted block to the document.
   * @param value the recorded flag
   * @returns the localized yes / no
   */
  appliedLabel(value: boolean): string {
    this.i18n.lang();
    return this.i18n.t(
      value ? 'evidencePanel.detail.values.yes' : 'evidencePanel.detail.values.no',
    );
  }

  /**
   * The label of an enum value: the translated label of a known code, or the
   * raw code verbatim.
   * @param group the value family (`op`, `runKind`, ...)
   * @param code the raw code
   * @returns the value text to show
   */
  valueLabel(group: string, code: string): string {
    this.i18n.lang();
    const suffix = VALUE_LABEL_KEYS[group]?.[code];
    return suffix
      ? evidenceText(this.i18n, `evidencePanel.detail.values.${group}.${suffix}`)
      : evidenceText(this.i18n, 'evidencePanel.catalog.unknown.name');
  }

  /**
   * Whose key answered an AI request, in words; `null` when the payload has no scope or an unknown one.
   * @param scope the recorded scope (STUDENT, COURSE or SYSTEM)
   * @returns the text to show, or `null` to show nothing
   */
  credentialLabel(scope: string | undefined): string | null {
    return scope ? evidenceCredentialScopeText(this.i18n, scope) : null;
  }

  /**
   * One skipped student key in words (provider and reason); never the key nor its mask.
   * @param skipped the skipped key as recorded
   * @returns the sentence to show
   */
  skippedKeyLabel(skipped: EvidenceSkippedKey): string {
    return evidenceSkippedKeyText(this.i18n, skipped);
  }

  /**
   * The intent classifier mark, only when the classifier did not go well.
   * @param status the recorded classifier status
   * @returns the text to show, or `null` to show nothing
   */
  classifierLabel(status: string | undefined): string | null {
    return status ? evidenceClassifierStatusText(this.i18n, status) : null;
  }

  /**
   * Why a step was cut, in words; an unknown reason renders as the backend sent it.
   * @param reason the recorded block reason
   * @returns the text to show
   */
  blockReasonLabel(reason: string): string {
    return evidencePreviewDetailText(this.i18n, reason);
  }

  /**
   * The assistance level of a cut step in words.
   * @param assistance the recorded level
   * @returns the text to show
   */
  assistanceLabel(assistance: string): string {
    return evidenceAssistanceText(this.i18n, assistance);
  }

  /**
   * The AI policy of a request in words, or as the backend sent it when it is not one of the four.
   * @param code the policy code
   * @returns the text to show
   */
  policyLabel(code: string): string {
    this.i18n.lang();
    return (AI_POLICIES as readonly string[]).includes(code)
      ? this.i18n.t(`evidencePanel.aiUsage.policy.${code}`)
      : code;
  }

  /** The attempt mode in words, or as the backend sent it when it is neither practice nor assessment. */
  attemptModeLabel(code: string): string {
    this.i18n.lang();
    return code === 'PRACTICE' || code === 'ASSESSMENT'
      ? this.i18n.t(`evidencePanel.aiUsage.mode.${code}`)
      : code;
  }

  /**
   * Who ran a terminal command, as the short badge: Student or Agent, or the code as the backend sent it.
   * @param code the launcher code
   * @returns the badge text
   */
  launcherBadge(code: string): string {
    this.i18n.lang();
    return code === 'STUDENT' || code === 'AGENT'
      ? this.i18n.t(`evidencePanel.detail.families.terminalCommand.launchedByBadge.${code}`)
      : code;
  }

  /**
   * Who launched a run, in words, or as the backend sent it when it is neither of the two.
   * @param code the launcher code
   * @returns the text to show
   */
  launcherLabel(code: string): string {
    this.i18n.lang();
    return code === 'STUDENT' || code === 'AGENT'
      ? this.i18n.t(`evidencePanel.detail.values.launcher.${code}`)
      : code;
  }

  /**
   * The label of an erasure reason: the translated label of a known reason, or
   * the raw code verbatim.
   * @param code the raw reason code
   * @returns the reason text to show
   */
  erasureReasonLabel(code: string): string {
    this.i18n.lang();
    const suffix = ERASURE_REASON_LABEL_KEYS[code];
    return suffix
      ? evidenceText(this.i18n, `evidencePanel.detail.erased.reasonLabels.${suffix}`)
      : evidenceText(this.i18n, 'evidencePanel.catalog.unknown.name');
  }

  /**
   * The added / removed line counts, with a missing count shown as `?` instead
   * of a fabricated zero.
   * @param added lines added
   * @param removed lines removed
   * @returns the localized counts
   */
  lineCounts(added: number | undefined, removed: number | undefined): string {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.detail.values.linesChanged', {
      added: added ?? '?',
      removed: removed ?? '?',
    });
  }

  /**
   * A duration in milliseconds with its unit.
   * @param value the duration in ms
   * @returns the localized duration
   */
  durationLabel(value: number): string {
    this.i18n.lang();
    return this.i18n.t('evidencePanel.detail.values.milliseconds', { value });
  }
}
