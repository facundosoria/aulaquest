import '@angular/compiler';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';

import { GenericIcon } from '@2026-p4-fe/ui';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NotificationMuteService } from '../../data-access/notification-mute.service';
import { NotificationMuteComponent } from './notification-mute.component';

describe('NotificationMuteComponent', () => {
  let fixture: ComponentFixture<NotificationMuteComponent>;
  const muted = signal(false);
  const muteService = {
    isMuted: vi.fn(() => muted()),
    toggle: vi.fn(() => muted.update(value => !value)),
  };

  beforeEach(async () => {
    muted.set(false);
    muteService.toggle.mockClear();
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [NotificationMuteComponent],
      providers: [
        provideSpanishI18n(),
        { provide: NotificationMuteService, useValue: muteService },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(NotificationMuteComponent);
    fixture.componentRef.setInput('category', 'GRADES');
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  function icon(): GenericIcon {
    return fixture.debugElement.query(By.directive(GenericIcon)).componentInstance as GenericIcon;
  }

  function button(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector('button')!;
  }

  it('shows the kit speaker with sound bars while the category plays its sound', () => {
    expect(icon().name()).toBe('volume-high');
    expect(button().getAttribute('aria-pressed')).toBe('false');
  });

  it('shows the muted speaker once the category is silenced', () => {
    button().click();
    fixture.detectChanges();

    expect(muteService.toggle).toHaveBeenCalledWith('GRADES');
    expect(icon().name()).toBe('volume-off');
    expect(button().getAttribute('aria-pressed')).toBe('true');
  });

  it('keeps the icon decorative, so the button label is the only name read out', () => {
    expect(icon().label()).toBe('');
    expect(button().getAttribute('aria-label')).toBeTruthy();
  });
});
