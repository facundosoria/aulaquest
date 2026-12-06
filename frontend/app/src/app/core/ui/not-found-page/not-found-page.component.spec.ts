import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { afterEach, describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../i18n/i18n-testing';
import { MascotVisibilityService } from '../../mascot/mascot-visibility.service';
import type { MascotKind } from '../../mascot/mascot.models';
import { NotFoundPageComponent } from './not-found-page.component';

describe('NotFoundPageComponent', () => {
  afterEach(() => TestBed.resetTestingModule());

  function configure(mascot: MascotKind = 'NONE'): void {
    TestBed.configureTestingModule({
      imports: [NotFoundPageComponent],
      providers: [
        provideRouter([]),
        provideFakeI18n(),
        { provide: MascotVisibilityService, useValue: { currentMascot: signal(mascot) } },
      ],
    });
  }

  it('explains the page does not exist and offers a way back to the dashboard', async () => {
    configure();
    const fixture = TestBed.createComponent(NotFoundPageComponent);
    await fixture.whenStable();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('errors.notFound.title');
    expect(element.querySelector('a')?.getAttribute('href')).toBe('/dashboard');
  });

  it('shows the mascot when the current context has one', async () => {
    configure('ROBOT');
    const fixture = TestBed.createComponent(NotFoundPageComponent);
    await fixture.whenStable();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.not-found-mascot app-platform-mascot')).not.toBeNull();
  });

  it('leaves no empty mascot block when there is none', async () => {
    configure('NONE');
    const fixture = TestBed.createComponent(NotFoundPageComponent);
    await fixture.whenStable();

    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('.not-found-mascot')).toBeNull();
    expect(element.querySelector('app-platform-mascot')).toBeNull();
  });
});
