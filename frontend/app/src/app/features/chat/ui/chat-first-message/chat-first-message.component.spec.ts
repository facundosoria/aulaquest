import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChatFirstMessageComponent } from './chat-first-message.component';

describe('ChatFirstMessageComponent', () => {
  let fixture: ComponentFixture<ChatFirstMessageComponent>;

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const sendButton = (): HTMLButtonElement | null =>
    element().querySelector<HTMLButtonElement>('.first-message-send button');

  beforeEach(async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChatFirstMessageComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChatFirstMessageComponent);
    fixture.componentRef.setInput('name', 'Ana Pérez');
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture?.destroy();
    TestBed.resetTestingModule();
  });

  it('names the person and does not send an empty message', () => {
    expect(element().textContent).toContain('Escribile a Ana Pérez');
    expect(sendButton()?.disabled).toBe(true);

    fixture.componentInstance.text.set('   ');
    fixture.detectChanges();

    expect(sendButton()?.disabled).toBe(true);
  });

  it('sends the text trimmed', () => {
    const sent = vi.fn();
    fixture.componentInstance.send.subscribe(sent);
    fixture.componentInstance.text.set('  Hola, ¿te puedo consultar algo?  ');
    fixture.detectChanges();

    sendButton()?.click();

    expect(sent).toHaveBeenCalledWith('Hola, ¿te puedo consultar algo?');
  });

  it('waits while busy and shows why the last attempt failed', () => {
    fixture.componentInstance.text.set('Hola');
    fixture.componentRef.setInput('busy', true);
    fixture.componentRef.setInput('error', 'Tu solicitud sigue esperando.');
    fixture.detectChanges();

    expect(sendButton()?.disabled).toBe(true);
    expect(element().textContent).toContain('Tu solicitud sigue esperando.');
  });

  it('lets the person give the message up', () => {
    const cancelled = vi.fn();
    fixture.componentInstance.cancelled.subscribe(cancelled);

    element().querySelector<HTMLButtonElement>('.first-message-actions button')?.click();

    expect(cancelled).toHaveBeenCalled();
  });
});
