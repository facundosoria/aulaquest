import '@angular/compiler';
import { Component, signal, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { ChatEmojiComposerDirective } from './chat-emoji-composer.directive';

@Component({
  standalone: true,
  imports: [ChatEmojiComposerDirective],
  template: `
    <form appChatEmojiComposer>
      <input maxlength="10" [value]="value()" (input)="value.set($any($event.target).value)" />
    </form>
  `,
})
class HostComponent {
  readonly value = signal('');
  readonly guard = viewChild.required(ChatEmojiComposerDirective);
}

describe('ChatEmojiComposerDirective', () => {
  let fixture: ComponentFixture<HostComponent>;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.resetTestingModule();
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
  });

  function field(): HTMLInputElement {
    return (fixture.nativeElement as HTMLElement).querySelector('input')!;
  }

  function type(text: string, caret = text.length): void {
    field().value = text;
    field().setSelectionRange(caret, caret);
    field().dispatchEvent(new Event('input', { bubbles: true }));
  }

  function paste(text: string): Event {
    const event = new Event('paste', { bubbles: true, cancelable: true });
    Object.defineProperty(event, 'clipboardData', { value: { getData: () => text } });
    field().dispatchEvent(event);
    return event;
  }

  it('leaves typed text alone when every emoji in it is on the list', () => {
    type('hola 👍');

    expect(field().value).toBe('hola 👍');
    expect(fixture.componentInstance.value()).toBe('hola 👍');
    expect(fixture.componentInstance.guard().removed()).toBe(false);
  });

  it('takes a refused emoji out of what is typed, keeps the caret and tells the owner of the field', () => {
    type('ho🦄la', 4);

    expect(field().value).toBe('hola');
    expect(field().selectionStart).toBe(2);
    expect(fixture.componentInstance.value()).toBe('hola');
    expect(fixture.componentInstance.guard().removed()).toBe(true);
  });

  it('clears the notice after a few seconds', () => {
    type('🦄');

    vi.advanceTimersByTime(5000);

    expect(fixture.componentInstance.guard().removed()).toBe(false);
  });

  it('pastes the text without the refused emojis, at the caret', () => {
    type('ab', 1);

    const event = paste('🍕x👍');

    expect(event.defaultPrevented).toBe(true);
    expect(field().value).toBe('ax👍b');
    expect(field().selectionStart).toBe(4);
    expect(fixture.componentInstance.guard().removed()).toBe(true);
  });

  it('does not grow the field past its limit when pasting', () => {
    type('12345678');

    paste('abcdef');

    expect(field().value).toBe('12345678ab');
  });

  it('writes a picked emoji over the selection and leaves the focus in the field', () => {
    type('hello');
    field().setSelectionRange(1, 3);

    fixture.componentInstance.guard().insert('😀');

    expect(field().value).toBe('h😀lo');
    expect(fixture.componentInstance.value()).toBe('h😀lo');
    expect(field().selectionStart).toBe(3);
    expect(document.activeElement).toBe(field());
  });
});
