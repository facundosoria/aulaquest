import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericFormField } from './form-field';

@Component({
  imports: [GenericFormField],
  template: `
    <generic-form-field [label]="label()" [hint]="hint()" [error]="error()" [required]="required()">
      <input type="text" aria-describedby="ext" />
    </generic-form-field>
  `,
})
class Host {
  readonly label = signal('Email');
  readonly hint = signal('');
  readonly error = signal('');
  readonly required = signal(false);
}

describe('GenericFormField', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const input = () => el.querySelector('input') as HTMLInputElement;
    return { fixture, el, input, host: fixture.componentInstance };
  }

  async function settle(fixture: { detectChanges(): void; whenStable(): Promise<unknown> }) {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('points the label at the projected control', async () => {
    const { fixture, el, input } = setup();
    await settle(fixture);
    const label = el.querySelector('label') as HTMLLabelElement;
    expect(input().id).toBeTruthy();
    expect(label.getAttribute('for')).toBe(input().id);
    expect(label.textContent).toContain('Email');
  });

  it('links hint and error through aria-describedby, keeping foreign ids', async () => {
    const { fixture, el, input, host } = setup();
    host.hint.set('We never share it');
    host.error.set('Required');
    await settle(fixture);
    const tokens = input().getAttribute('aria-describedby')?.split(' ');
    const hintId = el.querySelector('.tpi-hint')?.id;
    const errorId = el.querySelector('.tpi-err')?.id;
    expect(tokens).toEqual(['ext', errorId, hintId]);
  });

  it('removes its own ids and keeps the foreign one when the messages go away', async () => {
    const { fixture, input, host } = setup();
    host.error.set('Bad');
    await settle(fixture);
    host.error.set('');
    await settle(fixture);
    expect(input().getAttribute('aria-describedby')).toBe('ext');
  });

  it('sets aria-invalid only while there is an error', async () => {
    const { fixture, input, host } = setup();
    expect(input().hasAttribute('aria-invalid')).toBe(false);
    host.error.set('Bad');
    await settle(fixture);
    expect(input().getAttribute('aria-invalid')).toBe('true');
    host.error.set('');
    await settle(fixture);
    expect(input().hasAttribute('aria-invalid')).toBe(false);
  });

  it('marks the label and the control as required', async () => {
    const { fixture, el, input, host } = setup();
    host.required.set(true);
    await settle(fixture);
    expect(el.querySelector('label')?.classList).toContain('tpi-req');
    expect(input().getAttribute('aria-required')).toBe('true');
  });

  it('announces messages in a polite live region', () => {
    const { el } = setup();
    expect(el.querySelector('.tpi-messages')?.getAttribute('aria-live')).toBe('polite');
  });

  it('omits the label when none is given', () => {
    const { fixture, el, host } = setup();
    host.label.set('');
    fixture.detectChanges();
    expect(el.querySelector('label')).toBeNull();
  });
});
