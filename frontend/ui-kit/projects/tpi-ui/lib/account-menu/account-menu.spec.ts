import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAccountMenu } from './account-menu';

describe('GenericAccountMenu', () => {
  function setup() {
    const fixture = TestBed.createComponent(GenericAccountMenu);
    fixture.componentRef.setInput('user', {
      name: 'Ada Lovelace',
      role: 'Student',
      initials: 'AL',
    });
    fixture.detectChanges();
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    const panel = fixture.nativeElement.querySelector('.tpi-account-panel') as HTMLElement;
    return { fixture, trigger, panel };
  }

  it('labels the trigger and links it to the disclosure panel', () => {
    const { trigger, panel } = setup();
    expect(trigger.textContent).toContain('Ada Lovelace');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(trigger.getAttribute('aria-controls')).toBe(panel.id);
    expect(panel.hidden).toBe(true);
  });

  it('opens on click and restores focus when Escape closes it', () => {
    const { fixture, trigger, panel } = setup();
    trigger.click();
    fixture.detectChanges();
    expect(panel.hidden).toBe(false);
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(panel.hidden).toBe(true);
    expect(document.activeElement).toBe(trigger);
  });

  it('marks the host compact while keeping the name in the trigger', () => {
    const { fixture, trigger } = setup();
    expect((fixture.nativeElement as HTMLElement).classList).not.toContain('compact');
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).classList).toContain('compact');
    expect(trigger.textContent).toContain('Ada Lovelace');
  });

  it('draws a decorative chevron that is hidden from assistive technology', () => {
    const { trigger } = setup();
    const chevron = trigger.querySelector('.tpi-account-chevron');
    expect(chevron?.getAttribute('aria-hidden')).toBe('true');
  });

  it('closes on an outside pointer interaction', () => {
    const { fixture, trigger, panel } = setup();
    trigger.click();
    fixture.detectChanges();
    document.body.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    expect(panel.hidden).toBe(true);
  });

  it('closes when focus leaves the disclosure, such as tabbing out', () => {
    const { fixture, trigger, panel } = setup();
    trigger.click();
    fixture.detectChanges();
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: outside }));
    fixture.detectChanges();
    expect(panel.hidden).toBe(true);
    outside.remove();
  });

  it('stays open when focus moves between elements inside the disclosure', () => {
    const { fixture, trigger, panel } = setup();
    trigger.click();
    fixture.detectChanges();
    trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: panel }));
    fixture.detectChanges();
    expect(panel.hidden).toBe(false);
  });

  it('stays open on a focusout with no relatedTarget, such as a Safari/Firefox button mousedown', () => {
    const { fixture, trigger, panel } = setup();
    trigger.click();
    fixture.detectChanges();
    trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: null }));
    fixture.detectChanges();
    expect(panel.hidden).toBe(false);
  });
});
