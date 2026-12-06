import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTopbar } from './topbar';

@Component({
  imports: [GenericTopbar],
  template: `
    <generic-topbar
      [notifications]="notifications()"
      [messages]="messages()"
      (notificationsClick)="clicks.push('bell')"
      (messagesClick)="clicks.push('chat')"
    >
      <span class="start-content">Inicio</span>
      <button end class="end-content" type="button">Cuenta</button>
    </generic-topbar>
  `,
})
class Host {
  readonly notifications = signal<number | null>(3);
  readonly messages = signal<number | null>(0);
  readonly clicks: string[] = [];
}

describe('GenericTopbar', () => {
  const setup = () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const buttons = () => Array.from(root.querySelectorAll<HTMLButtonElement>('button.action'));
    return { fixture, root, buttons };
  };

  it('projects the start content and the end slot after the actions', () => {
    const { root } = setup();
    expect(root.querySelector('.start .start-content')).toBeTruthy();
    expect(root.querySelector('.end .end-content')).toBeTruthy();
    const end = root.querySelector('.end') as HTMLElement;
    expect(end.lastElementChild?.classList).toContain('end-content');
  });

  it('shows the unread count and puts it in the accessible name', () => {
    const { buttons, root } = setup();
    const [chat, bell] = buttons();
    expect(bell.getAttribute('aria-label')).toBe('Notificaciones, 3 sin leer');
    expect(bell.querySelector('.count')?.textContent?.trim()).toBe('3');
    expect(chat.getAttribute('aria-label')).toBe('Mensajes');
    expect(chat.querySelector('.count')).toBeNull();
    expect(root.querySelectorAll('.count[aria-hidden="true"]')).toHaveLength(1);
  });

  it('caps the counter at 99+', () => {
    const { fixture, buttons } = setup();
    fixture.componentInstance.notifications.set(250);
    fixture.detectChanges();
    expect(buttons()[1].querySelector('.count')?.textContent?.trim()).toBe('99+');
    expect(buttons()[1].getAttribute('aria-label')).toBe('Notificaciones, 99+ sin leer');
  });

  it('hides a button whose count is null', () => {
    const { fixture, buttons } = setup();
    fixture.componentInstance.notifications.set(null);
    fixture.componentInstance.messages.set(null);
    fixture.detectChanges();
    expect(buttons()).toHaveLength(0);
  });

  it('emits when each button is clicked', () => {
    const { fixture, buttons } = setup();
    buttons()[0].click();
    buttons()[1].click();
    expect(fixture.componentInstance.clicks).toEqual(['chat', 'bell']);
  });
});
