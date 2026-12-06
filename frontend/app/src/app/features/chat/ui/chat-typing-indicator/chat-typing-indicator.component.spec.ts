import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by the test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { elementOf } from '../../../../testing/dom.testing';
import { ChatTypingIndicatorComponent } from './chat-typing-indicator.component';

describe('ChatTypingIndicatorComponent', () => {
  let fixture: ComponentFixture<ChatTypingIndicatorComponent>;

  function create(active: boolean): HTMLElement {
    fixture = TestBed.createComponent(ChatTypingIndicatorComponent);
    fixture.componentRef.setInput('active', active);
    fixture.detectChanges();
    return elementOf(fixture);
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChatTypingIndicatorComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('opens and announces once, with three dots hidden from screen readers', () => {
    const host = create(true);

    expect(host.getAttribute('role')).toBe('status');
    expect(host.classList.contains('chat-typing-active')).toBe(true);
    expect(host.querySelector('.chat-typing-announcement')?.textContent?.trim()).toBe(
      'escribiendo',
    );
    expect(host.querySelector('.chat-typing-content')?.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelectorAll('.chat-typing-dot').length).toBe(3);
  });

  it('stays in the page, closed and silent, while nobody writes', () => {
    const host = create(false);

    expect(host.getAttribute('role')).toBe('status');
    expect(host.classList.contains('chat-typing-active')).toBe(false);
    expect(host.querySelector('.chat-typing-announcement')).toBeNull();
    expect(host.querySelector('.chat-typing-content')).not.toBeNull();
  });
});
