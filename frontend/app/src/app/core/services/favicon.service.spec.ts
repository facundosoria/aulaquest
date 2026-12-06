// @vitest-environment jsdom
import '@angular/compiler';
import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { SystemSettingsService } from '../config/system-settings';
import { createSystemSettingsStub } from '../config/system-settings/system-settings.testing';
import { DEFAULT_FAVICON_ICO, DEFAULT_FAVICON_SVG, FaviconService } from './favicon.service';

describe('FaviconService', () => {
  let service: FaviconService;
  let documentRef: Document;
  let stubSettings: ReturnType<typeof createSystemSettingsStub>;

  beforeEach(() => {
    stubSettings = createSystemSettingsStub();

    TestBed.configureTestingModule({
      providers: [FaviconService, { provide: SystemSettingsService, useValue: stubSettings }],
    });

    documentRef = TestBed.inject(DOCUMENT);
    // Ensure clean link tags for the test
    documentRef.head.querySelectorAll("link[rel*='icon']").forEach(el => el.remove());

    const iconLink = documentRef.createElement('link');
    iconLink.rel = 'icon';
    iconLink.href = DEFAULT_FAVICON_SVG;
    documentRef.head.appendChild(iconLink);

    const altLink = documentRef.createElement('link');
    altLink.rel = 'alternate icon';
    altLink.href = DEFAULT_FAVICON_ICO;
    documentRef.head.appendChild(altLink);

    service = TestBed.inject(FaviconService);
  });

  afterEach(() => {
    documentRef.head.querySelectorAll("link[rel*='icon']").forEach(el => el.remove());
    TestBed.resetTestingModule();
  });

  it('initializes with the default institutional favicon', () => {
    const iconLink = documentRef.querySelector<HTMLLinkElement>("link[rel='icon']");
    expect(iconLink?.href).toContain(DEFAULT_FAVICON_SVG);
    expect(service.currentFavicon()).toBe(DEFAULT_FAVICON_SVG);
    expect(service.isCustom()).toBe(false);
  });

  it('updates the favicon dynamically when organizationFavicon is set', () => {
    const customFavicon = 'data:image/x-icon;base64,AAABAA==';
    stubSettings.settings.set({
      ...stubSettings.settings(),
      organizationFavicon: customFavicon,
    });
    TestBed.flushEffects();

    const iconLink = documentRef.querySelector<HTMLLinkElement>("link[rel='icon']");
    expect(iconLink?.href).toBe(customFavicon);
    expect(iconLink?.type).toBe('image/x-icon');
    expect(service.currentFavicon()).toBe(customFavicon);
    expect(service.isCustom()).toBe(true);
  });

  it('ignores organizationLogo when organizationFavicon is null', () => {
    const customLogo = 'data:image/png;base64,iVBORw0KGgo=';
    stubSettings.settings.set({
      ...stubSettings.settings(),
      organizationLogo: customLogo,
      organizationFavicon: null,
    });
    TestBed.flushEffects();

    const iconLink = documentRef.querySelector<HTMLLinkElement>("link[rel='icon']");
    expect(iconLink?.href).toContain(DEFAULT_FAVICON_SVG);
    expect(iconLink?.type).toBe('image/svg+xml');
    expect(service.currentFavicon()).toBe(DEFAULT_FAVICON_SVG);
    expect(service.isCustom()).toBe(false);
  });

  it('reverts to default favicon when both are removed', () => {
    const customFavicon = 'data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=';
    stubSettings.settings.set({
      ...stubSettings.settings(),
      organizationFavicon: customFavicon,
    });
    TestBed.flushEffects();
    expect(service.isCustom()).toBe(true);

    stubSettings.settings.set({
      ...stubSettings.settings(),
      organizationFavicon: null,
      organizationLogo: null,
    });
    TestBed.flushEffects();

    const iconLink = documentRef.querySelector<HTMLLinkElement>("link[rel='icon']");
    expect(iconLink?.href).toContain(DEFAULT_FAVICON_SVG);
    expect(iconLink?.type).toBe('image/svg+xml');
    expect(service.currentFavicon()).toBe(DEFAULT_FAVICON_SVG);
    expect(service.isCustom()).toBe(false);
  });

  it('creates the link elements in document head if not already present', () => {
    documentRef.head.querySelectorAll("link[rel*='icon']").forEach(el => el.remove());

    const customIco = 'data:image/x-icon;base64,AAABAA==';
    service.applyFavicon(customIco);

    const createdLink = documentRef.querySelector<HTMLLinkElement>("link[rel='icon']");
    expect(createdLink).not.toBeNull();
    expect(createdLink?.href).toBe(customIco);
  });
});
