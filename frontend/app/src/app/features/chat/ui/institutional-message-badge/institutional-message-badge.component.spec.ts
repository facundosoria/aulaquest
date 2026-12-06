import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InstitutionalMessageBadgeComponent } from './institutional-message-badge.component';

describe('InstitutionalMessageBadgeComponent', () => {
  let fixture: ComponentFixture<InstitutionalMessageBadgeComponent>;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [InstitutionalMessageBadgeComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(InstitutionalMessageBadgeComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('shows the label and exposes an accessible name', () => {
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('Mensaje Institucional Docente');
    expect(element.querySelector('generic-badge')?.getAttribute('aria-label')).toBe(
      'Mensaje institucional enviado por el docente',
    );
  });
});
