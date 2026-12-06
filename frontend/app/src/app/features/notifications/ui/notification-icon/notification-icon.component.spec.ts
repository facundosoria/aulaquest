import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericIcon } from '@2026-p4-fe/ui';

import { NotificationIconComponent } from './notification-icon.component';

describe('NotificationIconComponent', () => {
  it('updates the moderation tone when params change on the same instance', () => {
    const fixture = TestBed.createComponent(NotificationIconComponent);
    fixture.componentRef.setInput('category', 'SISTEMA');
    fixture.componentRef.setInput('notificationType', 'COMMUNITY_CONTENT_MODERATED');
    fixture.componentRef.setInput('params', { action: 'LOCK' });
    fixture.detectChanges();

    const icon = fixture.debugElement.query(By.directive(GenericIcon))
      .componentInstance as GenericIcon;
    const root = fixture.nativeElement as HTMLElement;
    const tile = root.querySelector<HTMLElement>('.tile');
    expect(icon.name()).toBe('chat');
    expect(tile?.getAttribute('data-tone')).toBe('danger');
    expect(tile?.getAttribute('aria-hidden')).toBe('true');

    fixture.componentRef.setInput('params', { action: 'UNLOCK' });
    fixture.detectChanges();

    expect(icon.name()).toBe('chat');
    expect(tile?.getAttribute('data-tone')).toBe('info');
  });

  it('keeps the category fallback when new inputs are omitted', () => {
    const fixture = TestBed.createComponent(NotificationIconComponent);
    fixture.componentRef.setInput('category', 'COMUNIDAD');
    fixture.detectChanges();

    const icon = fixture.debugElement.query(By.directive(GenericIcon))
      .componentInstance as GenericIcon;
    const root = fixture.nativeElement as HTMLElement;
    const tile = root.querySelector<HTMLElement>('.tile');
    expect(icon.name()).toBe('users');
    expect(tile?.getAttribute('data-tone')).toBe('info');
    expect(tile?.getAttribute('aria-hidden')).toBe('true');
  });
});
