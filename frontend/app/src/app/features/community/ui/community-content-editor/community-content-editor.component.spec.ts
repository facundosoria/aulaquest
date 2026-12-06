import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericMarkdownEditor } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CommunityMarkdownComponent } from '../community-markdown/community-markdown.component';
import { MarkdownToolbarComponent } from '../markdown-toolbar/markdown-toolbar.component';
import { CommunityContentEditorComponent } from './community-content-editor.component';

describe('CommunityContentEditorComponent', () => {
  let fixture: ComponentFixture<CommunityContentEditorComponent>;
  let component: CommunityContentEditorComponent;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const textarea = (): HTMLTextAreaElement => root().querySelector('textarea')!;
  const toolbar = (): HTMLElement | null => root().querySelector('[role="toolbar"]');
  const kitEditor = (): GenericMarkdownEditor =>
    fixture.debugElement.query(By.directive(GenericMarkdownEditor))
      .componentInstance as GenericMarkdownEditor;
  const formatButton = (label: string): HTMLButtonElement =>
    Array.from(root().querySelectorAll<HTMLButtonElement>('generic-segmented button')).find(
      button => button.textContent?.trim() === label,
    )!;
  const ctrl = (key: string): KeyboardEvent =>
    new KeyboardEvent('keydown', { key, ctrlKey: true, bubbles: true, cancelable: true });

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityContentEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityContentEditorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('label', 'Contenido');
    fixture.detectChanges();
  });

  it('wraps the kit editor in its tabs variant, labelled and with translated tabs', () => {
    expect(kitEditor().variant()).toBe('tabs');
    expect(kitEditor().label()).toBe('Contenido');
    expect(kitEditor().writeLabel()).toBe('Escribir');
    expect(kitEditor().previewLabel()).toBe('Vista previa');
  });

  describe('with the format selector', () => {
    it('offers Markdown and HTML, bound to the format', () => {
      expect(formatButton('Markdown').getAttribute('aria-pressed')).toBe('true');

      formatButton('HTML').click();
      fixture.detectChanges();

      expect(component.format()).toBe('HTML');
      expect(formatButton('HTML').getAttribute('aria-pressed')).toBe('true');
    });

    it('starts on the format it is given', () => {
      fixture.componentRef.setInput('format', 'HTML');
      fixture.detectChanges();

      expect(formatButton('HTML').getAttribute('aria-pressed')).toBe('true');
    });

    it('does not change the format while disabled', () => {
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      formatButton('HTML').click();

      expect(component.format()).toBe('MARKDOWN');
    });

    it('keeps the toolbar on the left and the selector on the right of one bar', () => {
      const bar = root().querySelector('.format-bar');

      expect(Array.from(bar?.children ?? []).map(child => child.tagName.toLowerCase())).toEqual([
        'app-markdown-toolbar',
        'div',
      ]);
      expect(bar?.lastElementChild?.querySelector('generic-segmented')).not.toBeNull();
    });

    it('hides the toolbar and explains the safe subset behind an info button in HTML mode', () => {
      expect(toolbar()).not.toBeNull();
      expect(root().querySelector('.html-info')).toBeNull();

      formatButton('HTML').click();
      fixture.detectChanges();

      const info = root().querySelector('.html-info');
      expect(toolbar()).toBeNull();
      expect(root().querySelector('.format-bar generic-segmented')).not.toBeNull();
      expect(info?.getAttribute('aria-label')).toContain(
        'Solo se muestra un subconjunto seguro de HTML',
      );
      expect(info?.getAttribute('aria-label')).toContain('sin estilos');
    });

    it('previews in the selected format', () => {
      kitEditor().value.set('<table><tr><td>1</td></tr></table><script>alert(1)</script>');
      formatButton('HTML').click();
      kitEditor().mode.set('preview');
      fixture.detectChanges();

      const preview = fixture.debugElement.query(By.directive(CommunityMarkdownComponent));
      expect(preview.injector.get(CommunityMarkdownComponent).format()).toBe('html');
      expect((preview.nativeElement as HTMLElement).querySelector('td')?.textContent).toBe('1');
      expect((preview.nativeElement as HTMLElement).querySelector('script')).toBeNull();
    });
  });

  describe('without the format selector (comments)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('allowHtml', false);
      fixture.componentRef.setInput('format', 'HTML');
      fixture.detectChanges();
    });

    it('has no selector and no HTML hint, and always previews Markdown', () => {
      kitEditor().value.set('**negrita** <b>x</b>');
      kitEditor().mode.set('preview');
      fixture.detectChanges();

      expect(root().querySelector('generic-segmented')).toBeNull();
      expect(root().querySelector('.html-info')).toBeNull();
      const preview = fixture.debugElement.query(By.directive(CommunityMarkdownComponent));
      expect(preview.injector.get(CommunityMarkdownComponent).format()).toBe('markdown');
      expect((preview.nativeElement as HTMLElement).querySelector('strong')?.textContent).toBe(
        'negrita',
      );
      expect((preview.nativeElement as HTMLElement).querySelector('b')).toBeNull();
    });
  });

  describe('formatting bar', () => {
    it('shows on the Write tab in Markdown and hides on the Preview tab', () => {
      expect(toolbar()).not.toBeNull();

      kitEditor().mode.set('preview');
      fixture.detectChanges();
      expect(toolbar()).toBeNull();

      kitEditor().mode.set('write');
      fixture.detectChanges();
      expect(toolbar()).not.toBeNull();
    });

    it('targets the textarea of the kit editor by the id the editor exposes', () => {
      const bar = fixture.debugElement.query(By.directive(MarkdownToolbarComponent))
        .componentInstance as MarkdownToolbarComponent;
      expect(textarea().id).toBe(kitEditor().textareaId);
      expect(bar.textareaId()).toBe(kitEditor().textareaId);
    });

    it('formats the selection and updates the value through the textarea input event', () => {
      const changes = vi.fn();
      component.value.subscribe(changes);
      textarea().value = 'say hello now';
      textarea().setSelectionRange(4, 9);

      root().querySelector<HTMLButtonElement>('button[data-cmd="bold"]')!.click();
      fixture.detectChanges();

      expect(component.value()).toBe('say **hello** now');
      expect(changes).toHaveBeenCalledWith('say **hello** now');
      expect(textarea().value).toBe('say **hello** now');
      expect([textarea().selectionStart, textarea().selectionEnd]).toEqual([6, 11]);
    });

    it.each([
      ['b', '**word**'],
      ['i', '*word*'],
      ['k', '[word](https://)'],
    ])('applies Ctrl+%s from the textarea', (key, expected) => {
      textarea().value = 'word';
      textarea().setSelectionRange(0, 4);

      const event = ctrl(key);
      textarea().dispatchEvent(event);

      expect(event.defaultPrevented).toBe(true);
      expect(component.value()).toBe(expected);
    });

    it('ignores the shortcuts of any other field', () => {
      const other = document.createElement('input');
      root().appendChild(other);

      const event = ctrl('b');
      other.dispatchEvent(event);

      expect(event.defaultPrevented).toBe(false);
    });

    it('does nothing in HTML mode', () => {
      formatButton('HTML').click();
      fixture.detectChanges();
      textarea().value = 'word';
      textarea().setSelectionRange(0, 4);

      const event = ctrl('b');
      textarea().dispatchEvent(event);

      expect(event.defaultPrevented).toBe(false);
      expect(textarea().value).toBe('word');
    });

    it('is disabled with the editor', () => {
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      const buttons = Array.from(
        root().querySelectorAll<HTMLButtonElement>('[role="toolbar"] button'),
      );
      expect(buttons.length).toBeGreaterThan(0);
      expect(buttons.every(button => button.disabled)).toBe(true);
    });
  });

  describe('focus', () => {
    it('brings back the Write tab before focusing the textarea', () => {
      kitEditor().mode.set('preview');
      fixture.detectChanges();

      component.focus();
      fixture.detectChanges();

      expect(kitEditor().mode()).toBe('write');
      expect(document.activeElement).toBe(textarea());
    });
  });
});
