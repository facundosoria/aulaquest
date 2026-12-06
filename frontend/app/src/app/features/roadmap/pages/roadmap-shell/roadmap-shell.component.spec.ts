import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { DesktopViewportService } from '../../../../core/services/desktop-viewport.service';
import { RoadmapShellComponent } from './roadmap-shell.component';

describe('RoadmapShellComponent', () => {
  const isDesktop = signal(true);

  beforeEach(async () => {
    isDesktop.set(true);
    await TestBed.configureTestingModule({
      imports: [RoadmapShellComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: DesktopViewportService, useValue: { isDesktop } },
      ],
    }).compileComponents();
  });

  describe('desktop gate', () => {
    it('does not show the notice on a desktop', async () => {
      const fixture = TestBed.createComponent(RoadmapShellComponent);
      await fixture.whenStable();

      expect((fixture.nativeElement as HTMLElement).querySelector('app-desktop-gate')).toBeNull();
    });

    it('shows the notice on a phone, a tablet or a small window', async () => {
      isDesktop.set(false);
      const fixture = TestBed.createComponent(RoadmapShellComponent);
      await fixture.whenStable();

      expect(
        (fixture.nativeElement as HTMLElement).querySelector('app-desktop-gate'),
      ).not.toBeNull();
    });

    it('keeps the routed page mounted, so a small window does not lose unsaved drafts', async () => {
      isDesktop.set(false);
      const fixture = TestBed.createComponent(RoadmapShellComponent);
      await fixture.whenStable();

      expect((fixture.nativeElement as HTMLElement).querySelector('router-outlet')).not.toBeNull();
    });
  });

  it('creates the shell', () => {
    const fixture = TestBed.createComponent(RoadmapShellComponent);
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('without a session it does not show the navbar', async () => {
    const fixture = TestBed.createComponent(RoadmapShellComponent);
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('header')).toBeNull();
  });
});
