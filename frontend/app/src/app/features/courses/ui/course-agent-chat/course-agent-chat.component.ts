import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { valueOr } from '../../../../core/http/safe-resource';
import { errorCode, errorDetail, errorStatus } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { stripInlineCitations } from '../../../../shared/agent/agent.models';
import { AgentSourcesComponent } from '../../../../shared/ui/agent-sources/agent-sources.component';
import { ASSISTANT_HELP_OFFER } from '../../../../core/ui/assistant-chat/assistant-chat-help';
import { AssistantChatBodyComponent } from '../../../../core/ui/assistant-chat/assistant-chat-body.component';
import {
  AGENT_CHAT_MAX_LENGTH,
  AGENT_CHAT_MAX_SOURCES,
  AgentChatMessage,
} from '../../data-access/agent-chat.models';
import { AgentChatService } from '../../data-access/agent-chat.service';
import {
  HIDE_TARGET_OFFSET,
  HIDE_TARGET_SIZE,
} from '../../../../core/ui/assistant-chat/bubble/agent-chat-bubble';
import { BubblePlacement } from '../../../../core/ui/assistant-chat/bubble/bubble-placement';
import {
  SOURCES_WAIT_MS,
  groupSourcesByUnit,
  loadUnselectedSources,
  saveUnselectedSources,
} from './agent-chat-sources';
import { messageInstant } from './agent-chat-time';
import { AgentChatBubbleService } from './agent-chat-bubble.service';
import { AgentChatState, agentChatFailure, policyMessageKey } from './course-agent-chat.state';

let nextId = 0;

/**
 * Private chat of the student with the course agent: a launcher at the bottom right and a
 * non-modal panel, so the student keeps reading the material next to it. It only shows when the
 * server says the chat is available; any other answer leaves the page as it was.
 */
@Component({
  selector: 'app-course-agent-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown.escape)': 'close()', '(window:resize)': 'onResize()' },
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericSegmented,
    GenericTextarea,
    GenericTooltip,
    TPipe,
    AgentSourcesComponent,
    AssistantChatBodyComponent,
  ],
  templateUrl: './course-agent-chat.component.html',
  styleUrl: './course-agent-chat.component.css',
})
export class CourseAgentChatComponent {
  readonly cohortId = input.required<string>();

  private readonly service = inject(AgentChatService);
  private readonly bubble = inject(AgentChatBubbleService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly regional = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly helpBody = viewChild(AssistantChatBodyComponent);

  /** The help bot as a second destination of this panel; absent where the app offers none. */
  protected readonly help = inject(ASSISTANT_HELP_OFFER, { optional: true });
  /** What the person picked in the selector; only meaningful while the help is offered. */
  private readonly picked = signal<'agent' | 'help'>('agent');
  protected readonly hasHelp = computed(() => this.help?.visible() === true);
  protected readonly onHelp = computed(() => this.hasHelp() && this.picked() === 'help');
  protected readonly destinations = computed<GenericSegmentedOption[]>(() => [
    { value: 'agent', label: this.i18n.t('assistantChat.agentLabel') },
    { value: 'help', label: this.help?.target().label ?? '' },
  ]);

  readonly maxLength = AGENT_CHAT_MAX_LENGTH;
  /** Where the bubble is and how it moves: shared with the help bubble, so they cannot drift. */
  private readonly placement = new BubblePlacement({
    prefix: 'agent-chat',
    query: <T extends Element>(selector: string): T | null => this.query<T>(selector),
    afterRender: (fn: () => void): void => this.afterRender(fn),
    isOpen: (): boolean => this.state.open(),
    closePanel: (): void => this.state.open.set(false),
    dropped: (): void => {
      if (!this.state.open()) return;
      this.scrollToEnd();
      this.focusComposerOrLog();
    },
    hide: (): void => this.bubble.hide(),
  });
  readonly maxSources = AGENT_CHAT_MAX_SOURCES;
  /** Sizes of the bubble and its hide target: the stylesheet takes them from here, so they agree. */
  protected readonly bubbleSize = this.placement.bubbleSize;
  protected readonly targetSize = computed(() => HIDE_TARGET_SIZE * this.placement.scale());
  protected readonly targetOffset = computed(() => HIDE_TARGET_OFFSET * this.placement.scale());
  readonly panelId = `agent-chat-panel-${++nextId}`;
  readonly titleId = `${this.panelId}-title`;
  readonly sourcesId = `${this.panelId}-sources`;

  readonly state = new AgentChatState();
  // error-toast-exempt: the widget just does not show when its chat cannot be read.
  readonly chat = this.service.chat(() => this.cohortId());
  // error-toast-exempt: without its sources the chat answers with all the material, as before.
  readonly sourcesRef = this.service.sources(() => this.cohortId());
  /** The list of sources to tick, folded under its button so the history keeps the room. */
  readonly sourcesOpen = signal(false);
  /** The remembered choice of this course was already read: a reload keeps the one in memory. */
  private sourcesSeeded = false;
  /** The choice stored for this course, read once: the list and its failure both ask for it. */
  private storedChoice: readonly string[] | undefined;
  readonly sourceGroups = computed(() => groupSourcesByUnit(this.state.sources()));
  /** The server answered 403: this person is not an active student of the course. */
  private readonly forbidden = signal(false);
  /** The question on its way; a change of course drops it, so its answer never lands in another. */
  private inFlight: Subscription | undefined;

  readonly bubbleBottom = this.placement.bubbleBottom;
  readonly bubbleEdge = this.placement.bubbleEdge;
  readonly panelSide = this.placement.panelSide;
  /** The pointer gesture on the bubble: drag, drop on an edge, hide target, tooltip and click guard. */
  readonly drag = this.placement.drag;
  /** The focus requests at construction: older ones were made before this widget existed. */
  private seenLauncherFocus = this.bubble.launcherFocus();

  /** The course has an agent this student can use, whether or not they hid its bubble. */
  private readonly available = computed(
    // `value()` throws while the history failed (a 403 or a 5xx): read it without throwing.
    () => !this.forbidden() && valueOr(this.chat, undefined)?.available === true,
  );
  readonly visible = computed(() => this.available() && !this.bubble.hidden());
  readonly creditsLink = computed(() => ['/courses', this.cohortId(), 'my-ai-credits']);

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.placement.destroy();
      this.bubble.available.set(false);
    });
    effect(() => this.bubble.available.set(this.available()));
    // The student brought the bubble back by keyboard: the focus goes to it, not to <body>.
    effect(() => {
      const requests = this.bubble.launcherFocus();
      if (requests === this.seenLauncherFocus) return;
      this.seenLauncherFocus = requests;
      untracked(() =>
        this.afterRender(() => this.query<HTMLElement>('.agent-chat-launcher')?.focus()),
      );
    });
    effect(() => {
      this.cohortId();
      untracked(() => {
        this.inFlight?.unsubscribe();
        this.state.reset();
        // The next list of this course reads its remembered choice again: reset emptied it.
        this.sourcesSeeded = false;
        this.storedChoice = undefined;
        this.forbidden.set(false);
        this.sourcesOpen.set(false);
      });
    });
    effect(() => {
      const chat = valueOr(this.chat, undefined);
      if (chat) untracked(() => this.state.load(chat));
    });
    effect(() => {
      // `value()` throws while the resource is in error (e.g. 404 before the backend ships it).
      const sources = valueOr(this.sourcesRef, undefined);
      if (!sources) return;
      untracked(() => {
        const cohortId = this.cohortId();
        this.state.loadSources(
          // A body without `items` is no list at all, not a reason to break the effect.
          sources.items ?? [],
          this.sourcesSeeded ? undefined : this.storedUnselected(),
        );
        this.sourcesSeeded = true;
        // The pruned choice goes back, so a source that is gone does not stay stored.
        saveUnselectedSources(cohortId, this.state.unselected());
      });
    });
    effect(() => {
      const ref = this.sourcesRef;
      const status = ref.status();
      const failed = status === 'error' && this.sourcesFailed(ref.error());
      const loading = status === 'loading' && !ref.hasValue();
      untracked(() =>
        this.state.sourcesStatus.set(failed ? 'unavailable' : loading ? 'loading' : 'ready'),
      );
    });
    // A list that never comes must not hold the chat back for good.
    effect(onCleanup => {
      if (this.state.sourcesStatus() !== 'loading') return;
      const timer = setTimeout(() => this.state.sourcesStatus.set('unavailable'), SOURCES_WAIT_MS);
      onCleanup(() => clearTimeout(timer));
    });
  }

  /**
   * Messages as they are shown: agent answers without the inline source references their sources
   * already show. Cleaned once per change of the history, not on every render.
   */
  readonly shownMessages = computed<readonly AgentChatMessage[]>(() =>
    this.state
      .messages()
      .map(message =>
        message.role === 'agent'
          ? { ...message, text: stripInlineCitations(message.text, message.citations) }
          : message,
      ),
  );

  /**
   * The hour of a message as the rest of the platform writes it: the zone (SYS-02) and the time
   * format (SYS-03) the admin set, not the browser's. Empty when the date cannot be read.
   */
  protected clock(createdAt: string): string {
    const instant = messageInstant(createdAt);
    return instant ? this.regional.time(instant) : '';
  }

  /** Switches between the course agent and the help bot, and leaves the cursor in the composer. */
  pick(value: string): void {
    this.picked.set(value === 'help' ? 'help' : 'agent');
    this.afterRender(() => {
      if (this.onHelp()) this.helpBody()?.focusComposer();
      else this.focusComposerOrLog();
    });
  }

  toggle(event?: MouseEvent): void {
    if (this.drag.consumeClick(event)) return;
    if (this.state.open()) this.close(event);
    else this.openPanel();
  }

  openPanel(): void {
    this.placement.updatePanelSide();
    this.state.open.set(true);
    afterNextRender(
      () => {
        this.scrollToEnd();
        this.focusComposerOrLog();
      },
      { injector: this.injector },
    );
  }

  /**
   * Closes the panel. By keyboard the focus goes back to the launcher; after a pointer click it
   * does not: the launcher's tooltip also opens on focus, so it would pop up on its own.
   */
  close(event?: MouseEvent): void {
    if (!this.state.open()) return;
    this.state.open.set(false);
    if (event && event.detail > 0) {
      this.query<HTMLElement>('.agent-chat-launcher')?.blur();
      return;
    }
    afterNextRender(() => this.query<HTMLElement>('.agent-chat-launcher')?.focus(), {
      injector: this.injector,
    });
  }

  onBubblePointerDown(event: PointerEvent): void {
    this.placement.pointerDown(event);
  }

  onBubbleKeydown(event: KeyboardEvent): void {
    this.placement.keydown(event);
  }

  /** Hides the bubble from the panel's header, the way for those who cannot drag it to the target. */
  hideBubble(): void {
    this.state.open.set(false);
    this.bubble.hide();
    // The launcher is gone: the way back that the course page offers takes the focus.
    this.bubble.requestRestoreFocus();
  }

  onResize(): void {
    this.placement.resize();
  }

  /**
   * Whether a failed list must be told. A 404 means the endpoint is not there yet: all the material
   * is the expected case. A 409 means the agent does not answer in the course: the chat tells that
   * itself, so "it answers from all the material" would be wrong. A 401/403 has its own handling,
   * unless the student had unticked sources: asking with all of them without a word would skip it.
   */
  private sourcesFailed(error: unknown): boolean {
    const status = httpStatusOf(error);
    if (status === 404 || status === 409) return false;
    if (errorCode(error) === 'LLM_AGENT_CHAT_UNAVAILABLE') return false;
    if (status === 401 || status === 403) {
      return this.storedUnselected().length > 0;
    }
    return true;
  }

  /** The sources the student had unticked in this course, read from storage once per course. */
  private storedUnselected(): readonly string[] {
    this.storedChoice ??= loadUnselectedSources(this.cohortId());
    return this.storedChoice;
  }

  /** Ticks or unticks a source, and remembers it for this course. */
  setSource(id: string, selected: boolean): void {
    this.state.setSource(id, selected);
    saveUnselectedSources(this.cohortId(), this.state.unselected());
  }

  /** Ticks every source, or none. */
  setAllSources(selected: boolean): void {
    this.state.setAllSources(selected);
    saveUnselectedSources(this.cohortId(), this.state.unselected());
  }

  /** Enter sends; Shift+Enter (or an IME composition) keeps writing. */
  onComposerKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    this.send();
  }

  /** Sends the draft, or retries the pending question with its key. */
  send(): void {
    const pending = this.state.begin();
    if (!pending) return;
    this.afterRender(() => this.scrollToEnd());
    this.inFlight = this.service
      .ask(this.cohortId(), pending.text, pending.key, pending.documentIds)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: turn => {
          this.state.succeed(turn);
          this.afterRender(() => {
            this.scrollToEnd();
            this.returnFocusToComposer();
          });
        },
        error: (error: unknown) => {
          const failure = agentChatFailure(error);
          this.state.fail(failure, errorDetail(error), policyMessageKey(error));
          if (failure === 'forbidden') this.forbidden.set(true);
          // A chosen source is no longer available: the list comes again, open to pick another.
          if (failure === 'noSources') {
            this.sourcesRef.reload();
            this.sourcesOpen.set(true);
          }
          this.afterRender(() => this.returnFocusToComposer());
          // A 409 may mean the turn was being saved: the history then brings it back.
          if (failure === 'unavailable' || (failure === 'failed' && errorStatus(error) === 409)) {
            this.chat.reload();
          }
        },
      });
  }

  /** Retries the failed question; the retry button goes away, so the focus moves to the history. */
  retry(): void {
    this.send();
    this.afterRender(() => this.query<HTMLElement>('.agent-chat-log')?.focus());
  }

  /** The composer when it takes a question; the history when it is disabled (no questions left). */
  private focusComposerOrLog(): void {
    const composer = this.query<HTMLTextAreaElement>('textarea');
    if (composer && !composer.disabled) composer.focus();
    else this.query<HTMLElement>('.agent-chat-log')?.focus();
  }

  /**
   * The composer is disabled while a question is on its way, and that drops its focus on <body>.
   * Once it is enabled again the student can keep writing, unless they moved on to something else.
   */
  private returnFocusToComposer(retries = 1): void {
    const active = this.host.nativeElement.ownerDocument.activeElement;
    if (!this.state.open() || (active && active !== active.ownerDocument.body)) return;
    const composer = this.query<HTMLTextAreaElement>('textarea');
    if (composer && !composer.disabled) composer.focus();
    // The kit may enable the field one render after this component: look once more.
    else if (composer && !this.state.outOfQuestions() && retries > 0) {
      this.afterRender(() => this.returnFocusToComposer(retries - 1));
    }
  }

  private afterRender(fn: () => void): void {
    afterNextRender(fn, { injector: this.injector });
  }

  private scrollToEnd(): void {
    const log = this.query<HTMLElement>('.agent-chat-log');
    if (log) log.scrollTop = log.scrollHeight;
  }

  private query<T extends Element>(selector: string): T | null {
    return this.host.nativeElement.querySelector<T>(selector);
  }
}
