import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { DesktopViewportService } from '../../services/desktop-viewport.service';
import { DesktopOnlyOutletComponent } from './desktop-only-outlet.component';

@Component({ template: '<canvas class="scene"></canvas>' })
class SceneStubComponent {}

describe('DesktopOnlyOutletComponent', () => {
  const isDesktop = signal(true);

  beforeEach(() => {
    isDesktop.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: DesktopViewportService, useValue: { isDesktop } },
        provideRouter(
          [
            {
              path: 'own-gate',
              component: DesktopOnlyOutletComponent,
              children: [{ path: '', component: SceneStubComponent }],
            },
            {
              path: 'shell-gate',
              component: DesktopOnlyOutletComponent,
              data: { gateInParent: true },
              children: [{ path: '', component: SceneStubComponent }],
            },
          ],
          withComponentInputBinding(),
        ),
      ],
    });
  });

  it('shows the 3D view on a desktop', async () => {
    const harness = await RouterTestingHarness.create('/own-gate');

    expect(harness.routeNativeElement?.querySelector('.scene')).not.toBeNull();
    expect(harness.routeNativeElement?.querySelector('app-desktop-gate')).toBeNull();
  });

  it('does not create the 3D view on a phone and explains why', async () => {
    isDesktop.set(false);

    const harness = await RouterTestingHarness.create('/own-gate');

    expect(harness.routeNativeElement?.querySelector('.scene')).toBeNull();
    expect(harness.routeNativeElement?.querySelector('app-desktop-gate')).not.toBeNull();
  });

  it('leaves the notice to the parent when the route says so', async () => {
    isDesktop.set(false);

    const harness = await RouterTestingHarness.create('/shell-gate');

    expect(harness.routeNativeElement?.querySelector('.scene')).toBeNull();
    expect(harness.routeNativeElement?.querySelector('app-desktop-gate')).toBeNull();
  });

  it('destroys a running 3D view when the window gets too small', async () => {
    const harness = await RouterTestingHarness.create('/own-gate');

    isDesktop.set(false);
    await harness.fixture.whenStable();

    expect(harness.routeNativeElement?.querySelector('.scene')).toBeNull();
  });

  it('restores the 3D view when the window grows back', async () => {
    isDesktop.set(false);
    const harness = await RouterTestingHarness.create('/own-gate');

    isDesktop.set(true);
    await harness.fixture.whenStable();

    expect(harness.routeNativeElement?.querySelector('.scene')).not.toBeNull();
  });
});
