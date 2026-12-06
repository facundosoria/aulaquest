import { Injectable, computed, signal } from '@angular/core';

import { chatTargetFromUrl, isGroupInvitationsUrl } from './chat-notification-target';
import { ChatPanelTab, ChatPanelTarget, ChatPanelView } from './chat-panel.models';

/**
 * State of the floating chat panel: whether it is open, which course is selected,
 * the active tab and the conversation it is showing. Signals only, no HTTP.
 *
 * Closing the panel keeps the course, the tab and the target so the panel reopens
 * where the user left it; only `reset()` restores every default.
 */
@Injectable({ providedIn: 'root' })
export class ChatPanelStateService {
  private readonly isOpenState = signal(false);
  private readonly courseIdState = signal<string | null>(null);
  private readonly tabState = signal<ChatPanelTab>('individual');
  private readonly targetState = signal<ChatPanelTarget | null>(null);
  private readonly queryState = signal('');
  private readonly pendingTargetState = signal<ChatPanelTarget | null>(null);
  private readonly availableState = signal(false);

  /** Whether the signed-in role has the panel; the topbar that hosts it keeps this in sync. */
  readonly available = this.availableState.asReadonly();
  /** Conversation a notification asked for, waiting for the panel data to place it. */
  readonly pendingTarget = this.pendingTargetState.asReadonly();
  readonly isOpen = this.isOpenState.asReadonly();
  readonly courseId = this.courseIdState.asReadonly();
  readonly tab = this.tabState.asReadonly();
  readonly target = this.targetState.asReadonly();
  readonly query = this.queryState.asReadonly();
  readonly view = computed<ChatPanelView>(() =>
    this.targetState() === null ? 'list' : 'conversation',
  );

  open(): void {
    this.isOpenState.set(true);
  }

  close(): void {
    this.isOpenState.set(false);
  }

  /** Called by the topbar when the signed-in role gains or loses the panel. */
  setAvailable(available: boolean): void {
    this.availableState.set(available);
  }

  /**
   * Opens the panel on the conversation a notification url points at, closing the one open before.
   * The pending invitations to friend groups open the list instead.
   * Returns false, touching nothing, when the url is none of those,
   * or when the panel is not available. A role without the panel does not follow that url.
   */
  openFromUrl(url: string | null): boolean {
    // An invitation to a friend group opens the list, where the pending invitations are on top.
    if (this.availableState() && isGroupInvitationsUrl(url)) {
      this.targetState.set(null);
      this.queryState.set('');
      this.isOpenState.set(true);
      return true;
    }
    const target = this.availableState() ? chatTargetFromUrl(url) : null;
    if (target === null) {
      return false;
    }
    // Drop the conversation open before: if the target cannot be resolved, the list shows instead.
    this.targetState.set(null);
    this.pendingTargetState.set(target);
    this.isOpenState.set(true);
    return true;
  }

  clearPending(): void {
    this.pendingTargetState.set(null);
  }

  toggle(): void {
    this.isOpenState.update(isOpen => !isOpen);
  }

  /** Selecting a different course clears the open conversation; the same one is a no-op. */
  selectCourse(courseId: string): void {
    if (this.courseIdState() === courseId) {
      return;
    }

    this.courseIdState.set(courseId);
    this.targetState.set(null);
  }

  selectTab(tab: ChatPanelTab): void {
    this.tabState.set(tab);
  }

  /** Opening a target switches the view to `'conversation'`. */
  openTarget(target: ChatPanelTarget): void {
    this.targetState.set(target);
  }

  /** Going back clears the target, so the view returns to `'list'`. */
  back(): void {
    this.targetState.set(null);
  }

  /** Stores the raw search text, spaces included; the consumers trim it. */
  setQuery(query: string): void {
    this.queryState.set(query);
  }

  reset(): void {
    this.isOpenState.set(false);
    this.courseIdState.set(null);
    this.tabState.set('individual');
    this.targetState.set(null);
    this.queryState.set('');
    this.pendingTargetState.set(null);
  }
}
