import { DOCUMENT, inject, Injectable } from '@angular/core';
import { announcePolitely } from '../forms/form-helpers';

/** How urgently a message is read: `polite` waits for the user to be idle, `assertive` interrupts. */
export type LiveAnnouncerPoliteness = 'polite' | 'assertive';

const ASSERTIVE_ATTRIBUTE = 'data-generic-announcer-assertive';

/**
 * Announces messages to screen readers through visually hidden live regions in `document.body`.
 *
 * Polite messages reuse the shared region of {@link announcePolitely}; assertive ones go to a
 * separate `role="alert"` region. Does nothing without a document (server-side rendering) and
 * ignores empty messages.
 *
 * @example
 * ```ts
 * private readonly announcer = inject(GenericLiveAnnouncer);
 * this.announcer.announce('3 results found');
 * this.announcer.announce('Connection lost', 'assertive');
 * ```
 */
@Injectable({ providedIn: 'root' })
export class GenericLiveAnnouncer {
  private readonly document = inject(DOCUMENT);
  private pendingAssertive: ReturnType<typeof setTimeout> | undefined;

  /**
   * Announces `message`. Repeating the same text announces it again.
   * @param message Text to read out.
   * @param politeness `polite` (default) or `assertive`.
   */
  announce(message: string, politeness: LiveAnnouncerPoliteness = 'polite'): void {
    if (!message || !this.document?.body) return;
    if (politeness === 'polite') {
      announcePolitely(message, this.document);
      return;
    }
    const region = this.assertiveRegion();
    // Clear now and set later: same-tick writes are coalesced, so repeats would be silent.
    region.textContent = '';
    clearTimeout(this.pendingAssertive);
    this.pendingAssertive = setTimeout(() => (region.textContent = message), 50);
  }

  /** Empties the live regions, so a stale message is not read again by a late reader. */
  clear(): void {
    const body = this.document?.body;
    if (!body) return;
    clearTimeout(this.pendingAssertive);
    body
      .querySelectorAll('[data-generic-announcer],[' + ASSERTIVE_ATTRIBUTE + ']')
      .forEach(region => {
        region.textContent = '';
        region.removeAttribute('data-generic-announcer-pending');
      });
  }

  private assertiveRegion(): HTMLElement {
    const body = this.document.body;
    let region = body.querySelector<HTMLElement>(`[${ASSERTIVE_ATTRIBUTE}]`);
    if (!region) {
      region = this.document.createElement('div');
      region.setAttribute(ASSERTIVE_ATTRIBUTE, '');
      region.setAttribute('role', 'alert');
      region.setAttribute('aria-live', 'assertive');
      region.setAttribute('aria-atomic', 'true');
      region.style.cssText =
        'position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip:rect(0 0 0 0);white-space:nowrap;border:0';
      body.appendChild(region);
    }
    return region;
  }
}
