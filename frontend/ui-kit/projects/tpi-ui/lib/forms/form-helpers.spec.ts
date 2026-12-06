import { FormArray, FormControl, FormGroup, Validators } from '@angular/forms';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  announcePolitely,
  applyServerErrors,
  clearServerErrors,
  findInvalidControls,
  focusFirstInvalid,
  serverErrorMessage,
} from './form-helpers';

describe('form DOM helpers', () => {
  let host: HTMLElement;

  beforeEach(() => {
    host = document.createElement('div');
    document.body.appendChild(host);
  });

  afterEach(() => {
    host.remove();
    document.body.querySelector('[data-generic-announcer]')?.remove();
  });

  const html = (markup: string) => {
    host.innerHTML = markup;
    return host;
  };

  describe('findInvalidControls', () => {
    it('returns an empty list for a missing root or a valid form', () => {
      expect(findInvalidControls(null)).toEqual([]);
      expect(findInvalidControls(undefined)).toEqual([]);
      expect(
        findInvalidControls(html('<input id="a"><input id="b" aria-invalid="false">')),
      ).toEqual([]);
    });

    it('finds aria-invalid, ng-invalid and natively invalid controls in document order', () => {
      html(`
        <input id="a">
        <input id="b" class="ng-invalid">
        <input id="c" required>
        <div id="d" aria-invalid="true"></div>
      `);
      expect(findInvalidControls(host).map(el => el.id)).toEqual(['b', 'c', 'd']);
    });

    it('ignores the ng-invalid class on forms and wrappers', () => {
      html('<form class="ng-invalid"><div class="ng-invalid"><input id="a"></div></form>');
      expect(findInvalidControls(host)).toEqual([]);
    });

    it('skips disabled, hidden and inert controls', () => {
      html(`
        <input id="a" aria-invalid="true" disabled>
        <input id="b" aria-invalid="true" type="hidden">
        <div hidden><input id="c" aria-invalid="true"></div>
        <div inert><input id="d" aria-invalid="true"></div>
        <div id="e" aria-invalid="true" aria-disabled="true"></div>
        <input id="f" aria-invalid="true">
      `);
      expect(findInvalidControls(host).map(el => el.id)).toEqual(['f']);
    });
  });

  describe('focusFirstInvalid', () => {
    it('returns null and focuses nothing when everything is valid', () => {
      html('<input id="a">');
      expect(focusFirstInvalid(host)).toBeNull();
      expect(focusFirstInvalid(null)).toBeNull();
    });

    it('focuses the first invalid control and returns it', () => {
      html('<input id="a"><input id="b" aria-invalid="true"><input id="c" aria-invalid="true">');
      const focused = focusFirstInvalid(host);
      expect(focused?.id).toBe('b');
      expect(document.activeElement).toBe(focused);
    });

    it('focuses the first focusable descendant of an invalid wrapper', () => {
      html('<div id="w" role="radiogroup" aria-invalid="true"><input id="r1" type="radio"></div>');
      expect(focusFirstInvalid(host)?.id).toBe('r1');
    });

    it('skips an invalid wrapper without focusable content and tries the next one', () => {
      html('<div id="w" aria-invalid="true"></div><input id="b" aria-invalid="true">');
      expect(focusFirstInvalid(host)?.id).toBe('b');
    });

    it('returns null when the only invalid element cannot take focus', () => {
      html('<div id="w" aria-invalid="true"></div>');
      expect(focusFirstInvalid(host)).toBeNull();
    });

    it('scrolls into view unless disabled', () => {
      html('<input id="a" aria-invalid="true">');
      const input = host.querySelector('input') as HTMLInputElement;
      const scroll = vi.fn();
      input.scrollIntoView = scroll;
      focusFirstInvalid(host);
      expect(scroll).toHaveBeenCalledWith({ block: 'center', behavior: 'auto' });
      scroll.mockClear();
      focusFirstInvalid(host, { scroll: false });
      expect(scroll).not.toHaveBeenCalled();
    });

    it('announces a string or computed summary politely', async () => {
      const settle = () => new Promise(resolve => setTimeout(resolve, 70));
      html('<input aria-invalid="true"><input aria-invalid="true">');
      focusFirstInvalid(host, { summary: 'Fix the errors' });
      const region = document.body.querySelector('[data-generic-announcer]') as HTMLElement;
      expect(region.getAttribute('role')).toBe('status');
      expect(region.getAttribute('aria-live')).toBe('polite');
      await settle();
      expect(region.textContent).toBe('Fix the errors');

      focusFirstInvalid(host, { summary: count => `${count} fields need attention` });
      await settle();
      expect(region.textContent).toBe('2 fields need attention');
      expect(document.body.querySelectorAll('[data-generic-announcer]')).toHaveLength(1);
    });

    it('announces nothing when there is no summary or nothing is invalid', () => {
      html('<input aria-invalid="true">');
      focusFirstInvalid(host);
      expect(document.body.querySelector('[data-generic-announcer]')).toBeNull();
      html('<input>');
      focusFirstInvalid(host, { summary: 'x' });
      expect(document.body.querySelector('[data-generic-announcer]')).toBeNull();
    });
  });

  describe('findInvalidControls visibility', () => {
    it('skips controls hidden by CSS and inside disabled fieldsets', () => {
      html(`
        <input id="a" aria-invalid="true" style="display:none">
        <div style="visibility:hidden"><input id="b" aria-invalid="true"></div>
        <fieldset disabled><input id="c" aria-invalid="true"></fieldset>
        <input id="d" aria-invalid="true">`);
      expect(findInvalidControls(host).map(el => el.id)).toEqual(['d']);
    });
  });

  describe('announcePolitely', () => {
    it('ignores empty messages', () => {
      announcePolitely('');
      expect(document.body.querySelector('[data-generic-announcer]')).toBeNull();
    });

    it('reuses one region and replaces its text', () => {
      vi.useFakeTimers();
      try {
        announcePolitely('one');
        announcePolitely('two');
        vi.runAllTimers();
        const regions = document.body.querySelectorAll('[data-generic-announcer]');
        expect(regions).toHaveLength(1);
        expect(regions[0].textContent).toBe('two');
      } finally {
        vi.useRealTimers();
      }
    });

    it('clears first and writes later so a repeated message is announced again', () => {
      vi.useFakeTimers();
      try {
        announcePolitely('same');
        vi.runAllTimers();
        announcePolitely('same');
        const region = document.body.querySelector('[data-generic-announcer]');
        expect(region?.textContent).toBe('');
        vi.runAllTimers();
        expect(region?.textContent).toBe('same');
      } finally {
        vi.useRealTimers();
      }
    });
  });
});

describe('server error binding', () => {
  const build = () =>
    new FormGroup({
      name: new FormControl('', [Validators.required]),
      address: new FormGroup({ street: new FormControl('') }),
      tags: new FormArray([new FormControl('a')]),
    });

  it('applies errors by path, marks controls touched and reports unmatched paths', () => {
    const form = build();
    const result = applyServerErrors(form, {
      name: 'Already taken',
      'address.street': ['Too short', 'Unknown street'],
      missing: 'Orphan',
    });
    expect(result).toEqual({ applied: ['name', 'address.street'], unmatched: ['missing'] });
    expect(form.get('name')?.touched).toBe(true);
    expect(serverErrorMessage(form.get('name'))).toBe('Already taken');
    expect(form.get('address.street')?.errors?.['server']).toEqual({
      message: 'Too short',
      messages: ['Too short', 'Unknown street'],
    });
  });

  it('keeps existing validation errors', () => {
    const form = build();
    form.get('name')?.updateValueAndValidity();
    applyServerErrors(form, { name: 'Taken' });
    expect(Object.keys(form.get('name')?.errors ?? {}).sort()).toEqual(['required', 'server']);
  });

  it('ignores empty messages and handles nullish input', () => {
    const form = build();
    expect(applyServerErrors(form, { name: '', 'address.street': ['  ', ''], tags: null })).toEqual(
      {
        applied: [],
        unmatched: [],
      },
    );
    expect(applyServerErrors(form, null)).toEqual({ applied: [], unmatched: [] });
    expect(applyServerErrors(null, { name: 'x' })).toEqual({ applied: [], unmatched: ['name'] });
    expect(form.get('name')?.errors).toEqual({ required: true });
  });

  it('supports array paths and a custom key', () => {
    const form = build();
    applyServerErrors(form, { 'tags.0': 'Bad tag' }, { key: 'api' });
    expect(serverErrorMessage(form.get('tags.0'), 'api')).toBe('Bad tag');
    expect(serverErrorMessage(form.get('tags.0'))).toBe('');
  });

  it('clears server errors everywhere without touching other errors', () => {
    const form = build();
    form.get('name')?.updateValueAndValidity();
    applyServerErrors(form, { name: 'Taken', 'address.street': 'Bad', 'tags.0': 'Bad' });
    clearServerErrors(form);
    expect(Object.keys(form.get('name')?.errors ?? {})).toEqual(['required']);
    expect(form.get('address.street')?.errors).toBeNull();
    expect(form.get('tags.0')?.errors).toBeNull();
    expect(() => clearServerErrors(null)).not.toThrow();
  });

  it('clears only the requested key', () => {
    const form = build();
    applyServerErrors(form, { name: 'A' });
    applyServerErrors(form, { name: 'B' }, { key: 'api' });
    clearServerErrors(form, { key: 'api' });
    expect(Object.keys(form.get('name')?.errors ?? {}).sort()).toEqual(['required', 'server']);
  });

  it('drops the server error when the control is revalidated', () => {
    const form = build();
    applyServerErrors(form, { name: 'Taken' });
    form.get('name')?.setValue('other');
    expect(form.get('name')?.errors).toBeNull();
  });

  it('serverErrorMessage tolerates missing controls and malformed errors', () => {
    expect(serverErrorMessage(null)).toBe('');
    expect(serverErrorMessage({ errors: null })).toBe('');
    expect(serverErrorMessage({ errors: { server: 'plain' } })).toBe('');
  });
});
