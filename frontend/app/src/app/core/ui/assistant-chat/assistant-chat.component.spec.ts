import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../i18n/i18n-testing';
import { AssistantChatTarget } from './assistant-chat.models';
import { AssistantChatComponent } from './assistant-chat.component';

const target = (id: string, overrides: Partial<AssistantChatTarget> = {}): AssistantChatTarget => ({
  id,
  label: `Label ${id}`,
  title: `Title ${id}`,
  legend: `Legend ${id}`,
  author: `Author ${id}`,
  icon: 'book',
  emptyTitle: `Empty ${id}`,
  emptyBody: `Body ${id}`,
  placeholder: `Placeholder ${id}`,
  maxLength: 100,
  available: true,
  ...overrides,
});

describe('AssistantChatComponent', () => {
  let fixture: ComponentFixture<AssistantChatComponent>;
  let host: HTMLElement;

  async function render(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  function setup(chatTarget: AssistantChatTarget, open = true): void {
    fixture = TestBed.createComponent(AssistantChatComponent);
    fixture.componentRef.setInput('target', chatTarget);
    fixture.componentRef.setInput('open', open);
    host = fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AssistantChatComponent],
      providers: [provideSpanishI18n()],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  it('shows only the launcher while closed', async () => {
    setup(target('help'), false);
    await render();

    expect(host.querySelector('.assistant-chat-panel')).toBeNull();
    expect(host.querySelector('.assistant-chat-launcher')).not.toBeNull();
  });

  it('draws the title and the empty log of its target', async () => {
    setup(target('help'));
    await render();

    expect(host.querySelector('.assistant-chat-title')?.textContent).toContain('Title help');
    expect(host.querySelector('generic-empty-state')?.textContent).toContain('Body help');
  });

  it('shows the question on its way and the failure of the last one', async () => {
    setup(target('help'));
    fixture.componentRef.setInput('pending', 'Mi pregunta');
    fixture.componentRef.setInput('notice', { tone: 'danger', text: 'Algo falló' });
    await render();

    expect(host.querySelector('.assistant-chat-message.is-mine')?.textContent).toContain(
      'Mi pregunta',
    );
    expect(host.querySelector('generic-callout')?.textContent).toContain('Algo falló');
  });

  it('closes with Escape', async () => {
    setup(target('help'));
    await render();

    fixture.componentInstance.close();
    await render();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(host.querySelector('.assistant-chat-panel')).toBeNull();
  });
});
