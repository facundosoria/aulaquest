import { DestroyRef, Directive, Injectable, computed, inject, signal } from '@angular/core';

/**
 * Which screens currently ask to be drawn in the organization colour. A screen asks while it is on
 * screen (see `OrganizationBrandAccentDirective`) and stops when it goes away, so the colour
 * follows the component and not the session or the URL.
 */
@Injectable({ providedIn: 'root' })
export class OrganizationBrandAccentClaims {
  private readonly count = signal(0);

  /** True while at least one screen on display asks for the organization colour. */
  readonly active = computed(() => this.count() > 0);

  /** Asks for the organization colour; call the returned function to stop asking. */
  claim(): () => void {
    this.count.update(count => count + 1);
    let released = false;
    return () => {
      if (released) return;
      released = true;
      this.count.update(count => count - 1);
    };
  }
}

/**
 * Host directive of the screens that always show the organization colour, whatever accent the
 * person chose: sign-in and its steps, registration, invitations and the public links that
 * activate or recover an account. Add it with `hostDirectives: [OrganizationBrandAccentDirective]`.
 */
@Directive({ standalone: true })
export class OrganizationBrandAccentDirective {
  constructor() {
    const release = inject(OrganizationBrandAccentClaims).claim();
    inject(DestroyRef).onDestroy(release);
  }
}
