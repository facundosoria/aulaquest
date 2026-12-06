import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericChat } from './chat';

describe('GenericChat', () => {
  it('renders the participant, status, and message direction', () => {
    const fixture = TestBed.createComponent(GenericChat);
    fixture.componentRef.setInput('name', 'Ada');
    fixture.componentRef.setInput('status', 'Online');
    fixture.componentRef.setInput('messages', [
      { id: '1', text: 'Hello', from: 'them' },
      { id: '2', text: 'Hi', from: 'me' },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Ada');
    expect(fixture.nativeElement.textContent).toContain('Online');
    expect(fixture.nativeElement.textContent).toContain('Hello');
    expect(fixture.nativeElement.querySelectorAll('.tpi-user')).toHaveLength(1);
    expect(fixture.nativeElement.querySelectorAll('.tpi-bot')).toHaveLength(1);
  });

  it('keeps the default mode read-only', () => {
    const fixture = TestBed.createComponent(GenericChat);
    fixture.componentRef.setInput('messages', [{ text: 'Hello', from: 'them' }]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('textarea')).toBeNull();
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
  });

  it('emits edited messages and supports role labels', () => {
    const fixture = TestBed.createComponent(GenericChat);
    const component = fixture.componentInstance;
    const change = vi.fn();
    component.messagesChange.subscribe(change);
    fixture.componentRef.setInput('editable', true);
    fixture.componentRef.setInput('roleLabels', { me: 'Student', them: 'Teacher' });
    fixture.componentRef.setInput('messages', [{ text: 'Hello', from: 'them' }]);
    fixture.detectChanges();
    const textarea = fixture.nativeElement.querySelector('textarea') as HTMLTextAreaElement;
    textarea.value = 'Updated';
    textarea.dispatchEvent(new Event('input'));
    expect(change).toHaveBeenCalledWith([{ text: 'Updated', from: 'them' }]);
    expect(textarea.getAttribute('aria-label')).toBe('Mensaje 1 de Teacher');
  });

  it('emits add and disables adding at the configured limit', () => {
    const fixture = TestBed.createComponent(GenericChat);
    const component = fixture.componentInstance;
    const added = vi.fn();
    component.messageAdd.subscribe(added);
    fixture.componentRef.setInput('editable', true);
    fixture.componentRef.setInput('maxMessages', 1);
    fixture.componentRef.setInput('messages', [{ text: 'Hello', from: 'them' }]);
    fixture.detectChanges();
    const add = fixture.nativeElement.querySelector('.tpi-chat-add') as HTMLButtonElement;
    expect(add.disabled).toBe(true);
    expect(added).not.toHaveBeenCalled();
  });

  it('marks empty messages invalid and emits role changes and removals', () => {
    const fixture = TestBed.createComponent(GenericChat);
    const component = fixture.componentInstance;
    const change = vi.fn();
    const removed = vi.fn();
    component.messagesChange.subscribe(change);
    component.messageRemove.subscribe(removed);
    fixture.componentRef.setInput('editable', true);
    fixture.componentRef.setInput('messages', [
      { text: '', from: 'them' },
      { text: 'Hi', from: 'me' },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.tpi-chat-editor-error')).not.toBeNull();
    (fixture.nativeElement.querySelector('.tpi-chat-action') as HTMLButtonElement).click();
    expect(change).toHaveBeenCalledWith([
      { text: '', from: 'me' },
      { text: 'Hi', from: 'me' },
    ]);
    (fixture.nativeElement.querySelectorAll('.tpi-chat-action')[1] as HTMLButtonElement).click();
    expect(removed).toHaveBeenCalledWith(0);
  });
});
