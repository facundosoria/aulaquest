import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericPopover } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { EvidenceEventHelpComponent } from './evidence-event-help.component';

describe('EvidenceEventHelpComponent', () => {
  let fixture: ComponentFixture<EvidenceEventHelpComponent>;
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceEventHelpComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(EvidenceEventHelpComponent);
    fixture.componentRef.setInput('type', 'APP_FOCUS_LOST');
    fixture.componentRef.setInput('helpId', 'focus-help');
    fixture.detectChanges();
  });

  it('supports touch/click, Escape, associated explanation and retained keyboard focus', () => {
    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector('button')!;
    expect(button.getAttribute('aria-label')).toBe('Información: La aplicación perdió el foco');
    expect(root.querySelector('p')).toBeNull();
    button.focus();
    button.click();
    fixture.detectChanges();
    expect(button.getAttribute('aria-expanded')).toBe('true');
    const help = document.querySelector('#focus-help')!;
    expect(help.textContent).toContain('No identifica otra aplicación');
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(document.querySelector('#focus-help')).toBeNull();
    expect(document.activeElement).toBe(button);
    expect(button.querySelector('button,a')).toBeNull();
  });

  it('updates its label reactively and falls back without raw future codes', async () => {
    await TestBed.inject(I18nPort).setLang('en');
    fixture.componentRef.setInput('type', 'UNKNOWN_FUTURE');
    fixture.detectChanges();
    expect(fixture.componentInstance.name()).not.toContain('UNKNOWN_FUTURE');
    expect(fixture.componentInstance.help()).not.toContain('evidencePanel.');
  });

  it('centers contextual help on its trigger and keeps a safe viewport margin', () => {
    const popover = fixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.alignment()).toBe('center');
    expect(popover.viewportMargin()).toBe(24);
    expect(popover.gap()).toBe(10);
  });
});
