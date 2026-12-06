import { OverlayContainer } from '@angular/cdk/overlay';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericPopover } from './popover';

@Component({
  imports: [GenericPopover],
  template: `
    <button type="button" id="before">Before</button>
    <generic-popover triggerLabel="Open projected profile">
      <span popoverTrigger data-testid="projected-trigger">AT</span>
      <a href="/profile" id="first">View profile</a>
      <button type="button" id="last">Message</button>
    </generic-popover>
    <button type="button" id="after">After</button>
  `,
})
class PopoverTestHost {}

@Component({
  imports: [GenericPopover],
  template: `
    <generic-popover
      triggerLabel="Unavailable profile"
      disabled
      closeOnOutsideClick="false"
      closeOnFocusOut="false"
    />
  `,
})
class BooleanInputHost {}

@Component({
  imports: [GenericPopover],
  template: `
    <generic-popover
      triggerLabel="Open profile"
      [(open)]="open"
      [disabled]="disabled()"
      (opened)="openedCount = openedCount + 1"
      (closed)="closedCount = closedCount + 1"
    >
      <span popoverTrigger>AT</span>
      <button type="button">Message</button>
    </generic-popover>
  `,
})
class PopoverLifecycleHost {
  readonly open = signal(true);
  readonly disabled = signal(false);
  openedCount = 0;
  closedCount = 0;
}

@Component({
  imports: [GenericPopover],
  template: `
    <generic-popover triggerLabel="Choose an option">
      <span popoverTrigger>Options</span>
      <input type="radio" name="choice" value="first" />
      <input id="checked-radio" type="radio" name="choice" value="second" checked />
    </generic-popover>
    <button type="button" id="after-radios">After radios</button>
  `,
})
class PopoverRadioHost {}

@Component({
  imports: [GenericPopover],
  template: `
    <generic-popover triggerLabel="First profile" />
    <generic-popover triggerLabel="Second profile" />
  `,
})
class MultiplePopoverHost {}

describe('GenericPopover', () => {
  let component: GenericPopover;
  let fixture: ComponentFixture<GenericPopover>;
  let overlayContainer: OverlayContainer;

  const trigger = () =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
  const panel = () =>
    overlayContainer.getContainerElement().querySelector<HTMLElement>('.tpi-popover-panel');
  const settle = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const openFromTrigger = async () => {
    trigger().focus();
    trigger().click();
    await settle();
  };
  const dispatchOutsideClick = (target: HTMLElement) => {
    target.dispatchEvent(new Event('pointerdown', { bubbles: true, composed: true }));
    target.dispatchEvent(new MouseEvent('click', { bubbles: true, composed: true }));
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        GenericPopover,
        PopoverTestHost,
        BooleanInputHost,
        PopoverLifecycleHost,
        PopoverRadioHost,
        MultiplePopoverHost,
      ],
    }).compileComponents();

    overlayContainer = TestBed.inject(OverlayContainer);
    fixture = TestBed.createComponent(GenericPopover);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('triggerLabel', 'Open profile');
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    fixture.destroy();
    fixture.nativeElement.remove();
    overlayContainer.getContainerElement().innerHTML = '';
  });

  it('renders an accessible dialog trigger', () => {
    expect(trigger().getAttribute('aria-label')).toBe('Open profile');
    expect(trigger().getAttribute('aria-haspopup')).toBe('dialog');
    expect(trigger().getAttribute('aria-expanded')).toBe('false');
  });

  it('leaves the trigger bare by default', () => {
    expect(trigger().classList.contains('tpi-btn')).toBe(false);
  });

  it('uses the kit ghost icon button classes when triggerAppearance is "ghost-icon"', () => {
    fixture.componentRef.setInput('triggerAppearance', 'ghost-icon');
    fixture.detectChanges();

    for (const name of ['tpi-btn', 'tpi-btn-ghost', 'tpi-btn-icon']) {
      expect(trigger().classList.contains(name)).toBe(true);
    }
    expect(trigger().getAttribute('aria-label')).toBe('Open profile');
  });

  it('marks the trigger as open only while the panel is visible', async () => {
    fixture.componentRef.setInput('triggerAppearance', 'ghost-icon');
    fixture.detectChanges();
    expect(trigger().classList.contains('tpi-popover-trigger-open')).toBe(false);

    await openFromTrigger();
    expect(trigger().classList.contains('tpi-popover-trigger-open')).toBe(true);
    expect(trigger().getAttribute('aria-expanded')).toBe('true');

    trigger().click();
    await settle();
    expect(trigger().classList.contains('tpi-popover-trigger-open')).toBe(false);
  });

  it('does not mark a disabled popover as open', async () => {
    component.open.set(true);
    fixture.componentRef.setInput('disabled', true);
    await settle();

    expect(trigger().classList.contains('tpi-popover-trigger-open')).toBe(false);
  });

  it('opens the floating dialog and moves focus into it', async () => {
    const focus = vi.spyOn(HTMLElement.prototype, 'focus');
    await openFromTrigger();

    expect(component.open()).toBe(true);
    expect(trigger().getAttribute('aria-expanded')).toBe('true');
    expect(trigger().getAttribute('aria-controls')).toBe(component.panelId);
    expect(panel()?.getAttribute('role')).toBe('dialog');
    expect(panel()?.getAttribute('aria-label')).toBe('Open profile');
    expect(document.activeElement).toBe(panel());
    expect(focus).toHaveBeenCalledWith({ preventScroll: true });
    focus.mockRestore();
  });

  it('uses an explicit panel label and falls back to the trigger label when it is blank', async () => {
    fixture.componentRef.setInput('panelLabel', 'Profile details');
    await openFromTrigger();

    expect(panel()?.getAttribute('aria-label')).toBe('Profile details');

    fixture.componentRef.setInput('panelLabel', '   ');
    fixture.detectChanges();

    expect(panel()?.getAttribute('aria-label')).toBe('Open profile');
  });

  it('puts no extra class on the panel by default', async () => {
    await openFromTrigger();
    expect(Array.from(panel()!.classList).sort()).toEqual(['tpi-popover-panel']);
  });

  it('puts the panelClass string or list on the panel, which hangs from the overlay container', async () => {
    fixture.componentRef.setInput('panelClass', 'screen-panel wide');
    await openFromTrigger();
    expect(panel()!.classList).toContain('screen-panel');
    expect(panel()!.classList).toContain('wide');
    expect(panel()!.classList).toContain('tpi-popover-panel');
    expect(fixture.nativeElement.contains(panel())).toBe(false);

    fixture.componentRef.setInput('panelClass', ['list-a', 'list-b']);
    fixture.detectChanges();
    expect(panel()!.classList).toContain('list-a');
    expect(panel()!.classList).toContain('list-b');
    expect(panel()!.classList).not.toContain('screen-panel');
  });

  it('keeps the closing class working next to panelClass', async () => {
    fixture.componentRef.setInput('panelClass', 'screen-panel');
    fixture.componentRef.setInput('animateClose', true);
    await openFromTrigger();
    expect(panel()!.classList).not.toContain('tpi-popover-panel-closing');
    expect(panel()!.classList).toContain('screen-panel');
  });

  it('ignores activation while disabled', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    expect(trigger().disabled).toBe(true);
    trigger().click();
    component.toggle();

    expect(component.open()).toBe(false);
    expect(component.visible()).toBe(false);
  });

  it('coerces boolean attributes and suppresses a disabled overlay without rewriting open', async () => {
    const hostFixture = TestBed.createComponent(BooleanInputHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const popover = hostFixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;

    expect(popover.disabled()).toBe(true);
    expect(popover.closeOnOutsideClick()).toBe(false);
    expect(popover.closeOnFocusOut()).toBe(false);
    popover.open.set(true);
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    expect(popover.open()).toBe(true);
    expect(popover.visible()).toBe(false);
    expect(overlayContainer.getContainerElement().querySelector('.tpi-popover-panel')).toBeNull();
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('projects separate trigger and panel content', async () => {
    const hostFixture = TestBed.createComponent(PopoverTestHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;

    expect(hostTrigger.querySelector('[data-testid="projected-trigger"]')?.textContent).toContain(
      'AT',
    );
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    expect(overlayContainer.getContainerElement().querySelector('#first')?.textContent).toContain(
      'View profile',
    );
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('emits lifecycle outputs when the overlay attaches and detaches', async () => {
    const opened = vi.fn();
    const closed = vi.fn();
    component.opened.subscribe(opened);
    component.closed.subscribe(closed);

    await openFromTrigger();
    expect(opened).toHaveBeenCalledOnce();

    trigger().click();
    await settle();
    expect(closed).toHaveBeenCalledOnce();
  });

  it('closes from a real Escape event and restores focus to the trigger', async () => {
    await openFromTrigger();
    const event = new KeyboardEvent('keydown', {
      key: 'Escape',
      bubbles: true,
      cancelable: true,
    });

    panel()!.dispatchEvent(event);
    await settle();

    expect(component.open()).toBe(false);
    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(trigger());
  });

  it('restores focus to its trigger after controlled opening and closing', async () => {
    const previouslyFocused = document.createElement('button');
    document.body.appendChild(previouslyFocused);
    previouslyFocused.focus();

    component.open.set(true);
    await settle();
    expect(document.activeElement).toBe(panel());

    component.open.set(false);
    await settle();

    expect(document.activeElement).toBe(trigger());
    previouslyFocused.remove();
  });

  it('closes from a real outside click', async () => {
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    await openFromTrigger();

    dispatchOutsideClick(outside);
    await settle();

    expect(component.open()).toBe(false);
    outside.remove();
  });

  it('keeps the panel open after an outside click when configured', async () => {
    fixture.componentRef.setInput('closeOnOutsideClick', false);
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    await openFromTrigger();

    dispatchOutsideClick(outside);
    await settle();

    expect(component.open()).toBe(true);
    outside.remove();
  });

  it('does not close when an interaction belongs to another overlay', async () => {
    await openFromTrigger();
    const childPane = document.createElement('div');
    childPane.className = 'cdk-overlay-pane';
    const childControl = document.createElement('button');
    childPane.appendChild(childControl);
    overlayContainer.getContainerElement().appendChild(childPane);

    panel()!.dispatchEvent(
      new FocusEvent('focusout', { relatedTarget: childControl, bubbles: true }),
    );
    dispatchOutsideClick(childControl);
    await settle();

    expect(component.open()).toBe(true);
    childPane.remove();
  });

  it('bridges Shift+Tab from the first panel control back to the trigger', async () => {
    const hostFixture = TestBed.createComponent(PopoverTestHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const first = overlayContainer.getContainerElement().querySelector<HTMLElement>('#first')!;
    first.focus();

    first.dispatchEvent(
      new KeyboardEvent('keydown', {
        key: 'Tab',
        shiftKey: true,
        bubbles: true,
        cancelable: true,
      }),
    );
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    const popover = hostFixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.open()).toBe(false);
    expect(document.activeElement).toBe(hostTrigger);
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('bridges Tab from a refocused trigger into the open panel', async () => {
    const hostFixture = TestBed.createComponent(PopoverTestHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const first = overlayContainer.getContainerElement().querySelector<HTMLElement>('#first')!;
    hostTrigger.focus();

    const event = new KeyboardEvent('keydown', {
      key: 'Tab',
      bubbles: true,
      cancelable: true,
    });
    hostTrigger.dispatchEvent(event);

    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(first);
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('bridges Tab from the last panel control to the element after the trigger', async () => {
    const hostFixture = TestBed.createComponent(PopoverTestHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
    const after = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '#after',
    )!;
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const last = overlayContainer.getContainerElement().querySelector<HTMLButtonElement>('#last')!;
    last.focus();

    last.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }),
    );
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    const popover = hostFixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.open()).toBe(false);
    expect(document.activeElement).toBe(after);
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('returns Tab to the trigger when an empty panel has no following control', async () => {
    await openFromTrigger();
    const event = new KeyboardEvent('keydown', {
      key: 'Tab',
      bubbles: true,
      cancelable: true,
    });

    panel()!.dispatchEvent(event);
    await settle();

    expect(event.defaultPrevented).toBe(true);
    expect(component.open()).toBe(false);
    expect(document.activeElement).toBe(trigger());
  });

  it('skips controls that cannot receive focus when entering the panel', async () => {
    await openFromTrigger();
    const inertContainer = document.createElement('div');
    inertContainer.setAttribute('inert', '');
    const inertButton = document.createElement('button');
    inertContainer.appendChild(inertButton);
    const disabledButton = document.createElement('button');
    disabledButton.disabled = true;
    const negativeTabIndex = document.createElement('button');
    negativeTabIndex.tabIndex = -1;
    const hiddenButton = document.createElement('button');
    hiddenButton.style.display = 'none';
    const invisibleButton = document.createElement('button');
    invisibleButton.style.visibility = 'hidden';
    const visibleButton = document.createElement('button');
    panel()!.append(
      inertContainer,
      disabledButton,
      negativeTabIndex,
      hiddenButton,
      invisibleButton,
      visibleButton,
    );
    trigger().focus();
    const event = new KeyboardEvent('keydown', {
      key: 'Tab',
      bubbles: true,
      cancelable: true,
    });

    trigger().dispatchEvent(event);

    expect(event.defaultPrevented).toBe(true);
    expect(document.activeElement).toBe(visibleButton);
  });

  it('treats only the checked radio as tabbable within a group', async () => {
    const hostFixture = TestBed.createComponent(PopoverRadioHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
    const after = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '#after-radios',
    )!;
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const checked = overlayContainer
      .getContainerElement()
      .querySelector<HTMLInputElement>('#checked-radio')!;
    checked.focus();

    checked.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }),
    );
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    const popover = hostFixture.debugElement.query(By.directive(GenericPopover))
      .componentInstance as GenericPopover;
    expect(popover.open()).toBe(false);
    expect(document.activeElement).toBe(after);
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('uses the first radio when a group has no checked option', async () => {
    const hostFixture = TestBed.createComponent(PopoverRadioHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const hostTrigger = (hostFixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.tpi-popover-trigger',
    )!;
    hostTrigger.click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const radios = overlayContainer
      .getContainerElement()
      .querySelectorAll<HTMLInputElement>('input[type="radio"]');
    radios.forEach(radio => (radio.checked = false));
    hostTrigger.focus();

    hostTrigger.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }),
    );

    expect(document.activeElement).toBe(radios[0]);
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('recognizes the active control inside a shadow-root boundary', async () => {
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    await openFromTrigger();
    const shadowHost = document.createElement('span');
    shadowHost.tabIndex = 0;
    const shadowRoot = shadowHost.attachShadow({ mode: 'open' });
    const shadowButton = document.createElement('button');
    shadowRoot.appendChild(shadowButton);
    panel()!.appendChild(shadowHost);
    shadowButton.focus();

    shadowButton.dispatchEvent(
      new KeyboardEvent('keydown', {
        key: 'Tab',
        bubbles: true,
        composed: true,
        cancelable: true,
      }),
    );
    await settle();

    expect(component.open()).toBe(false);
    expect(document.activeElement).toBe(outside);
    outside.remove();
  });

  it('closes when focus leaves the panel and trigger', async () => {
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    await openFromTrigger();

    panel()!.dispatchEvent(new FocusEvent('focusout', { relatedTarget: outside, bubbles: true }));
    await settle();

    expect(component.open()).toBe(false);
    outside.remove();
  });

  it('keeps the panel open when focus-out dismissal is disabled', async () => {
    fixture.componentRef.setInput('closeOnFocusOut', false);
    const outside = document.createElement('button');
    document.body.appendChild(outside);
    await openFromTrigger();

    panel()!.dispatchEvent(new FocusEvent('focusout', { relatedTarget: outside, bubbles: true }));
    await settle();

    expect(component.open()).toBe(true);
    outside.remove();
  });

  it('keeps the panel open when focus stays inside it or returns to the trigger', async () => {
    await openFromTrigger();
    const inner = document.createElement('button');
    panel()!.appendChild(inner);

    panel()!.dispatchEvent(new FocusEvent('focusout', { relatedTarget: inner, bubbles: true }));
    await settle();
    expect(component.open()).toBe(true);

    panel()!.dispatchEvent(new FocusEvent('focusout', { relatedTarget: trigger(), bubbles: true }));
    await settle();
    expect(component.open()).toBe(true);
  });

  it('ignores keyboard events that are composing or already prevented', async () => {
    await openFromTrigger();
    const composingEscape = new KeyboardEvent('keydown', {
      key: 'Escape',
      bubbles: true,
      cancelable: true,
      isComposing: true,
    });
    panel()!.dispatchEvent(composingEscape);

    const preventedEscape = new KeyboardEvent('keydown', {
      key: 'Escape',
      bubbles: true,
      cancelable: true,
    });
    preventedEscape.preventDefault();
    panel()!.dispatchEvent(preventedEscape);
    await settle();

    expect(component.open()).toBe(true);
    expect(composingEscape.defaultPrevented).toBe(false);
  });

  it('does not emit or write state while an open host is destroyed', async () => {
    const hostFixture = TestBed.createComponent(PopoverLifecycleHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const host = hostFixture.componentInstance;

    expect(host.openedCount).toBe(1);
    hostFixture.destroy();
    await Promise.resolve();

    expect(host.open()).toBe(true);
    expect(host.closedCount).toBe(0);
    hostFixture.nativeElement.remove();
  });

  it('preserves controlled open state while disabled and restores the overlay when enabled', async () => {
    const hostFixture = TestBed.createComponent(PopoverLifecycleHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    const host = hostFixture.componentInstance;

    expect(host.openedCount).toBe(1);

    host.disabled.set(true);
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    hostFixture.detectChanges();

    expect(host.open()).toBe(true);
    expect(host.closedCount).toBe(1);
    expect(overlayContainer.getContainerElement().querySelector('.tpi-popover-panel')).toBeNull();

    host.disabled.set(false);
    hostFixture.detectChanges();
    await hostFixture.whenStable();
    hostFixture.detectChanges();

    expect(host.open()).toBe(true);
    expect(host.openedCount).toBe(2);
    expect(
      overlayContainer.getContainerElement().querySelector('.tpi-popover-panel'),
    ).not.toBeNull();
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('does not let a stale detach close a popover reopened in the same task', async () => {
    const closed = vi.fn();
    component.closed.subscribe(closed);
    await openFromTrigger();

    component.open.set(false);
    fixture.detectChanges();
    component.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.open()).toBe(true);
    expect(panel()).not.toBeNull();
    expect(closed).not.toHaveBeenCalled();
  });

  it('synchronizes controlled state after an external overlay detach', async () => {
    const closed = vi.fn();
    component.closed.subscribe(closed);
    await openFromTrigger();

    component.onDetach();
    await Promise.resolve();
    await settle();

    expect(component.open()).toBe(false);
    expect(closed).toHaveBeenCalledOnce();
  });

  it('keeps ids and open state independent across multiple instances', async () => {
    const hostFixture = TestBed.createComponent(MultiplePopoverHost);
    document.body.appendChild(hostFixture.nativeElement);
    hostFixture.detectChanges();
    const popovers = hostFixture.debugElement
      .queryAll(By.directive(GenericPopover))
      .map(debugElement => debugElement.componentInstance as GenericPopover);
    const triggers = Array.from(
      (hostFixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.tpi-popover-trigger',
      ),
    );

    expect(popovers[0].panelId).not.toBe(popovers[1].panelId);

    triggers[0].click();
    hostFixture.detectChanges();
    await hostFixture.whenStable();

    expect(popovers[0].open()).toBe(true);
    expect(popovers[1].open()).toBe(false);
    expect(triggers[0].getAttribute('aria-controls')).toBe(popovers[0].panelId);
    expect(triggers[1].getAttribute('aria-controls')).toBeNull();
    hostFixture.destroy();
    hostFixture.nativeElement.remove();
  });

  it('clamps negative dimensions and spacing to zero', async () => {
    fixture.componentRef.setInput('gap', -8);
    fixture.componentRef.setInput('width', -340);
    fixture.componentRef.setInput('viewportMargin', -12);
    await openFromTrigger();

    expect(component.positions()[0]).toMatchObject({ offsetY: 0 });
    expect(component.panelWidth()).toBe(0);
    expect(component.panelMaxWidth()).toBe('calc(100dvw - 0px)');
    expect(component.panelMaxHeight()).toBe('calc(100dvh - 0px)');
    expect(panel()?.style.width).toBe('0px');
    expect(panel()?.style.maxWidth).toBe('calc(100dvw - 0px)');
    expect(panel()?.style.maxHeight).toBe('calc(100dvh - 0px)');
  });

  it('orders the requested placement before its collision fallbacks', () => {
    fixture.componentRef.setInput('placement', 'right');
    fixture.componentRef.setInput('alignment', 'center');
    fixture.componentRef.setInput('gap', 10);
    fixture.detectChanges();

    expect(component.positions()[0]).toMatchObject({
      originX: 'end',
      originY: 'center',
      overlayX: 'start',
      overlayY: 'center',
      offsetX: 10,
    });
    expect(component.positions()[1]).toMatchObject({
      originX: 'start',
      overlayX: 'end',
      offsetX: -10,
    });
  });

  it.each([
    ['top', 'start', { originX: 'start', originY: 'top', overlayX: 'start', overlayY: 'bottom' }],
    [
      'top',
      'center',
      { originX: 'center', originY: 'top', overlayX: 'center', overlayY: 'bottom' },
    ],
    ['top', 'end', { originX: 'end', originY: 'top', overlayX: 'end', overlayY: 'bottom' }],
    [
      'bottom',
      'start',
      { originX: 'start', originY: 'bottom', overlayX: 'start', overlayY: 'top' },
    ],
    [
      'bottom',
      'center',
      { originX: 'center', originY: 'bottom', overlayX: 'center', overlayY: 'top' },
    ],
    ['bottom', 'end', { originX: 'end', originY: 'bottom', overlayX: 'end', overlayY: 'top' }],
    ['right', 'start', { originX: 'end', originY: 'top', overlayX: 'start', overlayY: 'top' }],
    [
      'right',
      'center',
      { originX: 'end', originY: 'center', overlayX: 'start', overlayY: 'center' },
    ],
    ['right', 'end', { originX: 'end', originY: 'bottom', overlayX: 'start', overlayY: 'bottom' }],
    ['left', 'start', { originX: 'start', originY: 'top', overlayX: 'end', overlayY: 'top' }],
    [
      'left',
      'center',
      { originX: 'start', originY: 'center', overlayX: 'end', overlayY: 'center' },
    ],
    ['left', 'end', { originX: 'start', originY: 'bottom', overlayX: 'end', overlayY: 'bottom' }],
  ] as const)(
    'maps %s/%s to the expected preferred connection',
    (placement, alignment, expected) => {
      fixture.componentRef.setInput('placement', placement);
      fixture.componentRef.setInput('alignment', alignment);
      fixture.componentRef.setInput('gap', 6);
      fixture.detectChanges();

      expect(component.positions()[0]).toMatchObject(expected);
      expect(
        Math.abs(component.positions()[0].offsetX ?? component.positions()[0].offsetY ?? 0),
      ).toBe(6);
    },
  );

  it('flips the panel when the preferred placement collides with the viewport', async () => {
    const root = document.documentElement;
    vi.spyOn(root, 'clientWidth', 'get').mockReturnValue(300);
    vi.spyOn(root, 'clientHeight', 'get').mockReturnValue(200);
    const nativeRect = HTMLElement.prototype.getBoundingClientRect;
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: HTMLElement,
    ) {
      if (this.classList.contains('tpi-popover-trigger')) return rect(280, 60, 20, 20);
      if (this.classList.contains('cdk-overlay-pane')) return rect(0, 0, 120, 80);
      return nativeRect.call(this);
    });
    fixture.componentRef.setInput('placement', 'right');
    fixture.componentRef.setInput('alignment', 'start');

    await openFromTrigger();

    expect(component.transformOrigin()).toBe('right top');
  });

  it('exposes the rendered panel element while open', async () => {
    expect(component.panelElement()).toBeUndefined();

    await openFromTrigger();

    expect(component.panelElement()).toBe(panel());
  });

  describe('with animateClose', () => {
    let finishExit: () => void;

    beforeEach(() => {
      const finished = new Promise<void>(resolve => (finishExit = resolve));
      Object.defineProperty(HTMLElement.prototype, 'getAnimations', {
        configurable: true,
        value(this: HTMLElement) {
          return this.classList.contains('tpi-popover-panel-closing') ? [{ finished }] : [];
        },
      });
      fixture.componentRef.setInput('animateClose', true);
    });

    afterEach(() => {
      delete (HTMLElement.prototype as Partial<HTMLElement>).getAnimations;
    });

    it('keeps the panel inert until the exit animation ends', async () => {
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      await openFromTrigger();

      panel()!.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
      );
      await settle();

      expect(trigger().getAttribute('aria-expanded')).toBe('false');
      expect(panel()?.classList).toContain('tpi-popover-panel-closing');
      expect(panel()?.hasAttribute('inert')).toBe(true);
      expect(document.activeElement).toBe(trigger());
      expect(closed).not.toHaveBeenCalled();

      finishExit();
      await new Promise(resolve => setTimeout(resolve));
      await settle();

      expect(panel()).toBeNull();
      expect(closed).toHaveBeenCalledOnce();
    });

    it('cancels the exit when it reopens during the animation', async () => {
      await openFromTrigger();
      trigger().click();
      await settle();
      trigger().click();
      await settle();

      finishExit();
      await settle();

      expect(component.closing()).toBe(false);
      expect(panel()?.classList).not.toContain('tpi-popover-panel-closing');
    });

    it('closes at once when no animation runs, as with reduced motion', async () => {
      delete (HTMLElement.prototype as Partial<HTMLElement>).getAnimations;
      await openFromTrigger();

      component.close();
      await settle();

      expect(panel()).toBeNull();
    });
  });
});

function rect(x: number, y: number, width: number, height: number): DOMRect {
  return {
    x,
    y,
    width,
    height,
    top: y,
    right: x + width,
    bottom: y + height,
    left: x,
    toJSON: () => ({}),
  };
}
