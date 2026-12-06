import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatMessageReportModalComponent } from './chat-message-report-modal.component';

describe('ChatMessageReportModalComponent', () => {
  let fixture: ComponentFixture<ChatMessageReportModalComponent>;
  let component: ChatMessageReportModalComponent;

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatMessageReportModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatMessageReportModalComponent);
    component = fixture.componentInstance;
    Object.defineProperty(component, 'messageId', {
      value: () => 'target-msg-123',
      configurable: true,
    });
    fixture.detectChanges();
  });

  it('initializes with invalid state when no reason is selected', () => {
    expect(component.canSubmit()).toBe(false);
  });

  it('shows error if submitted without choosing a reason', () => {
    component.submit({ preventDefault: vi.fn() } as unknown as SubmitEvent);

    expect(component.reasonError()).toBe('Seleccioná un motivo');
    expect(component.canSubmit()).toBe(false);
  });

  it('blocks submission and exposes commentError when comment length exceeds 500 characters', () => {
    const submitted = vi.fn();
    component.submitted.subscribe(submitted);

    component.selectedReason.set('HARASSMENT');
    component.comment.set('a'.repeat(501));

    expect(component.canSubmit()).toBe(false);
    expect(component.commentError()).toBe('El comentario no puede superar los 500 caracteres.');

    component.submit({ preventDefault: vi.fn() } as unknown as SubmitEvent);
    expect(submitted).not.toHaveBeenCalled();

    const shortcutEvent = { preventDefault: vi.fn() } as unknown as Event;
    component.submitFromShortcut(shortcutEvent);
    expect(submitted).not.toHaveBeenCalled();
    expect(shortcutEvent.preventDefault).toHaveBeenCalled();
  });

  it('emits messageId and selected reason category when valid', () => {
    const submitted = vi.fn();
    component.submitted.subscribe(submitted);

    component.selectedReason.set('HARASSMENT');
    component.comment.set('  Mensaje agresivo en el canal.  ');

    component.submit({ preventDefault: vi.fn() } as unknown as SubmitEvent);

    expect(submitted).toHaveBeenCalledWith({
      messageId: 'target-msg-123',
      payload: {
        reason: 'HARASSMENT',
        comment: 'Mensaje agresivo en el canal.',
      },
    });
  });

  it('emits payload without comment when comment is empty or blank', () => {
    const submitted = vi.fn();
    component.submitted.subscribe(submitted);

    component.selectedReason.set('SPAM');
    component.comment.set('   ');

    component.submit({ preventDefault: vi.fn() } as unknown as SubmitEvent);

    expect(submitted).toHaveBeenCalledWith({
      messageId: 'target-msg-123',
      payload: {
        reason: 'SPAM',
      },
    });
  });

  it('submits from keyboard shortcut Ctrl+Enter when valid', () => {
    const submitted = vi.fn();
    const event = { preventDefault: vi.fn() } as unknown as Event;
    component.submitted.subscribe(submitted);

    component.selectedReason.set('HATE_SPEECH');
    component.submitFromShortcut(event);

    expect(submitted).toHaveBeenCalledOnce();
    expect(event.preventDefault).toHaveBeenCalled();
  });

  it('emits cancelled output on modal close', () => {
    const cancelled = vi.fn();
    component.cancelled.subscribe(cancelled);

    component.cancelled.emit();

    expect(cancelled).toHaveBeenCalledOnce();
  });
});
