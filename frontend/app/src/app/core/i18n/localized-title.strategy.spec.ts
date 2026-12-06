import { Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { Router, TitleStrategy, provideRouter } from '@angular/router';
import { afterEach, describe, expect, it } from 'vitest';

import { I18nPort } from './i18n.port';
import { FakeI18nPort, provideFakeI18n } from './i18n-testing';
import { LocalizedTitleStrategy } from './localized-title.strategy';

@Component({ selector: 'app-stub', template: '' })
class StubComponent {}

describe('LocalizedTitleStrategy', () => {
  afterEach(() => TestBed.resetTestingModule());

  function setup(): { router: Router; i18n: FakeI18nPort; title: Title } {
    // The document title of index.html, the one a screen without a title of its own shows.
    document.title = 'TPI 2026 - Plataforma Educativa';
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(),
        { provide: TitleStrategy, useExisting: LocalizedTitleStrategy },
        provideRouter([
          {
            path: 'profile',
            component: StubComponent,
            title: (): string => (inject(I18nPort).lang() === 'en' ? 'My profile' : 'Mi perfil'),
          },
          { path: 'plain', component: StubComponent, title: 'Fixed' },
          { path: 'untitled', component: StubComponent },
        ]),
      ],
    });
    return {
      router: TestBed.inject(Router),
      i18n: TestBed.inject(I18nPort) as FakeI18nPort,
      title: TestBed.inject(Title),
    };
  }

  it('sets the title of the route in the active language', async () => {
    const { router, title } = setup();
    await router.navigateByUrl('/profile');
    expect(title.getTitle()).toBe('Mi perfil');
  });

  it('writes the title again when the language changes, without navigating', async () => {
    const { router, i18n, title } = setup();
    await router.navigateByUrl('/profile');

    await i18n.setLang('en');
    TestBed.tick();

    expect(title.getTitle()).toBe('My profile');
  });

  it('goes back to the document title on a screen without one, not the previous screen title', async () => {
    const { router, title } = setup();
    await router.navigateByUrl('/profile');
    expect(title.getTitle()).toBe('Mi perfil');

    await router.navigateByUrl('/untitled');

    expect(title.getTitle()).toBe('TPI 2026 - Plataforma Educativa');
  });

  it('keeps the title a screen without one set itself when a navigation stays on it', async () => {
    const { router, title } = setup();
    await router.navigateByUrl('/untitled');
    // The screen names the tab itself, like the community thread with its post title.
    title.setTitle('Un post');

    await router.navigateByUrl('/untitled?tab=comments');

    expect(title.getTitle()).toBe('Un post');
  });

  it('keeps a static title when the language changes', async () => {
    const { router, i18n, title } = setup();
    await router.navigateByUrl('/plain');

    await i18n.setLang('en');
    TestBed.tick();

    expect(title.getTitle()).toBe('Fixed');
  });
});
