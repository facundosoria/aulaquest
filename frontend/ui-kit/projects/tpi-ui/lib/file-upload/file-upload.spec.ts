import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericFileUpload } from './file-upload';
import { formatFileSize, matchesAccept } from './file-upload.utils';

function file(name: string, type = 'text/plain', bytes = 10): File {
  return new File([new Uint8Array(bytes)], name, { type });
}

function setup(inputs: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(GenericFileUpload);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const pick = (...files: File[]) => {
    const input = el.querySelector('input[type="file"]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: files, configurable: true });
    input.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  };
  return { fixture, el, pick, cmp: fixture.componentInstance };
}

describe('file-upload utils', () => {
  it('matches accept tokens by extension, wildcard and exact type', () => {
    expect(matchesAccept(file('a.PDF'), '.pdf')).toBe(true);
    expect(matchesAccept(file('a.png', 'image/png'), 'image/*')).toBe(true);
    expect(matchesAccept(file('a.json', 'application/json'), 'image/*,application/json')).toBe(
      true,
    );
    expect(matchesAccept(file('a.txt'), 'image/*,.pdf')).toBe(false);
    expect(matchesAccept(file('a.txt'), '')).toBe(true);
  });

  it('formats sizes', () => {
    expect(formatFileSize(10)).toBe('10 B');
    expect(formatFileSize(2048)).toBe('2.0 KB');
    expect(formatFileSize(3 * 1024 * 1024)).toBe('3.0 MB');
  });
});

describe('GenericFileUpload', () => {
  it('adds picked files, lists them and emits filesAdded', () => {
    const { cmp, el, pick } = setup();
    const added = vi.fn();
    cmp.filesAdded.subscribe(added);
    const a = file('a.txt');
    pick(a);
    expect(cmp.files()).toEqual([a]);
    expect(added).toHaveBeenCalledWith([a]);
    expect(el.querySelector('.tpi-file-name')?.textContent).toBe('a.txt');
  });

  it('refuses files by type, size and count while keeping the accepted ones', () => {
    const { cmp, el, pick } = setup({ accept: '.txt', maxSizeMb: 1, maxFiles: 1 });
    const rejected = vi.fn();
    cmp.rejected.subscribe(rejected);
    const big = file('big.txt', 'text/plain', 2 * 1024 * 1024);
    const wrong = file('x.png', 'image/png');
    const ok = file('ok.txt');
    const extra = file('extra.txt');
    pick(big, wrong, ok, extra);
    expect(cmp.files()).toEqual([ok]);
    expect(rejected.mock.calls[0][0].map((r: { reason: string }) => r.reason)).toEqual([
      'size',
      'type',
      'count',
    ]);
    expect(el.querySelectorAll('[role="alert"] .tpi-err').length).toBe(3);
  });

  it('keeps a single file when multiple is off', () => {
    const { cmp, pick } = setup({ multiple: false });
    pick(file('a.txt'), file('b.txt'));
    expect(cmp.files().map(f => f.name)).toEqual(['a.txt']);
    pick(file('c.txt'));
    expect(cmp.files().map(f => f.name)).toEqual(['c.txt']);
  });

  it('reports the extra dropped files as rejected when multiple is off', () => {
    const { cmp, pick, el } = setup({ multiple: false });
    const rejected = vi.fn();
    cmp.rejected.subscribe(rejected);
    pick(file('a.txt'), file('b.txt'));
    expect(rejected).toHaveBeenCalledTimes(1);
    expect(rejected.mock.calls[0][0].map((r: { file: File }) => r.file.name)).toEqual(['b.txt']);
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('b.txt');
  });

  it('keeps the over state when dragleave only moves onto a child', () => {
    const { el, fixture } = setup();
    const zone = el.querySelector('label') as HTMLElement;
    zone.dispatchEvent(new Event('dragover', { cancelable: true }));
    fixture.detectChanges();
    const child = zone.querySelector('span') as HTMLElement;
    const leave = new Event('dragleave', { cancelable: true }) as Event & {
      relatedTarget: unknown;
    };
    leave.relatedTarget = child;
    zone.dispatchEvent(leave);
    fixture.detectChanges();
    expect(zone.hasAttribute('data-over')).toBe(true);
    const out = new Event('dragleave', { cancelable: true });
    zone.dispatchEvent(out);
    fixture.detectChanges();
    expect(zone.hasAttribute('data-over')).toBe(false);
  });

  it('removes a file with an accessible button and emits fileRemoved', () => {
    const { cmp, fixture, el, pick } = setup();
    const removed = vi.fn();
    cmp.fileRemoved.subscribe(removed);
    const a = file('a.txt');
    pick(a);
    const button = el.querySelector('.tpi-file-list button') as HTMLButtonElement;
    expect(button.getAttribute('aria-label')).toBe('Quitar a.txt');
    button.click();
    fixture.detectChanges();
    expect(cmp.files()).toEqual([]);
    expect(removed).toHaveBeenCalledWith(a);
  });

  it('renders progress and error per file', () => {
    const { fixture, el, pick } = setup({
      progress: { 'a.txt': 40 },
      fileErrors: { 'b.txt': 'Upload failed' },
    });
    pick(file('a.txt'), file('b.txt'));
    fixture.detectChanges();
    const bar = el.querySelector('generic-progress [role="progressbar"]');
    expect(bar?.getAttribute('aria-valuenow')).toBe('40');
    expect(el.querySelector('li[data-invalid] .tpi-err')?.textContent).toBe('Upload failed');
  });

  it('ignores drops and disables controls when disabled', () => {
    const { cmp, el, fixture } = setup({ disabled: true });
    const drop = new Event('drop', { cancelable: true }) as Event & { dataTransfer: unknown };
    drop.dataTransfer = { files: [file('a.txt')] };
    el.querySelector('label')?.dispatchEvent(drop);
    fixture.detectChanges();
    expect(cmp.files()).toEqual([]);
    expect((el.querySelector('input') as HTMLInputElement).disabled).toBe(true);
  });

  it('accepts dropped files and shows the over state while dragging', () => {
    const { cmp, el, fixture } = setup();
    const zone = el.querySelector('label') as HTMLElement;
    zone.dispatchEvent(new Event('dragover', { cancelable: true }));
    fixture.detectChanges();
    expect(zone.hasAttribute('data-over')).toBe(true);
    const drop = new Event('drop', { cancelable: true }) as Event & { dataTransfer: unknown };
    drop.dataTransfer = { files: [file('d.txt')] };
    zone.dispatchEvent(drop);
    fixture.detectChanges();
    expect(zone.hasAttribute('data-over')).toBe(false);
    expect(cmp.files().length).toBe(1);
  });

  it('shows image previews only when enabled', () => {
    const create = vi.fn(() => 'blob:x');
    const revoke = vi.fn();
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke }));
    const { fixture, el, pick } = setup({ previews: true });
    pick(file('p.png', 'image/png'), file('t.txt'));
    fixture.detectChanges();
    expect(el.querySelectorAll('img.preview').length).toBe(1);
    expect(el.querySelector('img.preview')?.getAttribute('alt')).toBe('');
    vi.unstubAllGlobals();
  });

  it('revokes preview URLs when the host replaces the files', () => {
    const create = vi.fn(() => 'blob:x');
    const revoke = vi.fn();
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke }));
    const { fixture, cmp } = setup({ previews: true });
    cmp.files.set([file('p.png', 'image/png')]);
    fixture.detectChanges();
    expect(create).toHaveBeenCalledTimes(1);
    cmp.files.set([]);
    fixture.detectChanges();
    expect(revoke).toHaveBeenCalledWith('blob:x');
    vi.unstubAllGlobals();
  });

  it('names the input and links the limits hint', () => {
    const { el } = setup({ maxSizeMb: 5 });
    const input = el.querySelector('input') as HTMLInputElement;
    expect(input.getAttribute('aria-label')).toBe('Subir archivos');
    const hint = el.querySelector(`#${input.getAttribute('aria-describedby')}`);
    expect(hint?.textContent).toBe('Hasta 5 MB cada uno');
  });
});
