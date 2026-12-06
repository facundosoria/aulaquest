import { Injectable, inject, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';

import { onSessionReset } from '../../auth/session-reset';
import { API } from '../../config/api.config';
import { HttpGenericService } from '../../http/http-generic.service';
import { skipErrorToast } from '../../interceptors/auth.interceptor';
import { httpStatusOf } from '../../models/problem-details.model';

export type HelpStepImageState =
  | { readonly status: 'loading' }
  | { readonly status: 'ready'; readonly url: string }
  /** A 401, 403 or 404: a retry would not change the answer until the session resets. */
  | { readonly status: 'unavailable' }
  | { readonly status: 'failed' };

/**
 * Answers that a new try would not change: the image does not exist (404) or this session cannot
 * see it (401, 403). They are final until the session resets; anything else is retried.
 */
const FINAL_STATUSES: ReadonlySet<number> = new Set([401, 403, 404]);

@Injectable({ providedIn: 'root' })
export class HelpStepImageService {
  private readonly http = inject(HttpGenericService);
  private readonly state = signal<ReadonlyMap<string, HelpStepImageState>>(new Map());
  private readonly downloads = new Map<string, Subscription>();
  /** How many live components hold each image; the last one to let go frees it (FR-029). */
  private readonly holders = new Map<string, number>();
  readonly sources = this.state.asReadonly();

  constructor() {
    onSessionReset(() => this.reset());
  }

  /**
   * Downloads an image once. A failed download is tried again; a 401, 403 or 404 is final.
   * It never tracks the state, so calling it from an effect does not tie that effect to every
   * other image.
   */
  preload(id: string): void {
    const current = untracked(this.state).get(id);
    if (current && current.status !== 'failed') return;
    this.set(id, { status: 'loading' });
    const download = this.http
      .getBlob(API.helpStepImage(id), { context: skipErrorToast() })
      .subscribe({
        next: blob => this.set(id, { status: 'ready', url: URL.createObjectURL(blob) }),
        error: (error: unknown) =>
          this.set(
            id,
            FINAL_STATUSES.has(httpStatusOf(error) ?? 0)
              ? { status: 'unavailable' }
              : { status: 'failed' },
          ),
      });
    this.downloads.set(id, download);
    download.add(() => this.downloads.delete(id));
  }

  /**
   * Keeps the given images in memory until the returned function runs. When no holder is left, the
   * local address is revoked and an unfinished download is cancelled (FR-029).
   */
  retain(ids: readonly string[]): () => void {
    for (const id of ids) this.holders.set(id, (this.holders.get(id) ?? 0) + 1);
    let released = false;
    return () => {
      if (released) return;
      released = true;
      for (const id of ids) {
        const count = (this.holders.get(id) ?? 1) - 1;
        if (count > 0) {
          this.holders.set(id, count);
        } else {
          this.holders.delete(id);
          this.forget(id);
        }
      }
    };
  }

  reset(): void {
    this.holders.clear();
    this.downloads.forEach(download => download.unsubscribe());
    this.downloads.clear();
    for (const source of this.state().values()) {
      if (source.status === 'ready') URL.revokeObjectURL(source.url);
    }
    this.state.set(new Map());
  }

  private forget(id: string): void {
    this.downloads.get(id)?.unsubscribe();
    const source = this.state().get(id);
    if (!source) return;
    if (source.status === 'ready') URL.revokeObjectURL(source.url);
    this.state.update(current => {
      const next = new Map(current);
      next.delete(id);
      return next;
    });
  }

  private set(id: string, source: HelpStepImageState): void {
    this.state.update(current => new Map(current).set(id, source));
  }
}
