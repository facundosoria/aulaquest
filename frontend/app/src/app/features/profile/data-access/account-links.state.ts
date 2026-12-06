import {
  Injectable,
  WritableSignal,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { I18nPort } from '../../../core/i18n';
import { MeResponse } from '../../../core/models/auth.model';
import { ToastService } from '../../../core/services/toast.service';
import { ProfileService } from './profile.service';

/**
 * The backup address and the Google account of the signed-in person, shared by
 * the two cards. They show the same address while both exist, so an action on
 * one has to refresh what the other shows.
 *
 * Nothing is read on first inject: the profile is only fetched when `reload()`
 * is called. Each field is writable, so a card can show the effect of its own
 * answer before the read below confirms it.
 */
@Injectable({ providedIn: 'root' })
export class AccountLinksState {
  private readonly profile = inject(ProfileService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** 0 until the first `reload()`: the resource stays idle, no request on inject. */
  private readonly reloads = signal(0);

  /**
   * The read of the profile. A new `reload()` changes its params, so a read still
   * in flight is dropped for the newer one. Quiet: the warning below replaces the
   * interceptor's generic toast, so the person does not get two.
   */
  private readonly read = rxResource<MeResponse, number | undefined>({
    params: () => this.reloads() || undefined,
    stream: () => this.profile.me({ quiet: true }),
  });

  /** The last profile read, or `undefined` while a read is pending or after it failed. */
  private readonly lastRead = (): MeResponse | undefined =>
    this.read.hasValue() ? this.read.value() : undefined;

  readonly secondaryEmail = this.field(me => me.secondaryEmail ?? null, null);
  readonly secondaryVerified = this.field(me => Boolean(me.secondaryEmailVerified), false);
  readonly googleLinked = this.field(me => Boolean(me.googleLinked), false);
  readonly googleEmail = this.field(me => me.googleEmail ?? null, null);
  /** The account's main e-mail, to tell when Google is linked with it. */
  readonly mainEmail = this.field(me => me.email ?? null, null);

  /**
   * Google is linked with the main e-mail. Then it is not the backup address: the backup
   * is independent, and saving another one does not unlink Google.
   */
  readonly googleOnMainEmail = computed(() => {
    const google = this.googleEmail()?.trim().toLowerCase();
    return this.googleLinked() && !!google && google === this.mainEmail()?.trim().toLowerCase();
  });

  constructor() {
    // The cards keep what they showed, which may now be stale: say so instead of freezing quietly.
    effect(() => {
      if (this.read.error()) {
        untracked(() => this.toast.warning(this.i18n.t('profile.secondaryEmail.refreshFailed')));
      }
    });
  }

  /** Reads the profile again. A read still in flight is dropped for the newer one. */
  reload(): void {
    this.reloads.update(count => count + 1);
  }

  /**
   * Shows a profile the page already read, with no request of its own. The cards
   * no longer read on creation: only their own actions call `reload()`.
   */
  seed(me: MeResponse): void {
    this.secondaryEmail.set(me.secondaryEmail ?? null);
    this.secondaryVerified.set(Boolean(me.secondaryEmailVerified));
    this.googleLinked.set(Boolean(me.googleLinked));
    this.googleEmail.set(me.googleEmail ?? null);
    this.mainEmail.set(me.email ?? null);
  }

  /** A field that follows each successful read and keeps its last value while a read is pending or fails. */
  private field<T>(pick: (me: MeResponse) => T, initial: T): WritableSignal<T> {
    return linkedSignal<MeResponse | undefined, T>({
      source: this.lastRead,
      computation: (me, previous) => (me ? pick(me) : (previous?.value ?? initial)),
    });
  }
}
