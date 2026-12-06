import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButton } from '@2026-p4-fe/ui';

import { I18nPort } from '../i18n';
import { GoogleButtonText, GoogleIdentityService } from './google-identity.service';

/**
 * Sign-in with Google, wearing the app's own button. Google only issues its ID token
 * through its own button (an iframe that cannot be styled), so that button is drawn
 * invisible on top of ours: the person sees and tabs to the themed button, and the click
 * lands on Google's. Until Google is ready (or when it cannot be reached or no client id is
 * configured) our button is the only one, and pressing it only reports that Google is not
 * available. It never calls the backend.
 */
@Component({
  selector: 'app-google-button',
  standalone: true,
  imports: [GenericButton],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="wrap" [class.block]="block()">
      <!-- Once Google's button covers it this one is only paint: out of the tab order and the a11y tree.
           The tab stop is Google's iframe, so the focus ring is drawn on this one (see .wrap:focus-within). -->
      <div class="face" [attr.inert]="ready() ? '' : null">
        <generic-button
          type="button"
          [variant]="variant()"
          [block]="block()"
          [disabled]="busy()"
          (click)="unavailable.emit()"
        >
          <span class="badge" aria-hidden="true">
            <svg viewBox="0 0 48 48" focusable="false">
              <path
                fill="#EA4335"
                d="M24 9.5c3.5 0 6.6 1.2 9.1 3.6l6.8-6.8C35.8 2.4 30.3 0 24 0 14.6 0 6.5 5.4 2.6 13.2l7.9 6.1C12.4 13.6 17.7 9.5 24 9.5z"
              />
              <path
                fill="#4285F4"
                d="M46.1 24.5c0-1.6-.1-3.1-.4-4.5H24v9h12.4c-.5 2.9-2.2 5.3-4.6 6.9l7.4 5.7c4.3-4 6.9-9.9 6.9-17.1z"
              />
              <path
                fill="#FBBC05"
                d="M10.5 28.7c-.5-1.4-.8-2.9-.8-4.7s.3-3.2.8-4.7l-7.9-6.1C.9 16.4 0 20.1 0 24s.9 7.6 2.6 10.8l7.9-6.1z"
              />
              <path
                fill="#34A853"
                d="M24 48c6.5 0 11.9-2.1 15.9-5.8l-7.4-5.7c-2.1 1.4-4.8 2.3-8.5 2.3-6.3 0-11.6-4.1-13.5-9.8l-7.9 6.1C6.5 42.6 14.6 48 24 48z"
              />
            </svg>
          </span>
          {{ label() }}
        </generic-button>
      </div>
      <div #host class="host" [class.ready]="ready()" [class.busy]="busy()"></div>
    </div>
  `,
  styles: `
    :host {
      display: block;
    }

    .wrap {
      position: relative;
      width: fit-content;
      max-width: 100%;
      margin-left: auto;
    }

    /* A flex box has no line box, so the button is not padded by the font's descender. */
    .face {
      display: flex;
    }

    .wrap.block .face > generic-button {
      flex: 1 1 auto;
    }

    .wrap.block {
      width: auto;
      max-width: 400px;
      margin-inline: auto;
    }

    /* White disc so the multicolour "G" reads on any theme; never takes the click meant for Google's iframe. */
    .badge {
      display: inline-grid;
      place-items: center;
      width: 22px;
      height: 22px;
      margin-right: 10px;
      vertical-align: middle;
      border-radius: 50%;
      background: #fff;
      pointer-events: none;
    }

    .badge svg {
      width: 14px;
      height: 14px;
    }

    .host {
      position: absolute;
      inset: 0;
      display: flex;
      overflow: hidden;
      opacity: 0;
      pointer-events: none;
    }

    /* Google's iframe is invisible and draws no ring: show it on the button underneath. */
    .wrap:focus-within .face {
      border-radius: var(--tpi-radius-md, 8px);
      outline: 2px solid var(--tpi-primary, currentColor);
      outline-offset: 2px;
    }

    .host.ready:not(.busy) {
      pointer-events: auto;
    }
  `,
})
export class GoogleButtonComponent {
  private readonly google = inject(GoogleIdentityService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private started = false;
  /** Names Google's button again; set once it is being watched. */
  private rename: (() => void) | null = null;
  private readonly host = viewChild.required<ElementRef<HTMLElement>>('host');

  /** What the stand-in button says, and what the screen reader announces. */
  readonly label = input.required<string>();
  /** What Google writes on its own button. */
  readonly gisText = input<GoogleButtonText>('continue_with');
  readonly busy = input(false);
  /** Look of the themed face: the login keeps the quiet ghost, the account cards use the primary. */
  readonly variant = input<'ghost' | 'primary'>('ghost');
  /** Full-width button (login form) instead of one that is as wide as its label. */
  readonly block = input(true);

  /** The ID token Google returned. */
  readonly credential = output<string>();
  /** The stand-in button was pressed: Google is not available. */
  readonly unavailable = output<void>();

  protected readonly ready = signal(false);

  constructor() {
    afterNextRender(() => {
      this.started = true;
      this.draw();
      this.keepGoogleButtonNamed();
    });
    // Google paints its button in the language it is given, so it is drawn again when the
    // person changes language. The first run only subscribes: `afterNextRender` does the first draw.
    effect(() => {
      this.i18n.lang();
      if (this.started) untracked(() => this.draw());
    });
    effect(() => {
      this.label();
      untracked(() => this.rename?.());
    });
  }

  /**
   * Google writes its own text on its button, in the language of the person's Google account or
   * browser, whatever `locale` it is given. Ours is out of the a11y tree once Google's covers it,
   * so the name a screen reader says is Google's. This gives Google's button the app's label
   * (`label()`), and again every time Google draws its button anew.
   */
  private keepGoogleButtonNamed(): void {
    const host = this.host().nativeElement;
    const name = (): void => {
      const target = host.querySelector<HTMLElement>('[role="button"], iframe, button');
      if (!target) return;
      target.setAttribute('aria-label', this.label());
      if (target.tagName === 'IFRAME') target.setAttribute('title', this.label());
    };
    name();
    if (typeof MutationObserver === 'undefined') return;
    const observer = new MutationObserver(name);
    observer.observe(host, { childList: true, subtree: true });
    this.destroyRef.onDestroy(() => observer.disconnect());
    // The label can change with the language: the effect below names the button again.
    this.rename = name;
  }

  private draw(): void {
    if (!this.google.configured) return;
    this.google
      .render(
        this.host().nativeElement,
        this.gisText(),
        value => this.credential.emit(value),
        this.i18n.lang(),
      )
      .then(() => this.ready.set(true))
      .catch(() => this.ready.set(false));
  }
}
