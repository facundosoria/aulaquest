import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericFileModal, GenericFileRejection } from './file-modal';

const MB = 1024 * 1024;
const file = (name: string, megabytes: number) =>
  new File([new Uint8Array(Math.round(megabytes * MB))], name);

describe('GenericFileModal', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericFileModal);
    fixture.componentRef.setInput('open', true);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const rejections: GenericFileRejection[][] = [];
    fixture.componentInstance.rejected.subscribe(r => rejections.push(r));
    /** Picks `files` the way the browser does: through the input's `files` and a change event. */
    const pick = (...files: File[]) => {
      const input = el.querySelector('input[type=file]') as HTMLInputElement;
      Object.defineProperty(input, 'files', { value: files, configurable: true });
      input.dispatchEvent(new Event('change', { bubbles: true }));
      fixture.detectChanges();
    };
    const errors = () =>
      Array.from(el.querySelectorAll('.tpi-err')).map(e => e.textContent?.trim());
    return { fixture, el, rejections, pick, errors };
  }

  it('adds files within the limit and shows no error', () => {
    const { fixture, rejections, pick, errors } = setup({ maxSizeMb: 2 });
    pick(file('a.pdf', 1), file('b.pdf', 2));
    expect(fixture.componentInstance.files().map(f => f.name)).toEqual(['a.pdf', 'b.pdf']);
    expect(errors()).toEqual([]);
    expect(rejections).toEqual([]);
  });

  it('keeps the original Spanish message and refuses the whole selection', () => {
    const { fixture, rejections, pick, errors } = setup({ maxSizeMb: 1 });
    const big = file('big.zip', 2);
    pick(file('ok.pdf', 0.5), big);
    expect(errors()).toEqual(['big.zip supera 1 MB']);
    expect(fixture.componentInstance.error()).toBe('big.zip supera 1 MB');
    expect(fixture.componentInstance.files()).toEqual([]);
    expect(rejections).toEqual([[{ file: big, reason: 'size' }]]);
  });

  it('reports one localized message per rejected file inside a single alert', () => {
    const { el, fixture, rejections, pick, errors } = setup({
      maxSizeMb: 1,
      rejectionMessage: (name: string, mb: number) => `${name}: more than ${mb} MB`,
    });
    const first = file('one.zip', 2);
    const second = file('two.zip', 3);
    pick(first, file('fine.txt', 0.1), second);
    expect(errors()).toEqual(['one.zip: more than 1 MB', 'two.zip: more than 1 MB']);
    expect(el.querySelectorAll('[role=alert]')).toHaveLength(1);
    expect(fixture.componentInstance.error()).toBe('one.zip: more than 1 MB');
    expect(rejections).toEqual([
      [
        { file: first, reason: 'size' },
        { file: second, reason: 'size' },
      ],
    ]);
  });

  it('clears the errors after a valid selection', () => {
    const { fixture, pick, errors } = setup({ maxSizeMb: 1 });
    pick(file('big.zip', 2));
    expect(errors()).toHaveLength(1);
    pick(file('small.zip', 0.1));
    expect(errors()).toEqual([]);
    expect(fixture.componentInstance.error()).toBe('');
    expect(fixture.componentInstance.files().map(f => f.name)).toEqual(['small.zip']);
  });
});
