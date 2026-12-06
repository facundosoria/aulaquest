import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { required, requiredButton, requiredFieldset, requiredInput, requiredTextArea } from './dom';

class FakeElement {
  readonly kind: string = 'element';
}
class FakeButton extends FakeElement {
  override readonly kind = 'button';
}
class FakeInput extends FakeElement {
  override readonly kind = 'input';
}
class FakeTextArea extends FakeElement {
  override readonly kind = 'textarea';
}
class FakeFieldset extends FakeElement {
  override readonly kind = 'fieldset';
}

const elements = new Map<string, unknown>();
const getElementById = vi.fn((id: string) => elements.get(id) ?? null);

beforeEach(() => {
  elements.clear();
  getElementById.mockClear();
  vi.stubGlobal('document', { getElementById });
  vi.stubGlobal('HTMLButtonElement', FakeButton);
  vi.stubGlobal('HTMLInputElement', FakeInput);
  vi.stubGlobal('HTMLTextAreaElement', FakeTextArea);
  vi.stubGlobal('HTMLFieldSetElement', FakeFieldset);
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('required element lookup', () => {
  it('returns the element when it exists', () => {
    const node = new FakeElement();
    elements.set('present', node);

    expect(required('present')).toBe(node);
    expect(getElementById).toHaveBeenCalledWith('present');
  });

  it('throws with the missing id', () => {
    expect(() => required('absent')).toThrow('Missing element #absent');
  });

  it('returns a button and refuses another element type', () => {
    const button = new FakeButton();
    elements.set('button', button);
    expect(requiredButton('button')).toBe(button);

    elements.set('not-button', new FakeInput());
    expect(() => requiredButton('not-button')).toThrow('#not-button is not a button');
  });

  it('returns an input and refuses another element type', () => {
    const input = new FakeInput();
    elements.set('input', input);
    expect(requiredInput('input')).toBe(input);

    elements.set('not-input', new FakeButton());
    expect(() => requiredInput('not-input')).toThrow('#not-input is not an input');
  });

  it('returns a textarea and refuses another element type', () => {
    const textarea = new FakeTextArea();
    elements.set('textarea', textarea);
    expect(requiredTextArea('textarea')).toBe(textarea);

    elements.set('not-textarea', new FakeInput());
    expect(() => requiredTextArea('not-textarea')).toThrow('#not-textarea is not a textarea');
  });

  it('returns a fieldset and refuses another element type', () => {
    const fieldset = new FakeFieldset();
    elements.set('fieldset', fieldset);
    expect(requiredFieldset('fieldset')).toBe(fieldset);

    elements.set('not-fieldset', new FakeInput());
    expect(() => requiredFieldset('not-fieldset')).toThrow('#not-fieldset is not a fieldset');
  });
});
