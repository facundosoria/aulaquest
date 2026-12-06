import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import {
  GitLinkProvider,
  GitLinkReturn,
  GitLinkService,
  GitProviderLinkView,
} from '../../../onboarding/data-access/git-link.service';
import {
  LinkedProvidersListComponent,
  providerLabel,
} from '../../ui/linked-providers/linked-providers-list.component';

/** The message of each error the link endpoints answer; any other slug gets the generic one. */
const ERROR_KEYS: ReadonlyMap<string, string> = new Map([
  ['provider-not-supported', 'profile.linkedProviders.unavailable'],
  ['provider-already-linked', 'profile.linkedProviders.alreadyLinked'],
  ['provider-account-taken', 'profile.linkedProviders.accountTaken'],
]);

/**
 * Owns the Git provider links for the profile and the onboarding step: reads
 * them, starts the OAuth redirect, confirms and sends the unlink, and shows the
 * notice the OAuth callback left. The rows are drawn by
 * `app-linked-providers-list`, which has no requests of its own.
 */
@Component({
  selector: 'app-linked-providers',
  standalone: true,
  imports: [LinkedProvidersListComponent, GenericConfirmModal, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:pageshow)': 'onPageShow($event)' },
  styles: ':host { display: block; }',
  template: `
    <app-linked-providers-list
      [links]="links()"
      [loadFailed]="loadFailed()"
      [busyProvider]="busyProvider()"
      [framed]="framed()"
      (linkRequested)="link($event)"
      (unlinkRequested)="askUnlink($event)"
      (retry)="retry()"
    />

    <generic-confirm-modal
      [(open)]="confirmOpen"
      [title]="'profile.linkedProviders.unlinkTitle' | t"
      [message]="'profile.linkedProviders.unlinkText' | t: { provider: confirmLabel() }"
      [confirmLabel]="'profile.linkedProviders.unlink' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      destructive
      (confirmed)="confirmUnlink()"
      (cancelled)="cancelUnlink()"
    />
  `,
})
export class LinkedProvidersPanelComponent {
  private readonly gitLinks = inject(GitLinkService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  /** Where the OAuth callback should come back. */
  readonly returnTo = input<GitLinkReturn>('profile');

  /** Profile keeps its own card. Onboarding draws the list inside the stepper. */
  readonly framed = input(true);

  /** At least one provider is already linked. */
  readonly linked = output<void>();

  /** That provider answered provider-not-supported. */
  readonly unavailable = output<GitLinkProvider>();

  /**
   * The read of the links: once when the container opens, again after an unlink or a retry.
   * Quiet: the list explains a failure itself, so the interceptor must not toast it too.
   */
  private readonly linksResource = rxResource<GitProviderLinkView[], void>({
    stream: () => this.gitLinks.list({ quiet: true }),
  });

  /** What the list shows: `null` until the first read. A failed read keeps the last links. */
  protected readonly links = linkedSignal<
    GitProviderLinkView[] | undefined,
    GitProviderLinkView[] | null
  >({
    source: () => (this.linksResource.hasValue() ? this.linksResource.value() : undefined),
    computation: (fresh, previous) => fresh ?? previous?.value ?? null,
  });
  /** The list could not be read: an empty list would wrongly say no account is linked. */
  protected readonly loadFailed = computed(() => this.linksResource.status() === 'error');
  protected readonly busyProvider = signal<GitLinkProvider | null>(null);
  protected readonly confirmOpen = signal(false);
  protected readonly confirmProvider = signal<GitLinkProvider | null>(null);

  constructor() {
    // An error notice from the OAuth return holds the first read, so onboarding does not
    // skip past it. Every later read with links (after an unlink, after a retry) reports them.
    let holdEntry = this.consumeNotice();
    effect(() => {
      const status = this.linksResource.status();
      if (status !== 'resolved' && status !== 'error') return;
      const links = status === 'resolved' ? this.linksResource.value() : undefined;
      untracked(() => {
        if (links && links.length > 0 && !holdEntry) this.linked.emit();
        holdEntry = false;
      });
    });
  }

  protected link(provider: GitLinkProvider): void {
    if (this.busyProvider()) return;
    this.busyProvider.set(provider);
    this.gitLinks.start(provider).subscribe({
      next: res => {
        this.gitLinks.rememberReturn(this.returnTo());
        this.gitLinks.rememberProvider(provider);
        window.location.assign(res.authorizationUrl);
      },
      error: (error: unknown) => {
        this.busyProvider.set(null);
        if (error instanceof ApiError && error.slug === 'provider-not-supported') {
          this.unavailable.emit(provider);
        }
        this.toast.error(this.messageFor(provider, error));
      },
    });
  }

  /**
   * Coming back from the provider page with the browser's back button restores this page
   * from the back/forward cache with the busy flag still set, which leaves every button
   * disabled. A restored page gets its buttons back.
   */
  protected onPageShow(event: PageTransitionEvent): void {
    if (event.persisted) this.busyProvider.set(null);
  }

  protected askUnlink(provider: GitLinkProvider): void {
    if (this.busyProvider()) return;
    this.confirmProvider.set(provider);
    this.confirmOpen.set(true);
  }

  protected cancelUnlink(): void {
    this.confirmOpen.set(false);
    this.confirmProvider.set(null);
  }

  protected confirmUnlink(): void {
    const provider = this.confirmProvider();
    this.confirmOpen.set(false);
    this.confirmProvider.set(null);
    if (provider) this.unlink(provider);
  }

  protected confirmLabel(): string {
    const provider = this.confirmProvider();
    return provider
      ? providerLabel(provider)
      : this.i18n.t('profile.linkedProviders.fallbackProvider');
  }

  private unlink(provider: GitLinkProvider): void {
    if (this.busyProvider()) return;
    this.busyProvider.set(provider);
    this.gitLinks.unlink(provider).subscribe({
      next: () => {
        this.busyProvider.set(null);
        this.linksResource.reload();
      },
      error: (error: unknown) => {
        this.busyProvider.set(null);
        this.toast.error(this.messageFor(provider, error));
      },
    });
  }

  /** Reads the list again from scratch: the spinner shows until the answer. */
  protected retry(): void {
    this.links.set(null);
    this.linksResource.reload();
  }

  /** Returns true when the notice is an error, so onboarding does not skip past it. */
  private consumeNotice(): boolean {
    const notice = this.gitLinks.takeNotice();
    if (!notice) return false;
    if (notice.kind === 'success') this.toast.success(notice.message);
    else this.toast.error(notice.message);
    return notice.kind === 'error';
  }

  private messageFor(provider: GitLinkProvider, error: unknown): string {
    const key = error instanceof ApiError && error.slug ? ERROR_KEYS.get(error.slug) : undefined;
    return this.i18n.t(key ?? 'profile.linkedProviders.genericError', {
      provider: providerLabel(provider),
    });
  }
}
