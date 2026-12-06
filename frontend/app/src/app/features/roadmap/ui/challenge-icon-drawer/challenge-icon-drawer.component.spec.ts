import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import {
  GenericButton,
  GenericDrawer,
  GenericIconPicker,
  type GenericIconPickerOption,
} from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { Icon3dComponent } from '../icon-3d/icon-3d.component';
import { ChallengeIconDrawerComponent } from './challenge-icon-drawer.component';

const OPTIONS: GenericIconPickerOption[] = [
  { value: 'generic_star', label: 'Estrella' },
  { value: 'generic_gem', label: 'Gema' },
  { value: 'generic_sword', label: 'Espada' },
  { value: 'generic_book', label: 'Libro' },
  { value: 'generic_lightning', label: 'Rayo' },
  { value: 'generic_medal', label: 'Medalla' },
  { value: 'generic_key', label: 'Llave' },
  { value: 'generic_skull', label: 'Calavera' },
];

@Component({
  selector: 'app-challenge-icon-drawer-host',
  imports: [ChallengeIconDrawerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-challenge-icon-drawer
      [(open)]="open"
      [options]="options()"
      [value]="value()"
      (chosen)="onChosen($event)"
      (previewed)="value.set($event)"
    />
  `,
})
class HostComponent {
  readonly open = signal(false);
  readonly options = signal<GenericIconPickerOption[]>(OPTIONS);
  readonly value = signal('generic_star');
  readonly onChosen = vi.fn<(key: string) => void>();
}

describe('ChallengeIconDrawerComponent', () => {
  let fixture: ComponentFixture<HostComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
  });

  function hostEl(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function drawer(): GenericDrawer {
    return fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
  }

  function picker(): GenericIconPicker {
    return fixture.debugElement.query(By.directive(GenericIconPicker))
      .componentInstance as GenericIconPicker;
  }

  function previewIconEl(): Element | null {
    return hostEl().querySelector('.icon-drawer-tile app-icon-3d');
  }

  function previewIcon(): Icon3dComponent {
    return fixture.debugElement.query(By.css('.icon-drawer-tile app-icon-3d'))
      .componentInstance as Icon3dComponent;
  }

  function previewName(): string {
    return hostEl().querySelector('.icon-drawer-name')?.textContent?.trim() ?? '';
  }

  function radioFor(label: string): HTMLButtonElement {
    const button = hostEl().querySelector<HTMLButtonElement>(
      `generic-icon-picker button[role="radio"][aria-label="${label}"]`,
    );
    if (!button) throw new Error(`Radio option "${label}" not found`);
    return button;
  }

  function footerButtons(): GenericButton[] {
    return fixture.debugElement
      .queryAll(By.css('.icon-drawer-footer generic-button'))
      .map(debugEl => debugEl.componentInstance as GenericButton);
  }

  it('stays closed initially and opens with saved value reset into pending', () => {
    expect(hostEl().querySelector('[role="dialog"]')).toBeNull();

    fixture.componentInstance.value.set('generic_gem');
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    expect(drawer().side()).toBe('right');
    expect(drawer().width()).toBe('720px');
    expect(drawer().modal()).toBe(true);
    expect(drawer().title()).toBe('challengeNodeCreate.iconDrawer.title');
    expect(drawer().subtitle()).toBe('challengeNodeCreate.iconDrawer.subtitle');
    expect(drawer().closeLabel()).toBe('common.actions.close');
    expect(picker().label()).toBe('challengeNodeCreate.iconDrawer.grid');
    expect(hostEl().querySelector('[role="dialog"]')).not.toBeNull();
    expect(previewName()).toBe('Gema');
    expect(previewIcon().iconKey()).toBe('generic_gem');
    expect(previewIcon().size()).toBe(64);
    expect(previewIcon().animated()).toBe(true);
    expect(picker().value()).toBe('generic_gem');
    expect(fixture.debugElement.queryAll(By.css('generic-icon-picker app-icon-3d'))).toHaveLength(
      OPTIONS.length,
    );
  });

  it('updates and re-creates the preview when picking an icon without emitting chosen', () => {
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    const initialIconEl = previewIconEl();

    radioFor('Espada').click();
    fixture.detectChanges();

    expect(previewName()).toBe('Espada');
    expect(previewIcon().iconKey()).toBe('generic_sword');
    expect(previewIconEl()).not.toBe(initialIconEl);
    expect(picker().value()).toBe('generic_sword');
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('shows each icon tried on the page at once, and «Cancelar» puts the first back', () => {
    fixture.componentInstance.value.set('generic_book');
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    radioFor('Espada').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('generic_sword');
    radioFor('Gema').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.value()).toBe('generic_gem');

    fixture.debugElement
      .queryAll(By.css('.icon-drawer-footer generic-button'))[0]
      .triggerEventHandler('click', new MouseEvent('click'));
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.value()).toBe('generic_book');
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();
  });

  it('keeps the icon tried when closing by clicking outside the panel', () => {
    fixture.componentInstance.value.set('generic_book');
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    radioFor('Rayo').click();
    fixture.detectChanges();

    hostEl().querySelector<HTMLElement>('generic-drawer .backdrop')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.value()).toBe('generic_lightning');
  });

  it('keeps the icon tried when confirming', () => {
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    radioFor('Llave').click();
    fixture.detectChanges();

    fixture.debugElement
      .queryAll(By.css('.icon-drawer-footer generic-button'))[1]
      .triggerEventHandler('click', new MouseEvent('click'));
    fixture.detectChanges();

    expect(fixture.componentInstance.value()).toBe('generic_key');
    expect(fixture.componentInstance.onChosen).toHaveBeenCalledWith('generic_key');
  });

  it('emits the pending icon key and closes when confirming', () => {
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    radioFor('Rayo').click();
    fixture.detectChanges();

    const confirmBtn = fixture.debugElement.queryAll(
      By.css('.icon-drawer-footer generic-button'),
    )[1];
    expect(footerButtons()[1].variant()).toBe('primary');
    confirmBtn.triggerEventHandler('click', new MouseEvent('click'));
    fixture.detectChanges();

    expect(fixture.componentInstance.onChosen).toHaveBeenCalledOnce();
    expect(fixture.componentInstance.onChosen).toHaveBeenCalledWith('generic_lightning');
    expect(fixture.componentInstance.open()).toBe(false);
    expect(hostEl().querySelector('[role="dialog"]')).toBeNull();
  });

  it('closes without emitting on cancel, close button, Escape, and backdrop', () => {
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    radioFor('Medalla').click();
    fixture.detectChanges();

    expect(footerButtons()[0].variant()).toBe('ghost');
    fixture.debugElement
      .queryAll(By.css('.icon-drawer-footer generic-button'))[0]
      .triggerEventHandler('click', new MouseEvent('click'));
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    radioFor('Llave').click();
    fixture.detectChanges();
    hostEl()
      .querySelector<HTMLButtonElement>('generic-drawer [aria-label="common.actions.close"]')
      ?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    radioFor('Calavera').click();
    fixture.detectChanges();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();
    hostEl().querySelector<HTMLElement>('generic-drawer .backdrop')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.open()).toBe(false);
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();
  });

  it('shows the saved value again when reopening after a cancel', () => {
    fixture.componentInstance.value.set('generic_book');
    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    radioFor('Calavera').click();
    fixture.detectChanges();
    expect(previewName()).toBe('Calavera');
    expect(previewIcon().iconKey()).toBe('generic_skull');

    fixture.debugElement
      .queryAll(By.css('.icon-drawer-footer generic-button'))[0]
      .triggerEventHandler('click', new MouseEvent('click'));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);

    fixture.componentInstance.open.set(true);
    fixture.detectChanges();

    expect(previewName()).toBe('Libro');
    expect(previewIcon().iconKey()).toBe('generic_book');
    expect(picker().value()).toBe('generic_book');
    expect(fixture.componentInstance.onChosen).not.toHaveBeenCalled();
  });
});
