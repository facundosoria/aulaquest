import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { AssistantChatBodyComponent } from './assistant-chat-body.component';
import { AssistantChatTarget } from './assistant-chat.models';

const target: AssistantChatTarget = {
  id: 'help',
  label: 'Label',
  title: 'Title',
  legend: 'Legend',
  author: 'Author',
  icon: 'book',
  emptyTitle: 'Empty',
  emptyBody: 'Body',
  placeholder: 'Placeholder',
  maxLength: 100,
  available: true,
};

describe('AssistantChatBodyComponent', () => {
  let fixture: ComponentFixture<AssistantChatBodyComponent>;
  let host: HTMLElement;
  let sent: number;

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AssistantChatBodyComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AssistantChatBodyComponent);
    fixture.componentRef.setInput('target', target);
    host = fixture.nativeElement as HTMLElement;
    sent = 0;
    fixture.componentInstance.send.subscribe(() => sent++);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('sends on Enter and not on Shift+Enter, and never a blank draft', async () => {
    await render();
    const component = fixture.componentInstance;

    component.draft.set('   ');
    component.onComposerKeydown(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(sent).toBe(0);

    component.draft.set('hola');
    component.onComposerKeydown(new KeyboardEvent('keydown', { key: 'Enter', shiftKey: true }));
    expect(sent).toBe(0);

    component.onComposerKeydown(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(sent).toBe(1);
  });

  it('does not send while an answer is awaited', async () => {
    fixture.componentRef.setInput('sending', true);
    await render();

    fixture.componentInstance.draft.set('hola');
    fixture.componentInstance.submit();

    expect(sent).toBe(0);
    expect(host.querySelector('.assistant-chat-status')?.textContent).toContain('Author');
  });

  it('does not send to a target that is not available', async () => {
    fixture.componentRef.setInput('target', { ...target, available: false });
    await render();

    fixture.componentInstance.draft.set('hola');
    fixture.componentInstance.submit();

    expect(sent).toBe(0);
  });

  it('draws the carousel for a message with a guide and the text for one without', async () => {
    const guide = {
      featureNumber: '3.1',
      title: 'Redeem coins',
      stepCount: 1,
      location: [],
      steps: [{ kind: 'STEP' as const, number: 1, text: 'Tap here' }],
      suggestions: [{ label: 'More', message: 'Tell me more' }],
    };
    fixture.componentRef.setInput('messages', [
      { id: '1', from: 'me', text: 'hola' },
      {
        id: '2',
        from: 'them',
        text: 'fallback',
        guide,
        guideActions: {
          openScreen: (): void => undefined,
        },
      },
      { id: '3', from: 'them', text: 'plain answer' },
    ]);
    await render();

    expect(host.querySelectorAll('app-help-steps-carousel').length).toBe(1);
    const items = host.querySelectorAll('.assistant-chat-message');
    expect(items[1].classList.contains('has-guide')).toBe(true);
    expect(items[1].querySelector('.assistant-chat-text')).toBeNull();
    expect(items[2].querySelector('.assistant-chat-text')?.textContent).toBe('plain answer');

    // The follow-up questions of the guide are not drawn as buttons under the card.
    expect(
      Array.from(host.querySelectorAll('button')).some(b => b.textContent?.includes('More')),
    ).toBe(false);
    // No Help Center callback in the actions: its button does not exist.
    expect(
      Array.from(host.querySelectorAll('button')).some(b =>
        b.textContent?.includes('Centro de ayuda'),
      ),
    ).toBe(false);
  });

  it('shows the typing indicator only while an answer is awaited', async () => {
    await render();
    expect(host.querySelector('.assistant-chat-typing')).toBeNull();
    fixture.componentRef.setInput('sending', true);
    await render();
    expect(host.querySelector('.assistant-chat-typing')).not.toBeNull();
  });
});
