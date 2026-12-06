import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericSidebar } from './sidebar';

describe('GenericSidebar', () => {
  it('renders labelled links and marks the current page', () => {
    const fixture = TestBed.createComponent(GenericSidebar);
    fixture.componentRef.setInput('items', [
      { id: 'home', path: '/home', label: 'Home', icon: 'home' },
      { id: 'chat', path: '/chat', label: 'Chat', icon: 'chat', count: 3 },
    ]);
    fixture.componentRef.setInput('activeId', 'home');
    fixture.detectChanges();
    const nav = fixture.nativeElement.querySelector('nav') as HTMLElement;
    const links = [...nav.querySelectorAll('a')] as HTMLAnchorElement[];
    expect(nav.getAttribute('aria-label')).toBe('Navegación principal');
    expect(links[0].getAttribute('aria-label')).toBe('Home');
    expect(links[0].getAttribute('aria-current')).toBe('page');
    expect(links[1].getAttribute('aria-current')).toBeNull();
    expect(links[1].getAttribute('aria-label')).toBe('Chat, 3');
    expect(links[1].querySelector('.tpi-nav-count')?.textContent).toContain('3');
  });

  it('can delegate navigation to a client-side router without reloading', () => {
    const fixture = TestBed.createComponent(GenericSidebar);
    const item = { id: 'home', path: '/home', label: 'Home', icon: 'home' };
    fixture.componentRef.setInput('items', [item]);
    fixture.componentRef.setInput('nativeNavigation', false);
    fixture.detectChanges();
    const link = fixture.nativeElement.querySelector('a') as HTMLAnchorElement;
    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(true);
  });

  it('emits the selected destination', () => {
    const fixture = TestBed.createComponent(GenericSidebar);
    const item = { id: 'home', path: '#home', label: 'Home', icon: 'home' };
    fixture.componentRef.setInput('items', [item]);
    fixture.detectChanges();
    const selected = vi.fn();
    fixture.componentInstance.itemClick.subscribe(selected);
    (fixture.nativeElement.querySelector('a') as HTMLAnchorElement).click();
    expect(selected).toHaveBeenCalledWith(item);
  });

  function setupRouted() {
    const fixture = TestBed.createComponent(GenericSidebar);
    const item = { id: 'home', path: '/home', label: 'Home', icon: 'home' };
    fixture.componentRef.setInput('items', [item]);
    fixture.componentRef.setInput('nativeNavigation', false);
    fixture.detectChanges();
    const selected = vi.fn();
    fixture.componentInstance.itemClick.subscribe(selected);
    const link = fixture.nativeElement.querySelector('a') as HTMLAnchorElement;
    return { link, selected };
  }

  it.each([
    ['Ctrl', { ctrlKey: true }],
    ['Cmd', { metaKey: true }],
    ['Shift', { shiftKey: true }],
  ])('lets %s-click open in a new tab or window instead of intercepting', (_name, modifier) => {
    const { link, selected } = setupRouted();
    const click = new MouseEvent('click', { bubbles: true, cancelable: true, ...modifier });
    link.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(false);
    expect(selected).not.toHaveBeenCalled();
  });

  it('does not intercept a middle click, which browsers send as auxclick', () => {
    const { link, selected } = setupRouted();
    const middle = new MouseEvent('auxclick', { bubbles: true, cancelable: true, button: 1 });
    link.dispatchEvent(middle);
    expect(middle.defaultPrevented).toBe(false);
    expect(selected).not.toHaveBeenCalled();
  });

  it('treats the string "false" as false for nativeNavigation', () => {
    const fixture = TestBed.createComponent(GenericSidebar);
    fixture.componentRef.setInput('items', [
      { id: 'home', path: '/home', label: 'Home', icon: 'home' },
    ]);
    fixture.componentRef.setInput('nativeNavigation', 'false');
    fixture.detectChanges();
    const link = fixture.nativeElement.querySelector('a') as HTMLAnchorElement;
    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(true);
  });

  it('renders secondary items in their own group with the same markup', () => {
    const fixture = TestBed.createComponent(GenericSidebar);
    fixture.componentRef.setInput('items', [
      { id: 'home', path: '/home', label: 'Home', icon: 'home' },
    ]);
    fixture.componentRef.setInput('secondaryItems', [
      { id: 'settings', path: '/settings', label: 'Settings', icon: 'sliders', count: 2 },
    ]);
    fixture.componentRef.setInput('activeId', 'settings');
    fixture.detectChanges();
    const secondary = fixture.nativeElement.querySelector('.tpi-sidebar-secondary') as HTMLElement;
    const link = secondary.querySelector('a') as HTMLAnchorElement;
    expect(link.getAttribute('aria-label')).toBe('Settings, 2');
    expect(link.getAttribute('aria-current')).toBe('page');
    expect(fixture.nativeElement.querySelectorAll('.tpi-sidebar-primary a')).toHaveLength(1);
  });
});
