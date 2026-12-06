import { Component, signal, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarkdownToolbarComponent } from './markdown-toolbar.component';

@Component({
  imports: [MarkdownToolbarComponent],
  template: `
    <app-markdown-toolbar #toolbar textareaId="body-box" [disabled]="disabled()" />
    <textarea id="body-box" (keydown)="toolbar.handleShortcut($event)"></textarea>
  `,
})
class HostComponent {
  readonly disabled = signal(false);
  readonly toolbar = viewChild.required<MarkdownToolbarComponent>('toolbar');
}

describe('MarkdownToolbarComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let root: HTMLElement;
  let textarea: HTMLTextAreaElement;

  const buttons = (): HTMLButtonElement[] =>
    Array.from(root.querySelectorAll<HTMLButtonElement>('[role="toolbar"] button'));
  const button = (command: string): HTMLButtonElement =>
    root.querySelector<HTMLButtonElement>(`button[data-cmd="${command}"]`)!;
  const key = (target: HTMLElement, init: KeyboardEventInit): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { bubbles: true, cancelable: true, ...init });
    target.dispatchEvent(event);
    return event;
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
    textarea = root.querySelector('textarea')!;
  });

  afterEach(() => (fixture.nativeElement as HTMLElement).remove());

  it('is a toolbar with a translated name and a translated name on every button', () => {
    const bar = root.querySelector('[role="toolbar"]')!;
    expect(bar.getAttribute('aria-label')).toBe('Formato del texto');
    expect(buttons().map(b => b.getAttribute('aria-label'))).toEqual([
      'Negrita (Ctrl+B)',
      'Cursiva (Ctrl+I)',
      'Código',
      'Enlace (Ctrl+K)',
      'Lista',
      'Título',
      'Cita',
    ]);
  });

  it('keeps one tab stop for the whole toolbar', () => {
    expect(buttons().filter(b => b.tabIndex === 0)).toHaveLength(1);
  });

  it('applies bold to the selection, tells the form and keeps selection and focus', () => {
    textarea.value = 'say hello now';
    textarea.setSelectionRange(4, 9);
    let inputs = 0;
    textarea.addEventListener('input', () => inputs++);

    button('bold').dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
    button('bold').click();

    expect(textarea.value).toBe('say **hello** now');
    expect(inputs).toBe(1);
    expect([textarea.selectionStart, textarea.selectionEnd]).toEqual([6, 11]);
    expect(document.activeElement).toBe(textarea);
  });

  it('does not steal the selection when a button is pressed', () => {
    const event = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    button('italic').dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
  });

  it('moves focus with the arrow keys and wraps around', () => {
    button('bold').focus();
    key(button('bold'), { key: 'ArrowRight' });
    expect(document.activeElement).toBe(button('italic'));

    key(button('italic'), { key: 'ArrowLeft' });
    key(button('bold'), { key: 'ArrowLeft' });
    expect(document.activeElement).toBe(button('quote'));

    key(button('quote'), { key: 'ArrowRight' });
    expect(document.activeElement).toBe(button('bold'));
  });

  it('jumps to the first and last button with Home and End', () => {
    button('code').focus();
    key(button('code'), { key: 'End' });
    expect(document.activeElement).toBe(button('quote'));
    key(button('quote'), { key: 'Home' });
    expect(document.activeElement).toBe(button('bold'));
  });

  it('returns focus to the textarea with Escape', () => {
    button('link').focus();
    key(button('link'), { key: 'Escape' });
    expect(document.activeElement).toBe(textarea);
  });

  it('keeps Escape inside the bar, so a host that cancels on Escape does not', () => {
    let reachedHost = false;
    root.addEventListener('keydown', () => (reachedHost = true));
    button('link').focus();

    key(button('link'), { key: 'Escape' });

    expect(reachedHost).toBe(false);
  });

  it('applies the Ctrl and Cmd shortcuts from the textarea', () => {
    textarea.value = 'word';
    textarea.setSelectionRange(0, 4);
    const bold = key(textarea, { key: 'b', ctrlKey: true });
    expect(bold.defaultPrevented).toBe(true);
    expect(textarea.value).toBe('**word**');

    textarea.setSelectionRange(2, 6);
    key(textarea, { key: 'i', metaKey: true });
    expect(textarea.value).toBe('***word***');

    textarea.value = 'docs';
    textarea.setSelectionRange(0, 4);
    key(textarea, { key: 'k', ctrlKey: true });
    expect(textarea.value).toBe('[docs](https://)');
  });

  it('ignores keys that are not shortcuts', () => {
    textarea.value = 'word';
    const event = key(textarea, { key: 'b' });
    expect(event.defaultPrevented).toBe(false);
    expect(textarea.value).toBe('word');
  });

  it('moves focus into the toolbar with Alt+F10', () => {
    textarea.focus();
    key(textarea, { key: 'F10', altKey: true });
    expect(document.activeElement).toBe(button('bold'));
  });

  it('does nothing while disabled', () => {
    fixture.componentInstance.disabled.set(true);
    fixture.detectChanges();
    textarea.value = 'word';
    textarea.setSelectionRange(0, 4);

    expect(buttons().every(b => b.disabled)).toBe(true);
    key(textarea, { key: 'b', ctrlKey: true });
    expect(textarea.value).toBe('word');
  });
});
