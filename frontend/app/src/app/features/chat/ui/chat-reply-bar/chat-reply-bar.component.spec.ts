import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatReplyBarComponent } from './chat-reply-bar.component';

describe('ChatReplyBarComponent', () => {
  let fixture: ComponentFixture<ChatReplyBarComponent>;
  let element: HTMLElement;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatReplyBarComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChatReplyBarComponent);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
  });

  function render(authorName: string | null, text: string): void {
    fixture.componentRef.setInput('authorName', authorName);
    fixture.componentRef.setInput('text', text);
    fixture.detectChanges();
  }

  it('says whom the next message answers and quotes what they wrote', () => {
    render('Ana Paz', 'prueba');

    expect(element.querySelector('.reply-bar-name')?.textContent?.trim()).toBe(
      'Respondiendo a Ana Paz',
    );
    expect(element.querySelector('.reply-bar-text')?.textContent?.trim()).toBe('prueba');
  });

  it('does not invent a name when the roster does not know the author', () => {
    render(null, 'prueba');

    expect(element.querySelector('.reply-bar-name')?.textContent?.trim()).toBe(
      'Respondiendo a un participante',
    );
  });

  it('is announced politely when it appears', () => {
    render('Ana Paz', 'prueba');

    expect(element.querySelector('.reply-bar')?.getAttribute('role')).toBe('status');
  });

  it('offers a named button that cancels the reply', () => {
    render('Ana Paz', 'prueba');
    let cancelled = 0;
    fixture.componentInstance.dismiss.subscribe(() => (cancelled += 1));

    const button = element.querySelector<HTMLButtonElement>('button');
    expect(button?.getAttribute('aria-label')).toBe('Cancelar respuesta');
    button?.click();

    expect(cancelled).toBe(1);
  });

  it('draws the cancel icon from the kit', () => {
    render('Ana Paz', 'prueba');

    expect(element.querySelector('button generic-icon')).not.toBeNull();
  });
});
