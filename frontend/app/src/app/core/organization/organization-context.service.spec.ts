import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AccentService } from '@2026-p4-fe/ui';

import { API } from '../config/api.config';
import { OrganizationBrandAccentClaims } from './organization-brand-accent';
import { OrganizationContextService } from './organization-context.service';

describe('OrganizationContextService', () => {
  let context: OrganizationContextService;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem('generic-ui-accent');
    document.documentElement.removeAttribute('style');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    context = TestBed.inject(OrganizationContextService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.removeItem('generic-ui-accent');
    document.documentElement.removeAttribute('style');
    TestBed.resetTestingModule();
  });

  it('cancels an older public lookup when the requested organization changes', async () => {
    const first = context.load('tup').subscribe({ error: () => undefined });
    TestBed.flushEffects();
    const firstRequest = http.expectOne(API.publicOrganization('tup'));
    context.load('facultad-demo').subscribe();
    TestBed.flushEffects();
    expect(firstRequest.cancelled).toBe(true);

    http.expectOne(API.publicOrganization('facultad-demo')).flush({
      slug: 'facultad-demo',
      name: 'Facultad Demo',
      logoUrl: null,
      primaryColor: '#7c3aed',
      accessMethods: ['PASSWORD'],
      selfRegistration: false,
    });
    TestBed.flushEffects();
    await vi.waitFor(() => expect(context.slug()).toBe('facultad-demo'));
    expect(TestBed.inject(AccentService).active()).toBe('#7c3aed');
    first.unsubscribe();
  });

  it("clears organization branding while retaining the person's saved accent", () => {
    const accent = TestBed.inject(AccentService);
    accent.set('#16a34a');
    context.load('tup').subscribe();
    TestBed.flushEffects();
    http.expectOne(API.publicOrganization('tup')).flush({
      slug: 'tup',
      name: 'TUP',
      logoUrl: null,
      primaryColor: '#0b7285',
      accessMethods: ['PASSWORD'],
      selfRegistration: true,
    });

    context.clear();

    expect(context.slug()).toBeNull();
    expect(accent.accent()).toBe('#16a34a');
    expect(accent.active()).toBe('#16a34a');
  });

  describe('refresh', () => {
    const answer = (signInMascot: string, primaryColor = '#0b7285'): Record<string, unknown> => ({
      slug: 'tup',
      name: 'TUP',
      logoUrl: null,
      primaryColor,
      accessMethods: ['PASSWORD'],
      selfRegistration: true,
      signInMascot,
    });

    const loadTup = async (signInMascot: string): Promise<void> => {
      context.load('tup').subscribe();
      TestBed.flushEffects();
      http.expectOne(API.publicOrganization('tup')).flush(answer(signInMascot));
      TestBed.flushEffects();
      await vi.waitFor(() => expect(context.slug()).toBe('tup'));
    };

    it('replaces the cached context with the one the backend answers now', async () => {
      await loadTup('NONE');
      expect(context.organization()?.signInMascot).toBe('NONE');

      context.refresh();
      TestBed.flushEffects();
      http.expectOne(API.publicOrganization('tup')).flush(answer('ROBOT'));
      TestBed.flushEffects();

      await vi.waitFor(() => expect(context.organization()?.signInMascot).toBe('ROBOT'));
    });

    it('does not take the answer that was already there for the new one', async () => {
      await loadTup('ROBOT');

      context.refresh();
      TestBed.flushEffects();

      // The request is still running: nothing changes yet.
      expect(context.organization()?.signInMascot).toBe('ROBOT');
      http.expectOne(API.publicOrganization('tup')).flush(answer('NONE'));
      TestBed.flushEffects();
      await vi.waitFor(() => expect(context.organization()?.signInMascot).toBe('NONE'));
    });

    it('keeps the revision and lets the accent follow the colour of the fresh answer', async () => {
      const accent = TestBed.inject(AccentService);
      await loadTup('NONE');
      const revision = context.revision();

      context.refresh();
      TestBed.flushEffects();
      http.expectOne(API.publicOrganization('tup')).flush(answer('ROBOT', '#ff0000'));
      TestBed.flushEffects();
      await vi.waitFor(() => expect(context.organization()?.signInMascot).toBe('ROBOT'));

      expect(context.revision()).toBe(revision);
      expect(accent.active()).toBe('#ff0000');
    });

    it('keeps what was there when the read fails', async () => {
      await loadTup('ROBOT');

      context.refresh();
      TestBed.flushEffects();
      http.expectOne(API.publicOrganization('tup')).flush('down', { status: 503, statusText: 'x' });
      TestBed.flushEffects();

      expect(context.organization()?.signInMascot).toBe('ROBOT');
      expect(context.slug()).toBe('tup');
    });

    it('does nothing without an organization', () => {
      context.refresh();
      TestBed.flushEffects();

      http.expectNone(API.publicOrganization('tup'));
      expect(context.organization()).toBeNull();
    });
  });

  describe('accent priority', () => {
    const loadTup = async (): Promise<void> => {
      context.load('tup').subscribe();
      TestBed.flushEffects();
      http.expectOne(API.publicOrganization('tup')).flush({
        slug: 'tup',
        name: 'TUP',
        logoUrl: null,
        primaryColor: '#0b7285',
        accessMethods: ['PASSWORD'],
        selfRegistration: true,
      });
      TestBed.flushEffects();
      // The public resource resolves asynchronously, as in the lookup test above.
      await vi.waitFor(() => expect(context.slug()).toBe('tup'));
    };

    it('shows the organization colour when there is no personal accent', async () => {
      const accent = TestBed.inject(AccentService);
      await loadTup();

      expect(accent.accent()).toBeNull();
      expect(accent.active()).toBe('#0b7285');
    });

    it('shows the organization colour while a screen asks for it, even with a personal accent', async () => {
      const accent = TestBed.inject(AccentService);
      accent.set('#16a34a');
      TestBed.inject(OrganizationBrandAccentClaims).claim();
      await loadTup();
      TestBed.flushEffects();

      expect(accent.accent()).toBe('#16a34a');
      expect(accent.active()).toBe('#0b7285');
    });

    it('keeps the personal accent over the organization colour when no screen asks for it', async () => {
      const accent = TestBed.inject(AccentService);
      accent.set('#16a34a');
      await loadTup();
      TestBed.flushEffects();

      expect(accent.active()).toBe('#16a34a');
    });

    it('takes the organization colour when a screen starts asking after the organization loaded', async () => {
      const accent = TestBed.inject(AccentService);
      accent.set('#16a34a');
      await loadTup();
      expect(accent.active()).toBe('#16a34a');

      TestBed.inject(OrganizationBrandAccentClaims).claim();
      TestBed.flushEffects();

      expect(accent.active()).toBe('#0b7285');
    });

    it('hands the screen back to the personal accent when the last screen that asked goes away', async () => {
      const accent = TestBed.inject(AccentService);
      const claims = TestBed.inject(OrganizationBrandAccentClaims);
      accent.set('#16a34a');
      const release = claims.claim();
      await loadTup();
      TestBed.flushEffects();
      expect(accent.active()).toBe('#0b7285');

      release();
      TestBed.flushEffects();
      expect(accent.active()).toBe('#16a34a');

      claims.claim();
      TestBed.flushEffects();
      expect(accent.active()).toBe('#0b7285');
      expect(accent.accent()).toBe('#16a34a');
    });

    it('goes back to the organization colour after resetting the personal accent', async () => {
      const accent = TestBed.inject(AccentService);
      accent.set('#16a34a');
      await loadTup();

      accent.reset();
      TestBed.flushEffects();

      expect(accent.accent()).toBeNull();
      expect(accent.active()).toBe('#0b7285');
    });
  });
});
