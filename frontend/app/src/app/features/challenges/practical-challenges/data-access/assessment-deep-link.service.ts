import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';

import { isReviewLaunchUri } from './attempt-review-package.models';

/**
 * Hands a `tpi-assessment://` link to the operating system, which opens the desktop assessment
 * app when it is installed.
 *
 * A browser without a handler for the scheme silently ignores the click and a page cannot know
 * whether the app opened, so callers must keep the manual fallback (the code, its copy button and
 * the explicit link) on screen. Nothing is opened in the browser itself: the review runs only in
 * the desktop app.
 */
@Injectable({ providedIn: 'root' })
export class AssessmentDeepLinkService {
  private readonly document = inject(DOCUMENT);

  /**
   * Attempts to open a deep link.
   * @param uri link to hand to the operating system, e.g. `tpi-assessment://review?code=...`
   * @returns whether the navigation could be attempted
   */
  open(uri: string): boolean {
    const link = uri.trim();
    // Only the review host of the desktop app, with a canonical code. Anything else (a
    // `javascript:` URL, another scheme or another host) is refused instead of handed to the OS.
    if (!isReviewLaunchUri(link)) return false;

    try {
      const anchor = this.document.createElement('a');
      anchor.href = link;
      anchor.rel = 'noopener';
      anchor.style.display = 'none';
      this.document.body.append(anchor);
      anchor.click();
      anchor.remove();
      return true;
    } catch {
      return false;
    }
  }
}
