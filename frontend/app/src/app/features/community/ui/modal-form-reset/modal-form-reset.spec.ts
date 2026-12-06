import { Component, input, model, signal } from '@angular/core';
import { TestBed, type ComponentFixture } from '@angular/core/testing';

import { resetFormOnOpenChange } from './modal-form-reset';

@Component({ selector: 'app-reset-probe', template: '' })
class ProbeComponent {
  readonly open = model(false);
  readonly busy = input(false);
  readonly resets = signal(0);

  constructor() {
    resetFormOnOpenChange(this.open, () => this.resets.update(count => count + 1), this.busy);
  }
}

describe('resetFormOnOpenChange', () => {
  function create(): ComponentFixture<ProbeComponent> {
    const fixture = TestBed.createComponent(ProbeComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('resets when the dialog opens and when it closes', () => {
    const fixture = create();
    const start = fixture.componentInstance.resets();

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    expect(fixture.componentInstance.resets()).toBe(start + 1);

    fixture.componentInstance.open.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.resets()).toBe(start + 2);
  });

  it('does not reset on close while busy, but does on the next opening', () => {
    const fixture = create();
    fixture.componentInstance.open.set(true);
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    const before = fixture.componentInstance.resets();

    fixture.componentInstance.open.set(false);
    fixture.detectChanges();
    expect(fixture.componentInstance.resets()).toBe(before);

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    expect(fixture.componentInstance.resets()).toBe(before + 1);
  });

  it('does not loop when busy changes without an open change', () => {
    const fixture = create();
    const before = fixture.componentInstance.resets();

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('busy', false);
    fixture.detectChanges();

    expect(fixture.componentInstance.resets()).toBe(before);
  });
});
