// @vitest-environment jsdom
import '@angular/compiler';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Component, Signal, computed, inject, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { I18nParams, LangCode } from './i18n.models';
import { I18nPort } from './i18n.port';
import { TPipe } from './t.pipe';

const TEXTS: Record<LangCode, Record<string, string>> = {
  // `farewell` is missing in English on purpose: it is read from the default language (SYS-01).
  es: { 'navbar.home': 'Inicio', greeting: 'Hola {{ name }}', farewell: 'Chau' },
  en: { 'navbar.home': 'Home', greeting: 'Hello {{ name }}' },
  pt: { 'navbar.home': 'Início', greeting: 'Olá {{ name }}', farewell: 'Tchau' },
};

/** Per-language port so the spec can observe the text changing. */
class LangAwarePort extends I18nPort {
  private readonly current = signal<LangCode>('es');
  private readonly currentDefault = signal<LangCode>('es');
  readonly lang = this.current.asReadonly();
  readonly defaultLang = this.currentDefault.asReadonly();
  readonly availableLangs: readonly LangCode[] = ['es', 'en', 'pt'];

  setLang(lang: LangCode): Promise<void> {
    this.current.set(lang);
    return Promise.resolve();
  }

  setDefaultLang(lang: LangCode): Promise<void> {
    this.currentDefault.set(lang);
    return Promise.resolve();
  }

  t(key: string, params?: I18nParams): string {
    const name = String(params?.['name'] ?? '');
    return (TEXTS[this.current()][key] ?? TEXTS[this.currentDefault()][key] ?? key).replace(
      '{{ name }}',
      name,
    );
  }

  translate(key: string, params?: I18nParams): Signal<string> {
    return computed(() => this.t(key, params));
  }

  has(key: string): boolean {
    return key in TEXTS[this.current()] || key in TEXTS[this.currentDefault()];
  }
}

@Component({
  selector: 'app-t-host',
  standalone: true,
  imports: [TPipe],
  template: `
    <span>{{ 'navbar.home' | t }}</span>
    <b>{{ 'greeting' | t: { name: 'Ana' } }}</b>
    <i>{{ 'farewell' | t }}</i>
  `,
})
class HostComponent {
  readonly i18n = inject(I18nPort);
}

describe('TPipe', () => {
  it('translates keys with params and refreshes when the language changes', async () => {
    TestBed.configureTestingModule({
      providers: [{ provide: I18nPort, useClass: LangAwarePort }],
    });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('span')?.textContent).toBe('Inicio');
    expect(el.querySelector('b')?.textContent).toBe('Hola Ana');

    await fixture.componentInstance.i18n.setLang('en');
    await fixture.whenStable();

    expect(el.querySelector('span')?.textContent).toBe('Home');
    expect(el.querySelector('b')?.textContent).toBe('Hello Ana');
  });

  it('refreshes a missing key when the default language (SYS-01) changes, with the same active language', async () => {
    // GIVEN: English active, so `farewell` comes from the default language, Spanish
    TestBed.configureTestingModule({
      providers: [{ provide: I18nPort, useClass: LangAwarePort }],
    });
    const fixture = TestBed.createComponent(HostComponent);
    const i18n = fixture.componentInstance.i18n;
    await i18n.setLang('en');
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('i')?.textContent).toBe('Chau');

    // WHEN: SYS-01 changes to Portuguese
    await i18n.setDefaultLang('pt');
    await fixture.whenStable();

    // THEN: the template follows the new fallback while English stays active
    expect(i18n.lang()).toBe('en');
    expect(el.querySelector('span')?.textContent).toBe('Home');
    expect(el.querySelector('i')?.textContent).toBe('Tchau');
  });
});
