import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ToggleSwitchComponent } from './toggle-switch.component';

@Component({
  imports: [ToggleSwitchComponent],
  template: `
    <app-toggle-switch [label]="'Modo clásico'" [(checked)]="on" />
  `,
})
class HostComponent {
  readonly on = signal(false);
}

describe('ToggleSwitchComponent (HU74)', () => {
  let fixture: ComponentFixture<HostComponent>;
  const button = (): HTMLButtonElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')!;

  beforeEach(() => {
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
  });

  it('is a switch with an accessible name and its state', () => {
    expect(button().getAttribute('role')).toBe('switch');
    expect(button().getAttribute('aria-label')).toBe('Modo clásico');
    expect(button().getAttribute('aria-checked')).toBe('false');
  });

  it('flips on click and reports it to the parent', () => {
    button().click();
    fixture.detectChanges();

    expect(fixture.componentInstance.on()).toBe(true);
    expect(button().getAttribute('aria-checked')).toBe('true');

    button().click();
    fixture.detectChanges();
    expect(button().getAttribute('aria-checked')).toBe('false');
  });

  it('is a native button, so the keyboard reaches it', () => {
    expect(button().tagName).toBe('BUTTON');
    expect(button().tabIndex).toBe(0);
  });
});
