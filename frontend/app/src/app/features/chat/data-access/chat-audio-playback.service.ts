import { Injectable, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { onSessionReset } from '../../../core/auth/session-reset';
import { httpStatusOf } from '../../../core/models/problem-details.model';
import { ChatService } from './chat.service';

/** Where the sound of one voice note is: not asked for, on its way, ready, gone or failed. */
export type ChatAudioSourceState =
  | { readonly status: 'loading' }
  | { readonly status: 'ready'; readonly url: string }
  | { readonly status: 'missing' }
  | { readonly status: 'failed' };

/**
 * Downloads voice notes with the session headers and plays them from object URLs: the attachment
 * URL needs those headers, so it cannot be linked directly. Each note is downloaded once, when the
 * person asks to hear it, and every URL is revoked when the session ends.
 */
@Injectable({ providedIn: 'root' })
export class ChatAudioPlaybackService {
  private readonly chat = inject(ChatService);
  private readonly sourcesState = signal<ReadonlyMap<string, ChatAudioSourceState>>(new Map());
  private readonly downloads = new Map<string, Subscription>();

  /** Sound of each voice note asked for, by attachment id. */
  readonly sources = this.sourcesState.asReadonly();

  constructor() {
    onSessionReset(() => this.reset());
  }

  /** Downloads a voice note, unless it is already here or on its way. A failure can be retried. */
  load(attachmentId: string): void {
    const known = this.sourcesState().get(attachmentId);
    if (known && known.status !== 'failed') return;
    this.set(attachmentId, { status: 'loading' });
    const download = this.chat.downloadAttachment(attachmentId).subscribe({
      next: blob => this.set(attachmentId, { status: 'ready', url: URL.createObjectURL(blob) }),
      error: (error: unknown) =>
        this.set(
          attachmentId,
          httpStatusOf(error) === 404 ? { status: 'missing' } : { status: 'failed' },
        ),
    });
    this.downloads.set(attachmentId, download);
    download.add(() => this.downloads.delete(attachmentId));
  }

  /** Stops every download and frees every object URL. */
  reset(): void {
    this.downloads.forEach(download => download.unsubscribe());
    this.downloads.clear();
    for (const source of this.sourcesState().values()) {
      if (source.status === 'ready') URL.revokeObjectURL(source.url);
    }
    this.sourcesState.set(new Map());
  }

  private set(attachmentId: string, state: ChatAudioSourceState): void {
    this.sourcesState.update(current => new Map(current).set(attachmentId, state));
  }
}
