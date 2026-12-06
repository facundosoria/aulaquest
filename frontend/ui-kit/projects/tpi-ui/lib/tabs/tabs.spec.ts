import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericTabs } from './tabs';

describe('GenericTabs', () => {
  function setup(prefix?: string) {
    const fixture = TestBed.createComponent(GenericTabs);
    fixture.componentRef.setInput('tabs', [
      { id: 'profile', label: 'Profile' },
      { id: 'security', label: 'Security' },
    ]);
    if (prefix) fixture.componentRef.setInput('idPrefix', prefix);
    fixture.componentRef.setInput('activeId', 'profile');
    fixture.detectChanges();
    return fixture;
  }

  it('links each tab to a host-rendered panel with stable IDs', () => {
    const fixture = setup('account');
    const tabs = fixture.nativeElement.querySelectorAll('[role="tab"]') as NodeListOf<HTMLElement>;
    expect(tabs[0].id).toBe('account-tab-profile');
    expect(tabs[0].getAttribute('aria-controls')).toBe('account-panel-profile');
    expect(tabs[1].id).toBe('account-tab-security');
    expect(tabs[1].getAttribute('aria-controls')).toBe('account-panel-security');
  });

  it('generates unique prefixes for separate tablists', () => {
    const first = setup().nativeElement.querySelector('[role="tab"]') as HTMLElement;
    const second = setup().nativeElement.querySelector('[role="tab"]') as HTMLElement;
    expect(first.id).not.toBe(second.id);
  });

  it('paints the rule inside the scroller so the tabs cannot overflow it vertically', () => {
    const fixture = setup();
    const list = fixture.nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    const tab = fixture.nativeElement.querySelector('[role="tab"]') as HTMLElement;
    expect(getComputedStyle(list).boxShadow).toContain('inset');
    expect(getComputedStyle(list).borderBottomWidth).toBe('0px');
    expect(getComputedStyle(tab).marginBottom).toBe('0px');
  });

  it('selects the next tab with ArrowRight and emits the change', () => {
    const fixture = setup();
    const handler = vi.fn();
    fixture.componentInstance.tabChange.subscribe(handler);
    const tab = fixture.nativeElement.querySelector('[role="tab"]') as HTMLButtonElement;
    tab.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeId()).toBe('security');
    expect(handler).toHaveBeenCalledWith({ id: 'security', label: 'Security' });
  });

  function setupThree() {
    const fixture = TestBed.createComponent(GenericTabs);
    fixture.componentRef.setInput('tabs', [
      { id: 'one', label: 'One' },
      { id: 'two', label: 'Two', disabled: true },
      { id: 'three', label: 'Three' },
      { id: 'four', label: 'Four' },
    ]);
    fixture.componentRef.setInput('activeId', 'one');
    fixture.detectChanges();
    const tab = (id: string) =>
      fixture.nativeElement.querySelector(`[data-tab-id="${id}"]`) as HTMLButtonElement;
    const press = (id: string, key: string) => {
      tab(id).dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
      fixture.detectChanges();
    };
    return { fixture, tab, press };
  }

  it('moves from the focused tab, not from the selected one', () => {
    const { fixture, press } = setupThree();
    press('three', 'ArrowRight');
    expect(fixture.componentInstance.activeId()).toBe('four');
  });

  it('jumps to the first and last enabled tab with Home and End', () => {
    const { fixture, tab, press } = setupThree();
    press('one', 'End');
    expect(fixture.componentInstance.activeId()).toBe('four');
    expect(document.activeElement).toBe(tab('four'));
    press('four', 'Home');
    expect(fixture.componentInstance.activeId()).toBe('one');
  });

  it('skips disabled tabs and wraps around', () => {
    const { fixture, press } = setupThree();
    press('one', 'ArrowRight');
    expect(fixture.componentInstance.activeId()).toBe('three');
    press('one', 'ArrowLeft');
    expect(fixture.componentInstance.activeId()).toBe('four');
  });

  it('aligns the tab row to the start by default', () => {
    const row = setup().nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    expect(row.classList.contains('tpi-tabs-center')).toBe(false);
  });

  it('centers the tab row with align="center"', () => {
    const fixture = setup();
    fixture.componentRef.setInput('align', 'center');
    fixture.detectChanges();
    const row = fixture.nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    expect(row.classList.contains('tpi-tabs-center')).toBe(true);
    expect(getComputedStyle(row).justifyContent).toBe('center');
  });

  it('marks only the active tab with aria-selected, the hook the accent style targets', () => {
    const tabs = setup().nativeElement.querySelectorAll('[role="tab"]') as NodeListOf<HTMLElement>;
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
    expect(tabs[1].getAttribute('aria-selected')).toBe('false');
  });

  it('draws the primary level by default, with no accessible name unless given', () => {
    const list = setup().nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    expect(list.classList.contains('tpi-tabs-sub')).toBe(false);
    expect(list.hasAttribute('aria-label')).toBe(false);
  });

  it('marks a secondary strip as sub-tabs, names it and drops the rule under it', () => {
    const fixture = setup();
    fixture.componentRef.setInput('level', 'secondary');
    fixture.componentRef.setInput('label', 'Secciones de Seguridad');
    fixture.detectChanges();
    const list = fixture.nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    expect(list.classList.contains('tpi-tabs-sub')).toBe(true);
    expect(list.getAttribute('aria-label')).toBe('Secciones de Seguridad');
    expect(getComputedStyle(list).boxShadow).toBe('none');
    const tabs = fixture.nativeElement.querySelectorAll('[role="tab"]') as NodeListOf<HTMLElement>;
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
  });

  it('draws underlined tabs by default and equal-width buttons with variant="buttons"', () => {
    const fixture = setup();
    const list = fixture.nativeElement.querySelector('[role="tablist"]') as HTMLElement;
    expect(list.classList.contains('tpi-tabs-buttons')).toBe(false);
    fixture.componentRef.setInput('variant', 'buttons');
    fixture.detectChanges();
    expect(list.classList.contains('tpi-tabs-buttons')).toBe(true);
    const tabs = fixture.nativeElement.querySelectorAll('[role="tab"]') as NodeListOf<HTMLElement>;
    expect(getComputedStyle(tabs[0]).flexGrow).toBe('1');
    expect(tabs[0].getAttribute('aria-selected')).toBe('true');
  });

  it('keeps arrow-key navigation on the buttons variant', () => {
    const fixture = setup();
    fixture.componentRef.setInput('variant', 'buttons');
    fixture.detectChanges();
    const tabs = fixture.nativeElement.querySelectorAll('[role="tab"]') as NodeListOf<HTMLElement>;
    tabs[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(tabs[1].getAttribute('aria-selected')).toBe('true');
  });

  it('keeps arrow-key navigation on the secondary level', () => {
    const fixture = setup();
    fixture.componentRef.setInput('level', 'secondary');
    fixture.detectChanges();
    const tab = fixture.nativeElement.querySelector('[role="tab"]') as HTMLButtonElement;
    tab.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.activeId()).toBe('security');
  });
});
