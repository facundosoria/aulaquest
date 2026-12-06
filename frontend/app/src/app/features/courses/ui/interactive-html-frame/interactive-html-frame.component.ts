import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

/** Runs a self-contained HTML activity with scripts under a restrictive CSP and opaque origin. */
@Component({
  selector: 'app-interactive-html-frame',
  standalone: true,
  template: `
    <iframe
      class="frame"
      sandbox="allow-scripts allow-modals"
      referrerpolicy="no-referrer"
      [title]="label()"
      [srcdoc]="trusted()"
    ></iframe>
  `,
  styles: `
    .frame {
      position: fixed;
      z-index: 1000;
      inset: 0;
      display: block;
      width: 100%;
      height: 100dvh;
      border: 0;
      background: var(--tpi-bg);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class InteractiveHtmlFrameComponent {
  private readonly sanitizer = inject(DomSanitizer);

  readonly document = input.required<string>();
  readonly label = input.required<string>();

  protected readonly trusted = computed<SafeHtml>(() =>
    this.sanitizer.bypassSecurityTrustHtml(this.document()),
  );
}
