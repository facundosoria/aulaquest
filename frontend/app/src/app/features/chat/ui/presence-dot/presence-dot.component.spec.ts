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
import type { PresenceStatus } from '../../data-access/presence.models';
import { PresenceDotComponent } from './presence-dot.component';

describe('PresenceDotComponent', () => {
  let fixture: ComponentFixture<PresenceDotComponent>;

  function create(status: PresenceStatus, showLabel = false): void {
    fixture = TestBed.createComponent(PresenceDotComponent);
    fixture.componentRef.setInput('status', status);
    fixture.componentRef.setInput('showLabel', showLabel);
    fixture.detectChanges();
  }

  function dot(): Element | null {
    return elementOf(fixture).querySelector('.presence-dot-mark');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  // ── UNKNOWN shows nothing at all ────────────────────────────────────────────
  //
  // UNKNOWN means the presence could not be determined: either the viewer is
  // not allowed to see it, or the presence store could not be read. Painting a
  // grey dot there would tell the user the person is away, which is not known.

  describe('UNKNOWN', () => {
    it('renders no indicator at all', () => {
      create('UNKNOWN');
      expect(elementOf(fixture).querySelector('.presence')).toBeNull();
    });

    it('renders no dot, neither green nor grey', () => {
      create('UNKNOWN');
      expect(dot()).toBeNull();
    });

    it('renders no state text, so nothing is announced either', () => {
      create('UNKNOWN');
      expect(textOf(fixture).trim()).toBe('');
    });

    it('renders no indicator even when the label was asked for', () => {
      create('UNKNOWN', true);
      expect(elementOf(fixture).querySelector('.presence')).toBeNull();
    });

    it('is the default, so a component with no status set shows nothing', () => {
      fixture = TestBed.createComponent(PresenceDotComponent);
      fixture.detectChanges();
      expect(elementOf(fixture).querySelector('.presence')).toBeNull();
    });
  });

  // ── ONLINE ──────────────────────────────────────────────────────────────────

  describe('ONLINE', () => {
    it('renders the dot', () => {
      create('ONLINE');
      expect(dot()).not.toBeNull();
    });

    it('marks the indicator as online', () => {
      create('ONLINE');
      const indicator = elementOf(fixture).querySelector('.presence');
      expect(indicator?.classList.contains('presence-online')).toBe(true);
      expect(indicator?.classList.contains('presence-offline')).toBe(false);
    });
  });

  // ── OFFLINE: a state of its own, not the same as UNKNOWN ───────────────────

  describe('OFFLINE', () => {
    it('renders the dot', () => {
      create('OFFLINE');
      expect(dot()).not.toBeNull();
    });

    it('marks the indicator as offline', () => {
      create('OFFLINE');
      const indicator = elementOf(fixture).querySelector('.presence');
      expect(indicator?.classList.contains('presence-offline')).toBe(true);
      expect(indicator?.classList.contains('presence-online')).toBe(false);
    });

    it('is distinguished from UNKNOWN: it shows an indicator where UNKNOWN shows none', () => {
      create('OFFLINE');
      const offline = elementOf(fixture).querySelector('.presence');
      create('UNKNOWN');
      const unknown = elementOf(fixture).querySelector('.presence');
      expect(offline).not.toBeNull();
      expect(unknown).toBeNull();
    });
  });

  // ── Accessibility ───────────────────────────────────────────────────────────

  describe('accessibility', () => {
    it('states "En línea" in text, so the meaning is not carried by colour alone', () => {
      create('ONLINE');
      expect(textOf(fixture)).toContain('En línea');
    });

    it('states "Desconectado" in text for the offline state', () => {
      create('OFFLINE');
      expect(textOf(fixture)).toContain('Desconectado');
    });

    it('hides the dot from screen readers, since the text carries the state', () => {
      create('ONLINE');
      expect(dot()?.getAttribute('aria-hidden')).toBe('true');
    });

    it('keeps the state text in the accessibility tree when it is visually hidden', () => {
      create('ONLINE');
      const label = elementOf(fixture).querySelector('.presence-label');
      expect(label?.classList.contains('presence-label-hidden')).toBe(true);
      expect(label?.getAttribute('aria-hidden')).toBeNull();
      expect(label?.textContent?.trim()).toBe('En línea');
    });

    it('shows the state text on screen when showLabel is set', () => {
      create('ONLINE', true);
      const label = elementOf(fixture).querySelector('.presence-label');
      expect(label?.classList.contains('presence-label-hidden')).toBe(false);
    });

    it('takes its text from the dictionary, with no hardcoded string in the template', () => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [provideSpanishI18n({ 'chat.presence.online': 'CONECTADA' })],
      });
      create('ONLINE');
      expect(textOf(fixture)).toContain('CONECTADA');
    });
  });
});
