import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericIcon,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  GitLinkProvider,
  GitProviderLinkView,
} from '../../../onboarding/data-access/git-link.service';

export interface LinkedProviderRow {
  id: GitLinkProvider;
  label: string;
}

/** Every provider, always shown, in this order (DEC-BB-10). */
export const LINKED_PROVIDERS: readonly LinkedProviderRow[] = [
  { id: 'GITHUB', label: 'GitHub' },
  { id: 'BITBUCKET', label: 'Bitbucket' },
  { id: 'GITLAB', label: 'GitLab' },
];

/** The display name of a provider, or the raw id when it is not one of the known rows. */
export function providerLabel(provider: GitLinkProvider): string {
  return LINKED_PROVIDERS.find(row => row.id === provider)?.label ?? provider;
}

/**
 * GitHub, Bitbucket and GitLab rows, with no requests of its own: the container
 * (`app-linked-providers`) reads the links and answers the button presses.
 */
@Component({
  selector: 'app-linked-providers-list',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    GenericCallout,
    GenericCard,
    GenericButton,
    GenericIcon,
    GenericSpinner,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './linked-providers-list.component.html',
  styleUrl: './linked-providers-list.component.css',
})
export class LinkedProvidersListComponent {
  /** The linked accounts; `null` while they are being read. */
  readonly links = input<readonly GitProviderLinkView[] | null>(null);

  /** The list could not be read: an empty list would wrongly say no account is linked. */
  readonly loadFailed = input(false);

  /** The provider whose request is running; every button waits while one is. */
  readonly busyProvider = input<GitLinkProvider | null>(null);

  /** Profile keeps its own card. Onboarding draws the list inside the stepper. */
  readonly framed = input(true);

  /** The person asked to link this provider. */
  readonly linkRequested = output<GitLinkProvider>();

  /** The person asked to unlink this provider (the container confirms first). */
  readonly unlinkRequested = output<GitLinkProvider>();

  /** The person asked to read the list again after a failure. */
  readonly retry = output<void>();

  protected readonly providers = LINKED_PROVIDERS;

  protected usernameOf(provider: GitLinkProvider): string | null {
    return this.links()?.find(link => link.provider === provider)?.username ?? null;
  }
}
