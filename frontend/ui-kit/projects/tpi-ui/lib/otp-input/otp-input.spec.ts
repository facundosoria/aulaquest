import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericOtpInput } from './otp-input';

describe('GenericOtpInput', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericOtpInput);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const boxes = () => [...fixture.nativeElement.querySelectorAll('input')] as HTMLInputElement[];
    return { fixture, boxes };
  }

  it('renders six labelled numeric fields by default', () => {
    const { fixture, boxes } = setup({ label: 'Verification code' });
    expect(fixture.nativeElement.querySelector('[role="group"]').getAttribute('aria-label')).toBe(
      'Verification code',
    );
    expect(boxes()).toHaveLength(6);
    expect(boxes()[0].getAttribute('autocomplete')).toBe('one-time-code');
    expect(boxes()[0].getAttribute('inputmode')).toBe('numeric');
    expect(boxes()[5].getAttribute('aria-label')).toBe('Dígito 6 de 6');
  });

  it('fills all boxes on paste and emits a complete code', () => {
    const { fixture, boxes } = setup();
    const completed = vi.fn();
    fixture.componentInstance.completed.subscribe(completed);
    const event = new Event('paste', { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'clipboardData', { value: { getData: () => '12 34 56' } });
    boxes()[0].dispatchEvent(event);
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('123456');
    expect(
      boxes()
        .map(box => box.value)
        .join(''),
    ).toBe('123456');
    expect(completed).toHaveBeenCalledWith('123456');
  });

  it('accepts a full browser autofill value in the first field', () => {
    const { fixture, boxes } = setup();
    boxes()[0].value = '654321';
    boxes()[0].dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('654321');
    expect(
      boxes()
        .map(box => box.value)
        .join(''),
    ).toBe('654321');
  });

  it('leaves the first field without a maxlength so SMS autofill is not truncated', () => {
    // Real browsers enforce maxlength while typing/pasting into the field, which would
    // truncate an autofilled one-time code to its first digit before `input` fires.
    const { boxes } = setup();
    expect(boxes()[0].getAttribute('maxlength')).toBeNull();
    expect(boxes()[1].getAttribute('maxlength')).toBe('1');
  });

  it('keeps a typed digit in the box it was typed into, even with earlier boxes empty', () => {
    const { fixture, boxes } = setup({ value: '12' });
    boxes()[4].value = '5';
    boxes()[4].dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('125');
    expect(boxes().map(box => box.value)).toEqual(['1', '2', '', '', '5', '']);
  });

  it('clears only the edited box when deleting a middle digit', () => {
    const { fixture, boxes } = setup({ value: '1234' });
    boxes()[1].value = '';
    boxes()[1].dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('134');
    expect(boxes().map(box => box.value)).toEqual(['1', '', '3', '4', '', '']);
  });

  it('replaces the digit when typing over a filled first box instead of overwriting the next one', () => {
    const { fixture, boxes } = setup({ value: '123456' });
    // A real browser leaves "19" or "91" in the first box (no maxlength) when typing over it.
    boxes()[0].value = '91';
    boxes()[0].dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('923456');
    expect(boxes().map(box => box.value)).toEqual(['9', '2', '3', '4', '5', '6']);
  });

  it('emits completed once per distinct complete code', () => {
    const { fixture, boxes } = setup({ value: '12345' });
    const completed = vi.fn();
    fixture.componentInstance.completed.subscribe(completed);
    boxes()[5].value = '6';
    boxes()[5].dispatchEvent(new Event('input'));
    boxes()[5].value = '6';
    boxes()[5].dispatchEvent(new Event('input'));
    expect(completed).toHaveBeenCalledTimes(1);
    boxes()[5].value = '7';
    boxes()[5].dispatchEvent(new Event('input'));
    expect(completed).toHaveBeenCalledTimes(2);
    expect(completed).toHaveBeenLastCalledWith('123457');
  });

  it('keeps digits in their boxes when length changes', () => {
    const { fixture, boxes } = setup({ value: '12' });
    boxes()[4].value = '5';
    boxes()[4].dispatchEvent(new Event('input'));
    fixture.componentRef.setInput('length', 8);
    fixture.detectChanges();
    expect(boxes().map(box => box.value)).toEqual(['1', '2', '', '', '5', '', '', '']);
  });

  it('treats bare boolean attributes as true', () => {
    const { fixture, boxes } = setup({ disabled: '', success: '' });
    expect(boxes().every(box => box.disabled)).toBe(true);
    expect(fixture.nativeElement.querySelector('.is-success')).not.toBeNull();
  });

  it('lets the consumer translate the digit labels', () => {
    const { boxes } = setup({
      digitLabel: (n: number, total: number) => `Digit ${n} of ${total}`,
    });
    expect(boxes()[1].getAttribute('aria-label')).toBe('Digit 2 of 6');
  });

  it('selects the existing digit on focus so typing replaces it', () => {
    const { fixture, boxes } = setup({ value: '1234' });
    const selectSpy = vi.spyOn(boxes()[1], 'select');
    boxes()[1].dispatchEvent(new FocusEvent('focus'));
    fixture.detectChanges();
    expect(selectSpy).toHaveBeenCalled();
  });

  it('moves focus with arrows and disables every box', () => {
    const { fixture, boxes } = setup();
    boxes()[0].focus();
    boxes()[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    expect(document.activeElement).toBe(boxes()[1]);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(boxes().every(box => box.disabled)).toBe(true);
  });

  it('connects error text to every field', () => {
    const { fixture, boxes } = setup({ error: 'Invalid code' });
    const error = fixture.nativeElement.querySelector('[role="alert"]') as HTMLElement;
    expect(error.textContent).toContain('Invalid code');
    expect(boxes().every(box => box.getAttribute('aria-describedby') === error.id)).toBe(true);
    expect(boxes().every(box => box.getAttribute('aria-invalid') === 'true')).toBe(true);
  });
});
