import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  booleanAttribute,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

/** Height of the frame before the page is measured, and its floor. */
const MIN_HEIGHT_PX = 240;

/**
 * Shows an HTML page of a section as a web page, isolated from the app. The document must come
 * from `renderHtmlPage` (sanitized and wrapped in a policy that blocks scripts); on top of that the
 * sandbox has no `allow-scripts`, so nothing in it runs. `allow-same-origin` only lets the frame
 * grow to the height of the page, so it never scrolls on its own.
 */
@Component({
  selector: 'app-html-page-frame',
  standalone: true,
  template: `
    <iframe
      #frame
      class="frame"
      [class.frame-bare]="bare()"
      sandbox="allow-same-origin allow-popups allow-popups-to-escape-sandbox"
      referrerpolicy="no-referrer"
      [title]="label()"
      [srcdoc]="trusted()"
      [style.height.px]="height()"
      (load)="measure()"
    ></iframe>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .frame {
      display: block;
      width: 100%;
      border: 1px solid var(--tpi-border);
      border-radius: var(--radius-control);
      background: var(--tpi-surface);
    }

    /* The reading screen draws the page as part of its own column, not as a framed box. */
    .frame-bare {
      border: 0;
      border-radius: 0;
      background: transparent;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HtmlPageFrameComponent {
  private readonly sanitizer = inject(DomSanitizer);

  /** Full document from `renderHtmlPage`. */
  readonly document = input.required<string>();
  /** Accessible name of the frame: the page title. */
  readonly label = input.required<string>();
  /** Draws the page without the box around it, for the reading screen of the course. */
  readonly bare = input(false, { transform: booleanAttribute });

  private readonly frame = viewChild.required<ElementRef<HTMLIFrameElement>>('frame');
  protected readonly height = signal(MIN_HEIGHT_PX);
  private observer: ResizeObserver | null = null;

  /**
   * Angular would strip the styles of the page from `srcdoc`; the document is already sanitized
   * by `renderHtmlPage` and the sandbox runs no scripts, so it is passed as it is.
   */
  protected readonly trusted = computed<SafeHtml>(() =>
    this.sanitizer.bypassSecurityTrustHtml(this.document()),
  );

  constructor() {
    inject(DestroyRef).onDestroy(() => this.observer?.disconnect());
  }

  /** Fits the frame to the page, and again when images or fonts change its height. */
  protected measure(): void {
    const doc = this.frame().nativeElement.contentDocument;
    this.observer?.disconnect();
    if (!doc?.body) return;
    const fit = (): void =>
      this.height.set(Math.max(MIN_HEIGHT_PX, Math.ceil(doc.documentElement.scrollHeight)));
    fit();
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = new ResizeObserver(fit);
      this.observer.observe(doc.body);
    }
  }
}
