import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTypeCard } from './type-card';

describe('GenericTypeCard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericTypeCard);
    fixture.componentRef.setInput('title', 'Desafío práctico');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    return { fixture, button };
  }

  it('should reflect the selected state in aria-pressed', () => {
    const { button } = setup({ selected: true });
    expect(button.getAttribute('aria-pressed')).toBe('true');
  });

  it('should render the default and custom action label', () => {
    expect(setup().button.textContent).toContain('Elegir');
    expect(setup({ actionLabel: 'Usar' }).button.textContent).toContain('Usar');
  });

  it('should emit picked on click unless disabled', () => {
    const { fixture, button } = setup();
    let picks = 0;
    fixture.componentInstance.picked.subscribe(() => picks++);
    button.click();
    expect(picks).toBe(1);

    const disabled = setup({ disabled: true });
    expect(disabled.button.disabled).toBe(true);
  });
});
