import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../i18n';
import { provideFakeI18n } from '../i18n/i18n-testing';
import { GoogleButtonComponent } from './google-button.component';
import { GoogleIdentityService } from './google-identity.service';

describe('GoogleButtonComponent', () => {
  let fixture: ComponentFixture<GoogleButtonComponent>;

  function create(google: Partial<GoogleIdentityService>): HTMLElement {
    TestBed.configureTestingModule({
      imports: [GoogleButtonComponent],
      providers: [provideFakeI18n(), { provide: GoogleIdentityService, useValue: google }],
    });
    fixture = TestBed.createComponent(GoogleButtonComponent);
    fixture.componentRef.setInput('label', 'Vincular Google');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('shows a stand-in button with the label when Google is not configured', () => {
    const render = vi.fn();
    const host = create({ configured: false, render });
    expect(host.textContent).toContain('Vincular Google');
    expect(render).not.toHaveBeenCalled();
  });

  it('draws the Google logo inside the stand-in button without blocking clicks', () => {
    const host = create({ configured: false });
    const badge = host.querySelector<HTMLElement>('generic-button .badge');

    expect(badge).not.toBeNull();
    expect(badge?.getAttribute('aria-hidden')).toBe('true');
    expect(badge?.querySelectorAll('svg path').length).toBe(4);
    expect(getComputedStyle(badge!).pointerEvents).toBe('none');
  });

  it('pressing the stand-in button only reports that Google is not available', () => {
    const host = create({ configured: false });
    const unavailable = vi.fn();
    const credential = vi.fn();
    fixture.componentInstance.unavailable.subscribe(unavailable);
    fixture.componentInstance.credential.subscribe(credential);
    host.querySelector('button')?.click();
    expect(unavailable).toHaveBeenCalledTimes(1);
    expect(credential).not.toHaveBeenCalled();
  });

  it("draws Google's own button over ours when configured and forwards the token", async () => {
    let callback: (value: string) => void = () => undefined;
    const render = vi.fn((_host: HTMLElement, _text: string, onCredential: (v: string) => void) => {
      callback = onCredential;
      return Promise.resolve();
    });
    const host = create({ configured: true, render });
    await fixture.whenStable();
    fixture.detectChanges();
    const received = vi.fn();
    fixture.componentInstance.credential.subscribe(received);

    expect(render).toHaveBeenCalledWith(
      expect.any(HTMLElement),
      'continue_with',
      expect.any(Function),
      'es',
    );
    expect(host.querySelector('.face')?.hasAttribute('inert')).toBe(true);
    expect(host.querySelector('.host')?.classList.contains('ready')).toBe(true);
    callback('google-token');
    expect(received).toHaveBeenCalledWith('google-token');
  });

  it('draws the Google button again in the new language when the person switches it', async () => {
    const render = vi.fn(() => Promise.resolve());
    create({ configured: true, render });
    await fixture.whenStable();
    expect(render).toHaveBeenCalledTimes(1);

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(render).toHaveBeenCalledTimes(2);
    expect(render).toHaveBeenLastCalledWith(
      expect.any(HTMLElement),
      'continue_with',
      expect.any(Function),
      'en',
    );
  });

  describe("name of Google's own button", () => {
    function googleButton(host: HTMLElement): HTMLElement | null {
      return host.querySelector<HTMLElement>('.host [role="button"]');
    }

    // Google paints its own text, in the language of the account: here, Spanish.
    function paint(target: HTMLElement): void {
      const button = document.createElement('div');
      button.setAttribute('role', 'button');
      button.textContent = 'Continuar con Google';
      target.replaceChildren(button);
    }

    it('gives it the label of the app, not the text Google wrote', async () => {
      const render = vi.fn((target: HTMLElement) => {
        paint(target);
        return Promise.resolve();
      });
      const host = create({ configured: true, render });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(googleButton(host)?.getAttribute('aria-label')).toBe('Vincular Google');
    });

    it('names it again when Google draws its button anew', async () => {
      let target: HTMLElement | null = null;
      const render = vi.fn((hostElement: HTMLElement) => {
        target = hostElement;
        paint(hostElement);
        return Promise.resolve();
      });
      const host = create({ configured: true, render });
      await fixture.whenStable();

      paint(target!);
      await Promise.resolve();

      expect(googleButton(host)?.getAttribute('aria-label')).toBe('Vincular Google');
    });

    it('follows the label when it changes', async () => {
      const render = vi.fn((target: HTMLElement) => {
        paint(target);
        return Promise.resolve();
      });
      const host = create({ configured: true, render });
      await fixture.whenStable();

      fixture.componentRef.setInput('label', 'Link Google');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(googleButton(host)?.getAttribute('aria-label')).toBe('Link Google');
    });
  });

  it("marks Google's overlay as busy so it stops taking clicks while a request is running", async () => {
    const host = create({ configured: true, render: () => Promise.resolve() });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.querySelector('.host')?.classList.contains('busy')).toBe(false);

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(host.querySelector('.host')?.classList.contains('busy')).toBe(true);
  });

  it('keeps the stand-in button when Google cannot be loaded', async () => {
    const render = vi.fn(() => Promise.reject(new Error('offline')));
    const host = create({ configured: true, render });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(host.textContent).toContain('Vincular Google');
    expect(host.querySelector('.face')?.hasAttribute('inert')).toBe(false);
  });
});
