import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { connectListboxPopup } from './listbox-popup';

@Component({
  selector: 'generic-test-listbox-popup',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<button (click)="open.set(!open())">Toggle</button>
    @if (open()) {
      <div id="test-popup-option">Option</div>
    }`,
  host: { '(focusout)': 'onFocusout($event)' },
})
class PopupHost {
  readonly open = signal(false);
  readonly onFocusout = connectListboxPopup(
    this.open,
    computed(() => 'test-popup-option'),
    () => this.open.set(false),
  );
}

describe('connectListboxPopup', () => {
  it('registers only while open and removes document listeners on close and destroy', () => {
    const add = vi.spyOn(document, 'addEventListener');
    const remove = vi.spyOn(document, 'removeEventListener');
    const fixture = TestBed.createComponent(PopupHost);
    fixture.detectChanges();
    const listeners = () =>
      add.mock.calls.filter(([name]) => name === 'pointerdown' || name === 'click');
    const baseline = listeners().length;
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    trigger.click();
    fixture.detectChanges();
    const registered = listeners().slice(baseline);
    expect(registered.map(([name]) => name)).toEqual(['pointerdown']);
    trigger.click();
    fixture.detectChanges();
    for (const [name, listener] of registered)
      expect(remove.mock.calls.some(call => call[0] === name && call[1] === listener)).toBe(true);
    trigger.click();
    fixture.detectChanges();
    const final = listeners().slice(-1);
    fixture.destroy();
    for (const [name, listener] of final)
      expect(remove.mock.calls.some(call => call[0] === name && call[1] === listener)).toBe(true);
    add.mockRestore();
    remove.mockRestore();
  });
});
