import { HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ASSISTANT_HELP_OFFER,
  AssistantHelpOffer,
} from '../../../../core/ui/assistant-chat/assistant-chat-help';
import { AssistantChatMessage } from '../../../../core/ui/assistant-chat/assistant-chat.models';
import { AgentChat, AgentChatSources } from '../../data-access/agent-chat.models';
import { AgentChatService } from '../../data-access/agent-chat.service';
import { CourseAgentChatComponent } from './course-agent-chat.component';

class AgentChatServiceStub {
  readonly value = signal<AgentChat | undefined>({
    available: true,
    remainingQuestions: 3,
    messages: [],
  });

  chat(): HttpResourceRef<AgentChat | undefined> {
    return {
      value: this.value,
      hasValue: () => this.value() !== undefined,
      reload: vi.fn(),
    } as unknown as HttpResourceRef<AgentChat | undefined>;
  }

  /** No sources: the chat asks with all the material, so the help destination is all that varies. */
  sources(): HttpResourceRef<AgentChatSources | undefined> {
    return {
      value: signal(undefined),
      hasValue: () => false,
      status: signal('resolved'),
      error: signal(undefined),
      reload: vi.fn(),
    } as unknown as HttpResourceRef<AgentChatSources | undefined>;
  }
}

function helpOffer(): AssistantHelpOffer & { visible: ReturnType<typeof signal<boolean>> } {
  return {
    visible: signal(true),
    target: signal({
      id: 'help',
      label: 'Ayuda',
      title: 'Ayuda de la plataforma',
      legend: 'Te explico cómo usar la plataforma.',
      author: 'Ayuda',
      icon: 'book' as const,
      emptyTitle: 'Vacío',
      emptyBody: 'Cuerpo',
      placeholder: 'Preguntá…',
      maxLength: 2000,
      available: true,
    }),
    messages: signal<readonly AssistantChatMessage[]>([
      { id: 'h1', from: 'them', text: 'Respuesta de ayuda' },
    ]),
    pending: signal(null),
    sending: signal(false),
    notice: signal(null),
    draft: signal(''),
    setDraft: vi.fn(),
    send: vi.fn(),
  };
}

describe('CourseAgentChatComponent with the help bot as a destination', () => {
  let fixture: ComponentFixture<CourseAgentChatComponent>;
  let host: HTMLElement;
  let offer: ReturnType<typeof helpOffer>;

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function setup(withOffer: boolean): Promise<void> {
    offer = helpOffer();
    await TestBed.configureTestingModule({
      imports: [CourseAgentChatComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideRouter([]),
        { provide: AgentChatService, useClass: AgentChatServiceStub },
        ...(withOffer ? [{ provide: ASSISTANT_HELP_OFFER, useValue: offer }] : []),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(CourseAgentChatComponent);
    fixture.componentRef.setInput('cohortId', 'c1');
    host = fixture.nativeElement as HTMLElement;
    await render();
    host.querySelector<HTMLButtonElement>('.agent-chat-launcher')?.click();
    await render();
  }

  afterEach(() => {
    sessionStorage.clear();
    TestBed.resetTestingModule();
  });

  describe('when the app offers it', () => {
    beforeEach(() => setup(true));

    it('draws the selector and starts on the course agent', () => {
      expect(host.querySelector('generic-segmented')).not.toBeNull();
      expect(host.querySelector('.agent-chat-title')?.textContent).toContain('Agente');
      expect(host.querySelector('app-assistant-chat-body')).toBeNull();
    });

    it('shows the help conversation when Ayuda is picked, and the agent again on Material', async () => {
      fixture.componentInstance.pick('help');
      await render();

      expect(host.querySelector('.agent-chat-title')?.textContent).toContain(
        'Ayuda de la plataforma',
      );
      expect(host.querySelector('app-assistant-chat-body')?.textContent).toContain(
        'Respuesta de ayuda',
      );
      expect(host.querySelector('.agent-chat-usage')).toBeNull();

      fixture.componentInstance.pick('agent');
      await render();

      expect(host.querySelector('app-assistant-chat-body')).toBeNull();
      expect(host.querySelector('.agent-chat-usage')).not.toBeNull();
    });

    it('hands what is written and the sending to the help offer', async () => {
      fixture.componentInstance.pick('help');
      await render();

      const input = host.querySelector<HTMLTextAreaElement>('app-assistant-chat-body textarea');
      input!.value = '¿Cómo canjeo monedas?';
      input!.dispatchEvent(new Event('input'));
      await render();
      expect(offer.setDraft).toHaveBeenCalledWith('¿Cómo canjeo monedas?');

      host.querySelector<HTMLButtonElement>('.assistant-chat-send')?.click();
      expect(offer.send).toHaveBeenCalledTimes(1);
    });

    it('goes back to the agent, with no selector, when the help is no longer offered', async () => {
      fixture.componentInstance.pick('help');
      await render();

      offer.visible.set(false);
      await render();

      expect(host.querySelector('generic-segmented')).toBeNull();
      expect(host.querySelector('app-assistant-chat-body')).toBeNull();
      expect(host.querySelector('.agent-chat-usage')).not.toBeNull();
    });
  });

  it('draws no selector when the app offers no help', async () => {
    await setup(false);

    expect(host.querySelector('generic-segmented')).toBeNull();
    expect(host.querySelector('.agent-chat-usage')).not.toBeNull();
  });
});
