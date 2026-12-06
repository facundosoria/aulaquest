import { ChangeDetectionStrategy, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import {
  OrganizationBrandAccentClaims,
  OrganizationBrandAccentDirective,
} from './organization-brand-accent';

@Component({
  selector: 'app-branded-screen',
  hostDirectives: [OrganizationBrandAccentDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '',
})
class BrandedScreen {}

@Component({
  selector: 'app-plain-screen',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '',
})
class PlainScreen {}

describe('OrganizationBrandAccentClaims', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('is not active until a screen asks', () => {
    expect(TestBed.inject(OrganizationBrandAccentClaims).active()).toBe(false);
  });

  it('stays active while any of several screens still asks', () => {
    const claims = TestBed.inject(OrganizationBrandAccentClaims);

    const first = claims.claim();
    const second = claims.claim();
    expect(claims.active()).toBe(true);

    first();
    expect(claims.active()).toBe(true);

    second();
    expect(claims.active()).toBe(false);
  });

  it('counts a release only once', () => {
    const claims = TestBed.inject(OrganizationBrandAccentClaims);
    const first = claims.claim();
    claims.claim();

    first();
    first();

    expect(claims.active()).toBe(true);
  });
});

describe('OrganizationBrandAccentDirective', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('makes a screen ask for the organization colour while it is on display', () => {
    const claims = TestBed.inject(OrganizationBrandAccentClaims);

    const fixture = TestBed.createComponent(BrandedScreen);
    fixture.detectChanges();
    expect(claims.active()).toBe(true);

    fixture.destroy();
    expect(claims.active()).toBe(false);
  });

  it('leaves a screen without the directive out of it', () => {
    const claims = TestBed.inject(OrganizationBrandAccentClaims);

    const fixture = TestBed.createComponent(PlainScreen);
    fixture.detectChanges();

    expect(claims.active()).toBe(false);
  });
});
