import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by the test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import type { ChannelPresenceCount } from '../../data-access/presence.models';
import { PresenceOnlineCountComponent } from './presence-online-count.component';

describe('PresenceOnlineCountComponent', () => {
  let fixture: ComponentFixture<PresenceOnlineCountComponent>;

  function create(count: ChannelPresenceCount): void {
    fixture = TestBed.createComponent(PresenceOnlineCountComponent);
    fixture.componentRef.setInput('count', count);
    fixture.detectChanges();
  }

  function line(): Element | null {
    return elementOf(fixture).querySelector('.online-count');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  // ── available:false shows nothing at all ───────────────────────────────────
  //
  // `available: false` means the backend could not determine the count: the
  // viewer may not be allowed to see it, or the presence store could not be
  // read. "0 personas en línea" would state something that is not known.

  describe('when the count is unavailable', () => {
    it('renders no line', () => {
      create({ available: false });
      expect(line()).toBeNull();
    });

    it('never falls back to "0 personas en línea"', () => {
      create({ available: false });
      expect(textOf(fixture)).not.toContain('0');
      expect(textOf(fixture).trim()).toBe('');
    });

    it('is the default, so a component with no count set shows nothing', () => {
      fixture = TestBed.createComponent(PresenceOnlineCountComponent);
      fixture.detectChanges();
      expect(line()).toBeNull();
    });
  });

  // ── available counts ───────────────────────────────────────────────────────

  describe('when the count is available', () => {
    it('states a plural count as a sentence, not a bare number', () => {
      create({ available: true, online: 3 });
      expect(textOf(fixture)).toContain('3 personas en línea');
    });

    it('states a count of one in the singular', () => {
      create({ available: true, online: 1 });
      expect(textOf(fixture)).toContain('1 persona en línea');
      expect(textOf(fixture)).not.toContain('1 personas');
    });

    it('states an available zero, which is a real answer and not an unknown one', () => {
      create({ available: true, online: 0 });
      expect(line()).not.toBeNull();
      expect(textOf(fixture)).toContain('Nadie en línea');
    });

    it('distinguishes an available zero from an unavailable count', () => {
      create({ available: true, online: 0 });
      const zero = line();
      create({ available: false });
      expect(zero).not.toBeNull();
      expect(line()).toBeNull();
    });
  });

  // ── Accessibility ───────────────────────────────────────────────────────────

  describe('accessibility', () => {
    it('announces a change politely, without stealing focus', () => {
      create({ available: true, online: 2 });
      expect(line()?.getAttribute('aria-live')).toBe('polite');
    });

    it('reads as a full sentence, so the number is never announced on its own', () => {
      create({ available: true, online: 7 });
      expect(line()?.textContent?.trim()).toBe('7 personas en línea');
    });

    it('takes its text from the dictionary, with no hardcoded string in the template', () => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [provideSpanishI18n({ 'chat.presence.count.many': '{{ count }} conectadas' })],
      });
      create({ available: true, online: 4 });
      expect(textOf(fixture)).toContain('4 conectadas');
    });
  });
});
