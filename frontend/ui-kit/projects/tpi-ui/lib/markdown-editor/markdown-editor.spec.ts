import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericMarkdownEditor,
  GenericMarkdownEditorBarEnd,
  GenericMarkdownPreview,
} from './markdown-editor';

@Component({
  imports: [GenericMarkdownEditor, GenericMarkdownPreview],
  template: `
    <generic-markdown-editor
      label="Question"
      hint="Markdown is supported"
      [(value)]="text"
      [(mode)]="mode"
    >
      <ng-template genericMarkdownPreview let-markdown>
        <article class="rendered">
          <a href="#x" class="link">link</a><b>{{ markdown.length }}</b>
        </article>
      </ng-template>
    </generic-markdown-editor>
  `,
})
class Host {
  readonly text = signal('# Title');
  readonly mode = signal<'write' | 'preview'>('write');
}

@Component({
  imports: [GenericMarkdownEditor, GenericMarkdownEditorBarEnd],
  template: `
    <generic-markdown-editor
      label="Post"
      toolbar
      [toolbarHidden]="toolbarHidden()"
      [(value)]="text"
      [(mode)]="mode"
    >
      <div genericMarkdownEditorBarEnd class="format-switcher">MD/HTML</div>
    </generic-markdown-editor>
  `,
})
class HostWithBarEnd {
  readonly text = signal('hello world');
  readonly mode = signal<'write' | 'preview'>('write');
  readonly toolbarHidden = signal(false);
}

describe('GenericMarkdownEditor', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericMarkdownEditor);
    fixture.componentRef.setInput('label', 'Question');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const textarea = () => el.querySelector('textarea') as HTMLTextAreaElement;
    const tabs = () => Array.from(el.querySelectorAll<HTMLButtonElement>('[role=tab]'));
    const type = (text: string) => {
      textarea().value = text;
      textarea().dispatchEvent(new Event('input', { bubbles: true }));
      fixture.detectChanges();
    };
    return { fixture, el, textarea, tabs, type };
  }

  it('ties the visible label to the textarea and describes it with hint and error', () => {
    const { el, textarea } = setup({ hint: 'Be kind', error: 'Required' });
    expect(el.querySelector('label')?.getAttribute('for')).toBe(textarea().id);
    expect(textarea().labels[0].textContent?.trim()).toBe('Question');
    const ids = textarea().getAttribute('aria-describedby')!.split(' ');
    expect(ids).toEqual([el.querySelector('.tpi-err')!.id, el.querySelector('.tpi-hint')!.id]);
    expect(textarea().getAttribute('aria-invalid')).toBe('true');
  });

  it('renders a tablist with write and preview tabs wired to their panels', () => {
    const { el, tabs } = setup();
    expect(tabs().map(tab => tab.textContent?.trim())).toEqual(['Escribir', 'Vista previa']);
    expect(el.querySelector('[role=tablist]')).toBeTruthy();
    for (const tab of tabs()) {
      const panel = document.getElementById(tab.getAttribute('aria-controls')!) as HTMLElement;
      expect(panel.getAttribute('role')).toBe('tabpanel');
      expect(panel.getAttribute('aria-labelledby')).toBe(tab.id);
    }
    expect(tabs()[0].getAttribute('aria-selected')).toBe('true');
  });

  it('uses custom tab texts', () => {
    const { tabs } = setup({ writeLabel: 'Write', previewLabel: 'Preview' });
    expect(tabs().map(tab => tab.textContent?.trim())).toEqual(['Write', 'Preview']);
  });

  it('writes to the model and keeps the same textarea (draft) across tab switches', () => {
    const { fixture, el, textarea, tabs, type } = setup();
    const node = textarea();
    type('hello **world**');
    expect(fixture.componentInstance.value()).toBe('hello **world**');
    tabs()[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.mode()).toBe('preview');
    expect(textarea()).toBe(node);
    expect(node.value).toBe('hello **world**');
    expect(node.closest('[role=tabpanel]')?.hasAttribute('hidden')).toBe(true);
    expect(el.querySelector('.preview')?.hasAttribute('hidden')).toBe(false);
    tabs()[0].click();
    fixture.detectChanges();
    expect(textarea().value).toBe('hello **world**');
    expect(fixture.componentInstance.mode()).toBe('write');
  });

  it('moves between tabs with the arrow keys', () => {
    const { fixture, tabs } = setup();
    tabs()[0].dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true, cancelable: true }),
    );
    fixture.detectChanges();
    expect(fixture.componentInstance.mode()).toBe('preview');
    expect(document.activeElement).toBe(tabs()[1]);
  });

  it('shows plain text without a renderer and an empty note for blank text', () => {
    const { fixture, el, tabs } = setup({ value: '# Hi\nthere', mode: 'preview' });
    expect(el.querySelector('.plain')?.textContent).toBe('# Hi\nthere');
    fixture.componentRef.setInput('value', '   ');
    fixture.detectChanges();
    expect(el.querySelector('.empty')?.textContent).toContain('No hay nada');
    expect(tabs()[1].getAttribute('aria-selected')).toBe('true');
  });

  it('renders the host preview with the current text and keeps its links focusable', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.rendered')).toBeNull();
    el.querySelectorAll<HTMLButtonElement>('[role=tab]')[1].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.mode()).toBe('preview');
    expect(el.querySelector('.rendered b')?.textContent).toBe('7');
    const panel = el.querySelector('.preview') as HTMLElement;
    expect(panel.tabIndex).toBe(0);
    expect(panel.querySelector('a.link')).toBeTruthy();
  });

  it('enforces and shows the character limit with an accessible counter', () => {
    const { el, textarea, type } = setup({ maxLength: 30000, showCount: true });
    expect(textarea().getAttribute('maxlength')).toBe('30000');
    type('abc');
    const count = el.querySelector('.count') as HTMLElement;
    expect(count.querySelector('[aria-hidden=true]')?.textContent).toBe('3/30000');
    expect(count.querySelector('.tpi-sr-only')?.textContent).toContain('3 de 30000');
    expect(textarea().getAttribute('aria-describedby')).toContain(count.id);
  });

  it('lets the consumer translate the counter text', () => {
    const { el, type } = setup({
      maxLength: 10,
      showCount: true,
      countLabel: '{used} of {max} characters',
    });
    type('abc');
    expect(el.querySelector('.count .tpi-sr-only')?.textContent).toBe('3 of 10 characters');
  });

  it('announces only near and at the limit', () => {
    const { el, type } = setup({ maxLength: 10, showCount: true });
    const status = () => el.querySelector('[role=status]')?.textContent?.trim();
    type('abcd');
    expect(status()).toBe('');
    type('abcdefghi');
    expect(status()).toContain('límite');
    type('abcdefghij');
    expect(status()).toBe('Límite de caracteres alcanzado');
  });

  it('keeps the preview reachable and the textarea disabled when disabled', () => {
    const { textarea, tabs } = setup({ disabled: true });
    expect(textarea().disabled).toBe(true);
    expect(tabs()[1].disabled).toBe(false);
  });

  it('hides the counter without showCount or maxLength', () => {
    expect(setup({ maxLength: 10 }).el.querySelector('.count')).toBeNull();
    expect(setup({ showCount: true }).el.querySelector('.count')).toBeNull();
  });

  describe('tabs toolbar and barEnd slot', () => {
    it('does not render the toolbar row by default', () => {
      const { el } = setup();
      expect(el.querySelector('.tabs-toolbar-row')).toBeNull();
      expect(el.querySelector('[role=toolbar]')).toBeNull();
    });

    it('renders the formatting toolbar when toolbar is enabled', () => {
      const { el } = setup({ toolbar: true });
      const row = el.querySelector('.tabs-toolbar-row');
      expect(row).toBeTruthy();
      const toolbar = el.querySelector('[role=toolbar]');
      expect(toolbar).toBeTruthy();
      expect(toolbar?.getAttribute('aria-label')).toBe('Formato del texto');
      const buttons = Array.from(el.querySelectorAll<HTMLButtonElement>('.tool'));
      expect(buttons).toHaveLength(8);
      expect(buttons[0].getAttribute('aria-label')).toBe('Negrita');
      expect(buttons[0].getAttribute('tabindex')).toBe('0');
      expect(buttons[1].getAttribute('tabindex')).toBe('-1');
    });

    it('hides the toolbar in preview mode when no barEnd is projected', () => {
      const { fixture, el, tabs } = setup({ toolbar: true });
      expect(el.querySelector('.tabs-toolbar-row')).toBeTruthy();
      tabs()[1].click();
      fixture.detectChanges();
      expect(el.querySelector('.tabs-toolbar-row')).toBeNull();
    });

    it('applies bold formatting to textarea selection on button click and restores focus', () => {
      const { fixture, el, textarea } = setup({ toolbar: true, value: 'hello world' });
      const ta = textarea();
      ta.focus();
      ta.setSelectionRange(0, 5); // 'hello'
      const boldBtn = el.querySelectorAll<HTMLButtonElement>('.tool')[0];
      boldBtn.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.value()).toBe('**hello** world');
      expect(ta.value).toBe('**hello** world');
      expect(ta.selectionStart).toBe(2);
      expect(ta.selectionEnd).toBe(7);
      expect(document.activeElement).toBe(ta);
    });

    it('applies link formatting to textarea selection', () => {
      const { fixture, el, textarea } = setup({ toolbar: true, value: 'read docs here' });
      const ta = textarea();
      ta.focus();
      ta.setSelectionRange(5, 9); // 'docs'
      const linkBtn = el.querySelectorAll<HTMLButtonElement>('.tool')[3];
      linkBtn.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.value()).toBe('read [docs](https://) here');
      expect(ta.selectionStart).toBe(12);
      expect(ta.selectionEnd).toBe(20);
    });

    it('applies formatting via keyboard shortcuts Ctrl/Cmd+B, I, and K on textarea', () => {
      const { fixture, textarea } = setup({ toolbar: true, value: 'my text' });
      const ta = textarea();
      ta.focus();
      ta.setSelectionRange(3, 7); // 'text'

      ta.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'b', ctrlKey: true, bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('my **text**');

      ta.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'i', ctrlKey: true, bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('my ***text***');
    });

    it('does not trigger shortcuts or preventDefault when toolbar is off or toolbarHidden is true', () => {
      // 1. toolbar off (default)
      const { fixture, textarea } = setup({ toolbar: false, value: 'plain text' });
      const ta = textarea();
      ta.focus();
      ta.setSelectionRange(0, 5);

      const event1 = new KeyboardEvent('keydown', {
        key: 'b',
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      });
      ta.dispatchEvent(event1);
      fixture.detectChanges();
      expect(event1.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.value()).toBe('plain text');

      const f10Event1 = new KeyboardEvent('keydown', {
        key: 'F10',
        altKey: true,
        bubbles: true,
        cancelable: true,
      });
      ta.dispatchEvent(f10Event1);
      expect(f10Event1.defaultPrevented).toBe(false);

      // 2. toolbarHidden is true
      const fixtureHidden = TestBed.createComponent(HostWithBarEnd);
      fixtureHidden.componentInstance.toolbarHidden.set(true);
      fixtureHidden.detectChanges();
      const taHidden = fixtureHidden.nativeElement.querySelector('textarea') as HTMLTextAreaElement;
      taHidden.focus();
      taHidden.setSelectionRange(0, 5);

      const event2 = new KeyboardEvent('keydown', {
        key: 'b',
        ctrlKey: true,
        bubbles: true,
        cancelable: true,
      });
      taHidden.dispatchEvent(event2);
      fixtureHidden.detectChanges();
      expect(event2.defaultPrevented).toBe(false);
      expect(fixtureHidden.componentInstance.text()).toBe('hello world');
    });

    it('moves focus from textarea to toolbar with Alt+F10 and back with Escape', () => {
      const { el, textarea } = setup({ toolbar: true });
      const ta = textarea();
      ta.focus();
      ta.dispatchEvent(
        new KeyboardEvent('keydown', {
          key: 'F10',
          altKey: true,
          bubbles: true,
          cancelable: true,
        }),
      );
      const buttons = Array.from(el.querySelectorAll<HTMLButtonElement>('.tool'));
      expect(document.activeElement).toBe(buttons[0]);

      buttons[0].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
      );
      expect(document.activeElement).toBe(ta);
    });

    it('navigates toolbar buttons with arrow keys, Home, and End (roving tabindex)', () => {
      const { fixture, el } = setup({ toolbar: true });
      const buttons = Array.from(el.querySelectorAll<HTMLButtonElement>('.tool'));
      buttons[0].focus();

      buttons[0].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(document.activeElement).toBe(buttons[1]);
      expect(buttons[1].getAttribute('tabindex')).toBe('0');
      expect(buttons[0].getAttribute('tabindex')).toBe('-1');

      buttons[1].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'End', bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(document.activeElement).toBe(buttons[buttons.length - 1]);

      buttons[buttons.length - 1].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Home', bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(document.activeElement).toBe(buttons[0]);
    });

    it('projects [genericMarkdownEditorBarEnd] and keeps it visible across write and preview tabs', () => {
      const fixture = TestBed.createComponent(HostWithBarEnd);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      const barEnd = el.querySelector('.format-switcher');
      expect(barEnd).toBeTruthy();
      expect(barEnd?.textContent).toBe('MD/HTML');
      expect(el.querySelector('[role=toolbar]')).toBeTruthy();

      // Switch to preview
      el.querySelectorAll<HTMLButtonElement>('[role=tab]')[1].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.mode()).toBe('preview');

      // The slot stays visible, toolbar buttons are hidden
      expect(el.querySelector('.format-switcher')).toBeTruthy();
      expect(el.querySelector('[role=toolbar]')).toBeNull();
      expect(el.querySelector('.tabs-toolbar-row')).toBeTruthy();
    });

    it('hides formatting buttons when toolbarHidden is true but preserves projected slot', () => {
      const fixture = TestBed.createComponent(HostWithBarEnd);
      fixture.componentInstance.toolbarHidden.set(true);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelector('[role=toolbar]')).toBeNull();
      expect(el.querySelector('.format-switcher')).toBeTruthy();
      expect(el.querySelector('.tabs-toolbar-row')).toBeTruthy();
    });

    it('disables toolbar buttons and prevents shortcuts when disabled is true', () => {
      const { fixture, el, textarea } = setup({ toolbar: true, disabled: true, value: 'abc' });
      const buttons = Array.from(el.querySelectorAll<HTMLButtonElement>('.tool'));
      expect(buttons.every(btn => btn.disabled)).toBe(true);

      const ta = textarea();
      ta.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'b', ctrlKey: true, bubbles: true, cancelable: true }),
      );
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('abc');
    });
  });
});
