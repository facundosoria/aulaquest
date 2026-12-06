import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';
import { GenericFocusTrap } from './focus-trap';

@Component({
  imports: [GenericFocusTrap],
  template: `
    <button id="outside" type="button">Outside</button>
    @if (present()) {
      <div id="trap" [genericFocusTrap]="enabled()" [genericFocusTrapAutoFocus]="autoFocus()">
        <button id="first" type="button">First</button>
        <button id="skipped" type="button" tabindex="-1">Skipped</button>
        <button id="disabled" type="button" disabled>Disabled</button>
        <button id="css-hidden" type="button" style="display: none">Hidden</button>
        <div style="visibility: hidden">
          <button id="invisible" type="button">Invisible</button>
        </div>
        <fieldset disabled><button id="in-fieldset" type="button">Fieldset</button></fieldset>
        <button id="last" type="button">Last</button>
      </div>
    }
  `,
})
class Host {
  readonly present = signal(true);
  readonly enabled = signal(true);
  readonly autoFocus = signal(true);
}

@Component({
  imports: [GenericFocusTrap],
  template: `<div id="empty" genericFocusTrap><span>No controls</span></div>`,
})
class EmptyHost {}

function tab(target: Element, shiftKey = false): KeyboardEvent {
  const event = new KeyboardEvent('keydown', {
    key: 'Tab',
    shiftKey,
    bubbles: true,
    cancelable: true,
  });
  target.dispatchEvent(event);
  return event;
}

describe('GenericFocusTrap', () => {
  function setup(before?: () => void) {
    const fixture = TestBed.createComponent(Host);
    const el = fixture.nativeElement as HTMLElement;
    document.body.appendChild(el);
    el.querySelector<HTMLElement>('#outside')?.focus();
    before?.();
    fixture.detectChanges();
    return { fixture, el, host: fixture.componentInstance };
  }
  const byId = (el: HTMLElement, id: string) =>
    el.querySelector<HTMLElement>('#' + id) as HTMLElement;

  it('skips elements hidden by CSS and inside disabled fieldsets', () => {
    const { fixture } = setup();
    const trap = fixture.debugElement
      .query(By.directive(GenericFocusTrap))
      .injector.get(GenericFocusTrap);
    expect(trap.tabbables().map(el => el.id)).toEqual(['first', 'last']);
  });

  it('moves focus to the first tabbable element on enable', () => {
    const { el } = setup();
    expect(document.activeElement).toBe(byId(el, 'first'));
  });

  it('does not steal focus when autoFocus is off', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.autoFocus.set(false);
    const el = fixture.nativeElement as HTMLElement;
    document.body.appendChild(el);
    fixture.detectChanges();
    expect(el.contains(document.activeElement)).toBe(false);
  });

  it('wraps Tab from the last to the first element', () => {
    const { el } = setup();
    byId(el, 'last').focus();
    const event = tab(byId(el, 'last'));
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(byId(el, 'first'));
  });

  it('wraps Shift+Tab from the first to the last element', () => {
    const { el } = setup();
    byId(el, 'first').focus();
    const event = tab(byId(el, 'first'), true);
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(byId(el, 'last'));
  });

  it('leaves Tab alone in the middle of the trap', () => {
    const { el } = setup();
    byId(el, 'first').focus();
    expect(tab(byId(el, 'first')).defaultPrevented).toBe(false);
  });

  it('ignores other keys and a disabled trap', () => {
    const { fixture, el, host } = setup();
    byId(el, 'last').focus();
    byId(el, 'last').dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }));
    host.enabled.set(false);
    fixture.detectChanges();
    expect(tab(byId(el, 'last')).defaultPrevented).toBe(false);
  });

  it('restores focus when the trap turns off', () => {
    const { fixture, el, host } = setup();
    host.enabled.set(false);
    fixture.detectChanges();
    expect(document.activeElement).toBe(byId(el, 'outside'));
  });

  it('restores focus when the host is destroyed', () => {
    const { fixture, el, host } = setup();
    host.present.set(false);
    fixture.detectChanges();
    expect(document.activeElement).toBe(byId(el, 'outside'));
  });

  it('focuses the host itself when there is nothing focusable', () => {
    const fixture = TestBed.createComponent(EmptyHost);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    const host = fixture.nativeElement.querySelector('#empty') as HTMLElement;
    expect(host.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(host);
    expect(tab(host).defaultPrevented).toBe(true);
  });
});
