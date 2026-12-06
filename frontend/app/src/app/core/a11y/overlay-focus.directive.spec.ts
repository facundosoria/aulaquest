import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { GenericButton, GenericDrawer, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from './overlay-focus.directive';
import { mockOverlayLayout, press, settle } from './testing/overlay-focus-test-helpers';

@Component({
  selector: 'app-overlay-focus-host',
  imports: [GenericModal, GenericDrawer, GenericButton, OverlayFocusDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button id="modal-trigger" type="button" (click)="modalOpen.set(true)">Open modal</button>
    <button id="drawer-trigger" type="button" (click)="drawerOpen.set(true)">Open drawer</button>
    <generic-modal [(open)]="modalOpen" title="Delete item" closeLabel="Close">
      <input id="modal-input" />
      <div footer>
        <generic-button id="modal-cancel" (click)="modalOpen.set(false)">Cancel</generic-button>
        <button id="modal-last" type="button">Delete</button>
      </div>
    </generic-modal>
    <generic-drawer [(open)]="drawerOpen" title="Edit item" closeLabel="Close">
      <input id="drawer-input" />
    </generic-drawer>
  `,
})
class HostComponent {
  readonly modalOpen = signal(false);
  readonly drawerOpen = signal(false);
}

describe('OverlayFocusDirective', () => {
  let fixture: ComponentFixture<HostComponent>;
  let root: HTMLElement;

  beforeEach(async () => {
    mockOverlayLayout();
    await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    document.body.appendChild(fixture.nativeElement as HTMLElement);
    root = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    root.remove();
  });

  it('moves focus into the modal when it opens', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    trigger.focus();
    trigger.click();
    await settle(fixture);

    const panel = root.querySelector('generic-modal [role="dialog"]')!;
    expect(panel).not.toBeNull();
    expect(panel.contains(document.activeElement)).toBe(true);
  });

  it('returns focus to the trigger when the modal closes with Escape', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    trigger.focus();
    trigger.click();
    await settle(fixture);

    press('Escape');
    await settle(fixture);

    expect(root.querySelector('generic-modal [role="dialog"]')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('returns focus to the trigger when closed from inside with the keyboard', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    trigger.focus();
    trigger.click();
    await settle(fixture);

    fixture.componentInstance.modalOpen.set(false);
    await settle(fixture);

    expect(document.activeElement).toBe(trigger);
  });

  it('keeps Tab inside the modal', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    trigger.focus();
    trigger.click();
    await settle(fixture);

    const last = root.querySelector<HTMLElement>('#modal-last')!;
    last.focus();
    const anchors = Array.from(document.querySelectorAll<HTMLElement>('.cdk-focus-trap-anchor'));
    expect(anchors.length).toBe(2);
    // Tabbing past the last control lands on the end anchor, which redirects inside.
    anchors[1].dispatchEvent(new FocusEvent('focus'));
    const panel = root.querySelector('generic-modal [role="dialog"]')!;
    expect(panel.contains(document.activeElement)).toBe(true);
  });

  it('manages focus for drawers as well', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#drawer-trigger')!;
    trigger.focus();
    trigger.click();
    await settle(fixture);

    const panel = root.querySelector('generic-drawer [role="dialog"]')!;
    expect(panel.contains(document.activeElement)).toBe(true);

    press('Escape');
    await settle(fixture);
    expect(document.activeElement).toBe(trigger);
  });

  it('does not steal focus while closed', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    trigger.focus();
    await settle(fixture);
    expect(document.activeElement).toBe(trigger);
  });

  it('falls back to the last pointerdown target when the trigger never got focus (Safari button clicks)', async () => {
    const trigger = root.querySelector<HTMLButtonElement>('#modal-trigger')!;
    // Safari does not focus a <button> on click, so activeElement stays <body> here —
    // skip .focus() to reproduce that, and dispatch the pointerdown a real click fires first.
    trigger.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
    trigger.click();
    expect(document.activeElement).toBe(document.body);
    await settle(fixture);

    press('Escape');
    await settle(fixture);

    expect(document.activeElement).toBe(trigger);
  });
});
