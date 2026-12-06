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
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericIcon, GenericProgress, GenericTooltip } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ACCOUNTING_HELP_TOPICS } from '../../../accounting/help-topics';
import { AgentChatBubbleService } from '../course-agent-chat/agent-chat-bubble.service';
import { PracticalEnvironmentButtonComponent } from '../practical-environment-button/practical-environment-button.component';
import {
  StudentCourseStats,
  freeLivesOf,
  hasXpMetrics,
  xpPercent,
} from '../../data-access/student-courses.models';

/** How long the button that brings the agent back stays marked once the bubble is stored. */
export const AGENT_HIGHLIGHT_MS = 1100;

/**
 * The student's panel of the course header: lives, coins and level/XP when the economy answered,
 * and always the links to the course backpack and to the student's badges of the course. A course
 * with a Git organization also offers the download of the practical environment (the IDE).
 */
@Component({
  selector: 'app-cohort-student-panel',
  standalone: true,
  imports: [
    RouterLink,
    GenericButtonStyle,
    GenericIcon,
    GenericProgress,
    GenericTooltip,
    HelpHintComponent,
    PracticalEnvironmentButtonComponent,
    TPipe,
  ],
  templateUrl: './cohort-student-panel.component.html',
  styleUrl: './cohort-student-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CohortStudentPanelComponent {
  /** `null` while the course economy has not answered. */
  readonly stats = input<StudentCourseStats | null>(null);
  /** Course the backpack and badges links open. */
  readonly courseId = input.required<string>();
  /** The course has a Git organization, so its practical challenges run the desktop app. */
  readonly hasGitOrganization = input(false);

  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly agentBubble = inject(AgentChatBubbleService);

  /** The student hid the agent bubble: this panel offers the way back. */
  protected readonly agentHidden = this.agentBubble.hidden;
  /** Only a course with an agent for this student has a bubble to bring back. */
  protected readonly agentAvailable = this.agentBubble.available;

  /** The bubble has just been stored: the button that brings it back is marked for a moment. */
  protected readonly agentHighlighted = signal(false);
  /** The flash lasts this long: the stylesheet takes it from here, so both agree. */
  protected readonly highlightMs = AGENT_HIGHLIGHT_MS;
  private readonly injector = inject(Injector);
  private readonly restoreButton = viewChild<ElementRef<HTMLButtonElement>>('restore');
  private highlightTimer: ReturnType<typeof setTimeout> | undefined;
  private wasHidden = this.agentBubble.hidden();
  /** The request count at construction: older requests belong to a panel that is already gone. */
  private seenFocusRequests = this.agentBubble.restoreFocus();

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.highlightTimer));
    // The student hid the bubble from inside the chat: the focus comes to this button, not to <body>.
    effect(() => {
      const requests = this.agentBubble.restoreFocus();
      if (requests === this.seenFocusRequests) return;
      this.seenFocusRequests = requests;
      untracked(() =>
        afterNextRender(() => this.restoreButton()?.nativeElement.focus(), {
          injector: this.injector,
        }),
      );
    });
    effect(() => {
      const hidden = this.agentHidden();
      untracked(() => {
        // Only the moment it gets hidden: a page that opens with the bubble already hidden is not news.
        if (hidden && !this.wasHidden) this.highlightAgent();
        if (!hidden) this.agentHighlighted.set(false);
        this.wasHidden = hidden;
      });
    });
  }

  private highlightAgent(): void {
    clearTimeout(this.highlightTimer);
    this.agentHighlighted.set(true);
    this.highlightTimer = setTimeout(() => this.agentHighlighted.set(false), AGENT_HIGHLIGHT_MS);
  }

  /**
   * Brings the bubble back. By keyboard (a click with no pointer has detail 0) the focus goes with
   * it, as this button disappears; after a pointer click it does not, or its tooltip would pop up.
   */
  protected showAgent(event: MouseEvent): void {
    this.agentBubble.show();
    if (event.detail === 0) this.agentBubble.requestLauncherFocus();
  }

  protected readonly formattedCoins = computed(() =>
    this.regionalFormat.number(this.stats()?.coins ?? 0),
  );

  protected readonly hasXpMetrics = computed(() => {
    const stats = this.stats();
    return stats !== null && hasXpMetrics(stats);
  });

  protected readonly xpPercent = computed(() => {
    const stats = this.stats();
    return stats ? xpPercent(stats) : 0;
  });

  /** Lives the student can still put in play (see {@link freeLivesOf}). */
  protected readonly freeLives = computed(() => {
    const stats = this.stats();
    return stats ? freeLivesOf(stats) : 0;
  });

  /**
   * The help of the lives, the same as in Economía. The tooltip of the item is reached only with a
   * pointer, so the reason a life is reserved also sits behind a button keyboard and touch reach.
   */
  protected readonly livesHelp = ACCOUNTING_HELP_TOPICS.lives;
}
