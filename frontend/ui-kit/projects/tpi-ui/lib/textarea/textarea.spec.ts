import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTextarea } from './textarea';

describe('GenericTextarea', () => {
  function setup(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericTextarea);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    return { fixture, host, textarea: host.querySelector('textarea') as HTMLTextAreaElement };
  }

  it('names the control only with its label', () => {
    const { textarea } = setup({
      label: 'Comment',
      hint: 'Be brief',
      showCount: true,
      maxLength: 10,
    });
    expect(textarea.labels).toHaveLength(1);
    expect(textarea.labels[0].textContent?.trim()).toBe('Comment');
  });

  it('describes the control with the hint, and with the error ahead of it', () => {
    const { fixture, host, textarea } = setup({ hint: 'Be brief' });
    const describedBy = () =>
      (textarea.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .map(id => host.querySelector(`#${id}`)?.textContent);
    expect(describedBy()).toEqual(['Be brief']);
    expect(textarea.hasAttribute('aria-invalid')).toBe(false);

    fixture.componentRef.setInput('error', 'Required');
    fixture.detectChanges();
    expect(describedBy()).toEqual(['Required', 'Be brief']);
    expect(textarea.getAttribute('aria-invalid')).toBe('true');
  });

  it('describes the control with the counter too, read with its unit', () => {
    const { fixture, host, textarea } = setup({ showCount: true, maxLength: 10, value: 'abc' });
    const describedBy = () =>
      (textarea.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .map(id => host.querySelector(`#${id}`));
    const [count] = describedBy();
    expect(count?.querySelector('.tpi-sr-only')?.textContent).toBe('3 de 10 caracteres');
    expect(count?.querySelector('[aria-hidden="true"]')?.textContent).toBe('3/10');

    fixture.componentRef.setInput('error', 'Required');
    fixture.detectChanges();
    expect(describedBy().map(el => el?.className)).toEqual(['tpi-err', 'tpi-hint tpi-num count']);
  });

  it('shows the error in a polite live region, ahead of the hint', () => {
    const { host } = setup({ hint: 'Be brief', error: 'Required' });
    const region = host.querySelector('.tpi-messages') as HTMLElement;
    expect(region.getAttribute('aria-live')).toBe('polite');
    expect([...region.children].map(el => el.textContent)).toEqual(['Required', 'Be brief']);
  });

  it('leaves aria-describedby off when there is nothing to describe', () => {
    const { textarea } = setup({});
    expect(textarea.hasAttribute('aria-describedby')).toBe(false);
  });

  describe('countLabel', () => {
    const srText = (host: HTMLElement) => host.querySelector('.count .tpi-sr-only')?.textContent;

    it('keeps the Spanish text by default', () => {
      const { host } = setup({ showCount: true, maxLength: 500, value: '' });
      expect(srText(host)).toBe('0 de 500 caracteres');
    });

    it('fills {used} and {max} in a custom template and follows the value', () => {
      const { fixture, host } = setup({
        showCount: true,
        maxLength: 500,
        value: 'abc',
        countLabel: '{used} of {max} characters',
      });
      expect(srText(host)).toBe('3 of 500 characters');
      expect(host.querySelector('.count [aria-hidden="true"]')?.textContent).toBe('3/500');
      fixture.componentRef.setInput('value', 'abcd');
      fixture.detectChanges();
      expect(srText(host)).toBe('4 of 500 characters');
    });

    it('accepts a template with only one placeholder', () => {
      const { host } = setup({
        showCount: true,
        maxLength: 20,
        value: 'abc',
        countLabel: '{used} characters used',
      });
      expect(srText(host)).toBe('3 characters used');
    });

    it('renders no counter without maxLength', () => {
      const { host } = setup({ showCount: true, value: 'abc', countLabel: '{used} of {max}' });
      expect(host.querySelector('.count')).toBeNull();
    });
  });

  it('keeps the vertical default in the stylesheet and only writes other values inline', () => {
    const { fixture, textarea } = setup({});
    // No inline style by default, so a consumer rule on the textarea still applies.
    expect(textarea.style.resize).toBe('');

    for (const value of ['none', 'both'] as const) {
      fixture.componentRef.setInput('resize', value);
      fixture.detectChanges();
      expect(textarea.style.resize).toBe(value);
    }

    fixture.componentRef.setInput('resize', 'vertical');
    fixture.detectChanges();
    expect(textarea.style.resize).toBe('');
  });
});
