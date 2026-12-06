import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericSpinner,
  type GenericMarkupHeadingLevel,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { stripInlineCitations } from '../../../../shared/agent/agent.models';
import { AgentSourcesComponent } from '../../../../shared/ui/agent-sources/agent-sources.component';
import {
  AGENT_NOTE_STATUSES,
  AgentNote,
  AgentNoteStatus,
} from '../../data-access/community.models';
import { CommunityMarkdownComponent } from '../community-markdown/community-markdown.component';

/**
 * A note of the course @agente in a forum thread: its answer with its sources, a "writing"
 * line while it is being prepared, or why it did not answer. It is not an answer of the
 * thread, so it has no votes and cannot be accepted.
 */
@Component({
  selector: 'app-agent-note',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericSpinner,
    TPipe,
    AgentSourcesComponent,
    CommunityMarkdownComponent,
  ],
  templateUrl: './agent-note.component.html',
  styleUrl: './agent-note.component.css',
})
export class AgentNoteComponent {
  private readonly injector = inject(Injector);

  readonly note = input.required<AgentNote>();

  /** The page stopped waiting for the agent: a note still pending says it is taking longer. */
  readonly timedOut = input(false);

  /** Level of a Markdown `#` in the answer: one below the heading the note sits under. */
  readonly topHeadingLevel = input<GenericMarkupHeadingLevel>(2);

  /** The person asked to keep waiting for a note that is taking longer. */
  readonly retry = output();

  /** Status of the note; one this screen does not know is shown as a failure. */
  readonly status = computed<AgentNoteStatus>(
    () => AGENT_NOTE_STATUSES.find(status => status === this.note().status) ?? 'FAILED',
  );

  /** The answer without its inline `(ver archivo.pdf)`: the sources are listed below it. */
  readonly text = computed(() => {
    const { contentMarkdown, citations } = this.note();
    const content = contentMarkdown ?? '';
    return (citations?.length ?? 0) > 0 ? stripInlineCitations(content, citations) : content;
  });

  /** The note has text to show: an answer or the abstention of the agent. */
  readonly hasText = computed(() => this.status() === 'READY' && this.text().trim().length > 0);

  /** i18n key of the line shown instead of a text. */
  readonly statusKey = computed(() => `community.agentNote.status.${this.status()}`);

  private readonly waitingLine = viewChild<ElementRef<HTMLElement>>('waitingLine');

  /**
   * Asks the page to wait again. The button goes away with the timeout, so the focus moves to the
   * "writing" line that replaces it instead of falling back to the page.
   */
  keepWaiting(): void {
    this.retry.emit();
    afterNextRender(() => this.waitingLine()?.nativeElement.focus(), { injector: this.injector });
  }
}
