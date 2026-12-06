import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  resource,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericCodeBlock,
  GenericIcon,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { fetchTextPreview, fileExtension } from '../../data-access/attachment-preview';

/** How long «Copiado» stays on the copy button. */
const COPIED_FEEDBACK_MS = 2000;

/**
 * Complete preview of a text attachment (java, sql, json, txt): the file is read from its presigned
 * URL and shown as plain text in a kit code block, never as HTML, with its own scroll and a
 * «Copiar» button. Files over 1 MB show only their start, with a note to download them.
 *
 * ```html
 * <app-attachment-text-preview [url]="previewUrl" [filename]="attachment.filename" />
 * ```
 */
@Component({
  selector: 'app-attachment-text-preview',
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericCodeBlock,
    GenericIcon,
    GenericSpinner,
    TPipe,
  ],
  templateUrl: './attachment-text-preview.component.html',
  styleUrl: './attachment-text-preview.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttachmentTextPreviewComponent {
  /** Presigned preview URL of the file, already checked to be http(s). */
  readonly url = input.required<string>();

  /** File name, for the language tag and the copy button label. */
  readonly filename = input.required<string>();

  protected readonly preview = resource({
    params: () => this.url(),
    loader: ({ params, abortSignal }) => fetchTextPreview(params, abortSignal),
  });

  protected readonly language = computed(() => fileExtension(this.filename()));

  protected readonly copyState = signal<'idle' | 'copied' | 'failed'>('idle');

  private copiedTimer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.copiedTimer));
  }

  /** Copies the text shown, and says whether it worked. */
  protected async copy(text: string): Promise<void> {
    clearTimeout(this.copiedTimer);
    try {
      await navigator.clipboard.writeText(text);
      this.copyState.set('copied');
      this.copiedTimer = setTimeout(() => this.copyState.set('idle'), COPIED_FEEDBACK_MS);
    } catch {
      // No clipboard in an insecure context, or the browser refused it: the download still works.
      this.copyState.set('failed');
    }
  }
}
