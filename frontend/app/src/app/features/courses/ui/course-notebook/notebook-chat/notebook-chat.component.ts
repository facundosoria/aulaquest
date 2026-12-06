import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  viewChild,
  Injector,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { AutoGrowTextareaDirective } from '../../../../../core/ui/auto-grow-textarea/auto-grow-textarea.directive';
import { AppTimePipe } from '../../../../../core/format';
import { AgentSourcesComponent } from '../../../../../shared/ui/agent-sources/agent-sources.component';
import { AGENT_CHAT_MAX_LENGTH, AgentChatMessage } from '../../../data-access/agent-chat.models';
import { NotebookLane } from '../../../data-access/notebook.models';
import { NotebookCounter, NotebookKeyNotice } from '../../../data-access/notebook-usage';
import { NotebookFailure, NotebookFailureDetail } from '../notebook.state';

/** Reasons a student's key fails that have a sentence of their own (424, 4.107.0). */
const KEY_FAILURE_SENTENCES = ['invalid_key', 'rate_limited', 'quota_exhausted'];

/** Reasons a student's key fails that have their own words in the general sentence. */
const KEY_FAILURE_REASONS = ['invalid_key', 'rate_limited', 'timeout', 'quota_exhausted'];

/**
 * No conversation chosen yet. Every conversation is a real one (4.109.0) and the student always
 * has one: the page opens the most recent as soon as the list arrives.
 */
export const NO_CONVERSATION = '';

/** The command of the composer that opens "Crear PDF" (SDD 22, §5.3): it never reaches the server. */
export const PDF_COMMAND = '/pdf';

/** Whether the draft is the `/pdf` command, as typed (spaces and case aside). */
export function isPdfCommand(draft: string): boolean {
  return draft.trim().toLowerCase() === PDF_COMMAND;
}

/**
 * The chat of the notebook: the conversation on screen with its history and actions, the
 * questions left, the log with its citations and the composer. Presentational: the page owns the state and does the asking.
 */
@Component({
  selector: 'app-notebook-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    AgentSourcesComponent,
    AppTimePipe,
    AutoGrowTextareaDirective,
    GenericButton,
    GenericButtonStyle,
    GenericBadge,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericSpinner,
    GenericTextarea,
    RouterLink,
    TPipe,
  ],
  templateUrl: './notebook-chat.component.html',
  styleUrl: './notebook-chat.component.css',
})
export class NotebookChatComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);

  readonly courseName = input('');
  readonly messages = input.required<readonly AgentChatMessage[]>();
  readonly pendingText = input<string | null>(null);
  readonly sending = input(false);
  /** The question waits the seconds it can be undone in: it was not sent yet. */
  readonly queued = input(false);
  readonly failure = input<NotebookFailure | null>(null);
  readonly failureDetail = input<string | null>(null);
  /** Translation key of the neutral message of a `policy` failure. */
  readonly policyMessageKey = input<string | null>(null);
  readonly canRetry = input(false);
  readonly canSend = input(false);
  /** What the header counts: interactions left, an own key with no limit, or nothing. */
  readonly counter = input<NotebookCounter>({ kind: 'none' });
  /** Whose limit counts now: the course interactions, or the daily cap of the own key. */
  readonly lane = input<NotebookLane>('COURSE');
  /** "Configuración" is open: its button says so (`aria-expanded`). */
  readonly settingsOpen = input(false);
  /** When the interactions start over, already written ("mañana 00:00"). */
  readonly resetsLabel = input('');
  /** Credits left as the backend wrote them; `null` hides the chip. */
  readonly credits = input<string | null>(null);
  readonly keyNotice = input<NotebookKeyNotice | null>(null);
  /** Providers whose key serves the course, already joined. */
  readonly courseProviders = input('');
  /** The student's own keys, in their profile. */
  readonly keysLink = input('');
  /** The student can choose the course key: a failing own key offers "Usar la key del curso". */
  readonly canUseCourseKey = input(false);
  /** What the last failed question carried (when it starts over, which key failed and why). */
  readonly failureInfo = input<NotebookFailureDetail | null>(null);
  /** Until when nothing can be sent, already written; empty when nothing blocks. */
  readonly blockedLabel = input('');
  readonly selectedCount = input(0);
  readonly outOfQuestions = input(false);
  readonly noSourceSelected = input(false);
  readonly tooManySources = input(false);
  readonly maxOwnSources = input(10);
  readonly creditsLink = input<readonly string[]>([]);
  /** Id of the conversation on screen; `''` while none is chosen yet. */
  readonly conversationId = input(NO_CONVERSATION);
  /** Title of the conversation on screen; empty while it loads. */
  readonly conversationTitle = input('');
  /** Conversations of the student, as the history button counts them. */
  readonly historyCount = input(0);
  readonly historyOpen = input(false);
  readonly conversationBusy = input(false);
  readonly conversationFailed = input(false);
  /** Ids of the summaries saved as notes in this visit, so their button says so. */
  readonly savedSummaries = input<ReadonlySet<string>>(new Set());
  readonly draft = model('');

  readonly send = output<void>();
  readonly retry = output<void>();
  /** Takes back the question still waiting to be sent. */
  readonly undo = output<void>();
  readonly openHistory = output<void>();
  readonly newConversation = output<void>();
  readonly renameConversation = output<void>();
  readonly deleteConversation = output<void>();
  /** Cancels the question already sent and still being answered. */
  readonly cancelQuestion = output<void>();
  /** Deletes the messages of the conversation on screen. */
  readonly clearChat = output<void>();
  /** Saves a summary of the agent as an own note. */
  readonly saveSummary = output<AgentChatMessage>();
  /** Opens "Configuración": the assistant of the conversation on screen and the key. */
  readonly openSettings = output<void>();
  /** Opens "Configuración" on the key, to choose the course key; nothing changes on its own. */
  readonly useCourseKey = output<void>();
  /** The student typed `/pdf`: the page opens "Crear PDF" on the latest summary, at no cost. */
  readonly pdfCommand = output<void>();

  protected readonly maxLength = AGENT_CHAT_MAX_LENGTH;
  /** The counter only shows once the question nears the limit: until then it is noise. */
  protected readonly nearLimit = computed(() => this.draft().length >= this.maxLength * 0.8);
  private readonly log = viewChild<ElementRef<HTMLElement>>('log');

  /** The draft is `/pdf`: sending it opens the modal instead of asking. */
  protected readonly pdfCommandTyped = computed(() => isPdfCommand(this.draft()));
  /** The draft starts a command: the composer suggests `/pdf`. */
  protected readonly suggestPdf = computed(() => {
    const draft = this.draft().trim().toLowerCase();
    return draft.startsWith('/') && PDF_COMMAND.startsWith(draft);
  });

  /** While the list loads, or if it failed, the heading keeps a neutral name. */
  protected readonly heading = computed(
    () => this.conversationTitle() || this.i18n.t('courses.notebook.chat.region'),
  );

  /** Any conversation can be deleted: deleting the last one leaves a new empty one. */
  protected readonly canDelete = computed(() => this.conversationId() !== NO_CONVERSATION);

  protected readonly composerDisabled = computed(
    () =>
      this.sending() ||
      this.outOfQuestions() ||
      this.noSourceSelected() ||
      this.tooManySources() ||
      this.blockedLabel() !== '',
  );

  /**
   * The sentence of a 429: the course interactions, or the daily cap of the own key. The lane of
   * the error wins over the one on screen, which may be older.
   */
  protected readonly limitKey = computed(() =>
    (this.failureInfo()?.lane ?? this.lane()) === 'STUDENT_KEY'
      ? 'courses.notebook.chat.dailyCapLimit'
      : 'courses.notebook.chat.interactionLimit',
  );

  /** "Tu key de OpenAI fue rechazada…": one sentence per reason, or the general one. */
  protected readonly keyFailureText = computed(() => {
    const info = this.failureInfo();
    const provider = info?.provider ?? this.i18n.t('courses.notebook.key.someProvider');
    if (info?.reason && KEY_FAILURE_SENTENCES.includes(info.reason)) {
      return this.i18n.t(`courses.notebook.chat.keyFailedReason.${info.reason}`, { provider });
    }
    const reason =
      info?.reason && KEY_FAILURE_REASONS.includes(info.reason) ? info.reason : 'other';
    return this.i18n.t('courses.notebook.chat.keyFailed', {
      provider,
      reason: this.i18n.t(`courses.notebook.key.reason.${reason}`),
    });
  });

  constructor() {
    // The newest message is always in view: a long answer or a new turn scrolls the log down.
    effect(() => {
      this.messages();
      this.sending();
      afterNextRender(
        () => {
          const element = this.log()?.nativeElement;
          if (element) element.scrollTop = element.scrollHeight;
        },
        { injector: this.injector },
      );
    });
  }

  protected onKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    this.submit();
  }

  /** Sends the question, or runs `/pdf`, which needs no interactions nor a source ticked. */
  protected submit(): void {
    if (this.pdfCommandTyped()) {
      this.runPdfCommand();
      return;
    }
    // A partial `/p` is neither the command nor a question worth an interaction.
    if (this.suggestPdf()) return;
    if (this.canSend()) this.send.emit();
  }

  /** The hint button, or the exact `/pdf`: a partial `/p` typed and sent does not run it. */
  protected runPdfCommand(): void {
    if (this.sending()) return;
    this.draft.set('');
    this.pdfCommand.emit();
  }
}
