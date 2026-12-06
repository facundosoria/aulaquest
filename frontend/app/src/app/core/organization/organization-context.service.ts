import { HttpContext } from '@angular/common/http';
import { computed, effect, inject, Injectable, Injector, signal, untracked } from '@angular/core';

import { Observable, of } from 'rxjs';

import { AccentService } from '@2026-p4-fe/ui';

import { HttpGenericService } from '../http';
import { API } from '../config/api.config';
import { SKIP_ERROR_TOAST } from '../interceptors/auth-context.tokens';
import { PublicOrganization } from './organization.models';
import { OrganizationBrandAccentClaims } from './organization-brand-accent';

interface OrganizationResourceState {
  slug: string | null;
  status: string;
  value: PublicOrganization | null;
  error: Error | undefined;
}

/** Loads public organization context and applies its brand to the UI kit tokens. */
@Injectable({ providedIn: 'root' })
export class OrganizationContextService {
  private readonly http = inject(HttpGenericService);
  private readonly injector = inject(Injector);
  private readonly accent = inject(AccentService);
  /** The screens on display that ask for the organization colour whatever the person chose. */
  private readonly brandClaims = inject(OrganizationBrandAccentClaims);
  private readonly currentOrganization = signal<PublicOrganization | null>(null);
  private readonly revisionState = signal(0);
  private readonly requestedSlug = signal<string | null>(null);
  private readonly organizationResource = this.http.resource<PublicOrganization>(
    () => {
      const slug = this.requestedSlug();
      if (!slug) return undefined;
      return {
        url: API.publicOrganization(slug),
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    },
    { parse: (value: unknown) => this.parseOrganization(value) },
  );
  private readonly resourceState = computed<OrganizationResourceState>(() => {
    const status = this.organizationResource.status();
    return {
      slug: this.requestedSlug(),
      status,
      value: status === 'error' ? null : (this.organizationResource.value() ?? null),
      error: this.organizationResource.error(),
    };
  });
  readonly organization = this.currentOrganization.asReadonly();
  readonly slug = computed(() => this.currentOrganization()?.slug ?? null);
  readonly revision = this.revisionState.asReadonly();

  constructor() {
    // Resetting the personal accent, or discarding an unsaved preview, leaves nothing on screen:
    // the organization colour comes back instead of the theme's own.
    effect(() => {
      const color = this.currentOrganization()?.primaryColor;
      if (color && this.accent.accent() === null && this.accent.active() === null) {
        untracked(() => this.accent.preview(color));
      }
    });
    // A screen that asks for the organization colour appearing or going away changes who wins:
    // see `syncBrandAccent`.
    effect(() => {
      const organization = this.currentOrganization();
      this.brandClaims.active();
      if (organization?.primaryColor) untracked(() => this.syncBrandAccent(organization));
    });
  }

  /** Loads one organization and shares its resource with concurrent route activations. */
  load(slug: string): Observable<PublicOrganization> {
    const active = this.currentOrganization();
    if (active?.slug === slug) {
      this.requestedSlug.set(slug);
      return of(active);
    }

    return new Observable<PublicOrganization>(subscriber => {
      if (this.requestedSlug() !== slug) {
        if (this.currentOrganization()) this.clear();
        this.requestedSlug.set(slug);
      } else if (this.organizationResource.status() === 'error') {
        this.organizationResource.reload();
      }

      let requestStarted =
        this.organizationResource.status() === 'loading' ||
        this.organizationResource.status() === 'reloading';
      const stateEffect = effect(
        () => {
          const state = this.resourceState();
          if (state.slug !== slug) return;
          if (state.status === 'loading' || state.status === 'reloading') requestStarted = true;
          if (requestStarted && state.status === 'error') {
            subscriber.error(state.error ?? new Error('Organization bootstrap failed.'));
            return;
          }
          const organization = state.value;
          if (state.status !== 'resolved' || organization?.slug !== slug) return;
          this.applyOrganization(organization);
          subscriber.next(organization);
          subscriber.complete();
        },
        { injector: this.injector },
      );
      return () => stateEffect.destroy();
    });
  }

  /**
   * Reads the public context of the current organization again and replaces the cached one, so
   * what a signed-in admin just saved (the sign-in mascot) shows on the sign-in screen without a
   * reload. The revision is not bumped (it is the same organization) and the accent follows the
   * colour of the fresh answer, as on any load. A failed read keeps what was there, without a toast.
   */
  refresh(): void {
    const slug = this.currentOrganization()?.slug;
    if (!slug || !this.organizationResource.reload()) return;

    let requestStarted = false;
    const stateEffect = effect(
      () => {
        const state = this.resourceState();
        if (state.slug !== slug || state.status === 'error' || state.status === 'idle') {
          stateEffect.destroy();
          return;
        }
        if (state.status === 'loading' || state.status === 'reloading') requestStarted = true;
        const fresh = state.value;
        // The answer that was already there is not the new one: wait for the request to run.
        if (!requestStarted || state.status !== 'resolved' || fresh?.slug !== slug) return;
        untracked(() => {
          if (this.currentOrganization()?.slug === slug) this.currentOrganization.set(fresh);
        });
        stateEffect.destroy();
      },
      { injector: this.injector },
    );
  }

  /** Clears the organization brand while preserving the person's saved accent and theme. */
  clear(): void {
    if (!this.currentOrganization() && this.requestedSlug() === null) return;
    this.currentOrganization.set(null);
    this.requestedSlug.set(null);
    this.revisionState.update(revision => revision + 1);
    this.accent.discardPreview();
  }

  private applyOrganization(organization: PublicOrganization): void {
    if (this.requestedSlug() !== organization.slug) return;
    if (this.currentOrganization()?.slug !== organization.slug) {
      this.accent.discardPreview();
      this.currentOrganization.set(organization);
      this.revisionState.update(revision => revision + 1);
    } else {
      this.currentOrganization.set(organization);
    }
    if (organization.primaryColor) this.syncBrandAccent(organization);
    else this.accent.discardPreview();
  }

  /**
   * While a screen that asks for it is on display (sign-in, registration, invitations, account
   * recovery) the organization colour is the brand, so it shows even if this browser holds a
   * personal accent. Everywhere else the personal accent wins and the organization colour only
   * fills in when there is none.
   */
  private syncBrandAccent(organization: PublicOrganization): void {
    const color = organization.primaryColor;
    if (!color) return;
    if (this.brandClaims.active() || this.accent.accent() === null) {
      this.accent.preview(color);
    } else {
      this.accent.discardPreview();
    }
  }

  private parseOrganization(value: unknown): PublicOrganization {
    if (
      typeof value !== 'object' ||
      value === null ||
      typeof (value as Record<string, unknown>)['slug'] !== 'string'
    ) {
      throw new Error('Organization bootstrap returned an invalid response.');
    }
    const organization = value as PublicOrganization;
    if (organization.slug !== this.requestedSlug()) {
      throw new Error('Organization bootstrap returned a different slug.');
    }
    return organization;
  }
}
