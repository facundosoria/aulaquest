import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericWidgetLayout } from '../widget/widget.models';
import { GenericWidgetCard } from './widget-card';

@Component({
  imports: [GenericWidgetCard],
  template: `
    <generic-widget-card
      [title]="title()"
      [count]="count()"
      [size]="size()"
      [actionLabel]="actionLabel()"
      [loading]="loading()"
      [empty]="empty()"
      (actionClicked)="actionCount = actionCount + 1"
      (menuClicked)="menuCount = menuCount + 1"
    >
      <p class="body-content">Body content</p>
      <p widgetEmpty class="empty-content">Empty state</p>
    </generic-widget-card>
  `,
})
class HostComponent {
  readonly title = signal('Desafíos pendientes');
  readonly count = signal<string | number | null>(3);
  readonly size = signal<GenericWidgetLayout>('2x1');
  readonly actionLabel = signal('Ver desafíos');
  readonly loading = signal(false);
  readonly empty = signal(false);
  actionCount = 0;
  menuCount = 0;
}

describe('GenericWidgetCard', () => {
  it('renders title, count, action link (from 2 cols), menu button, and body', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.wc-title-text')?.textContent?.trim()).toBe('Desafíos pendientes');
    expect(el.querySelector('.wc-count')?.textContent?.trim()).toBe('· 3');
    expect(el.querySelector('.wc-action')?.textContent?.trim()).toBe('Ver desafíos');
    expect(el.querySelector('.wc-menu')?.getAttribute('aria-label')).toBe(
      'Opciones de Desafíos pendientes',
    );
    expect(el.querySelector('.body-content')).toBeTruthy();
    expect(el.querySelector('.empty-content')).toBeNull();
  });

  it('hides the header action link on 1-column sizes (1x1 and 1x2)', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.size.set('1x1');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.wc-action')).toBeNull();

    fixture.componentInstance.size.set('1x2');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.wc-action')).toBeNull();
  });

  it('emits actionClicked and menuClicked', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    (el.querySelector('.wc-action') as HTMLButtonElement).click();
    (el.querySelector('.wc-menu') as HTMLButtonElement).click();

    expect(fixture.componentInstance.actionCount).toBe(1);
    expect(fixture.componentInstance.menuCount).toBe(1);
  });

  it('renders skeleton when loading and empty slot when empty', () => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.wc-skeleton')).toBeTruthy();
    expect(el.querySelector('.body-content')).toBeNull();

    fixture.componentInstance.loading.set(false);
    fixture.componentInstance.empty.set(true);
    fixture.detectChanges();

    expect(el.querySelector('.wc-skeleton')).toBeNull();
    expect(el.querySelector('.empty-content')).toBeTruthy();
  });
});
