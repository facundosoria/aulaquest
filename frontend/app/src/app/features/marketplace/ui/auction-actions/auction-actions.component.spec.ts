import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { describe, expect, it } from 'vitest';

import { GenericButton, GenericDropdown } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuctionListItem } from '../../data-access/auction-manage.models';
import {
  AuctionAction,
  AuctionCardView,
  toAuctionCardView,
} from '../../data-access/auction-manage-view';
import { AuctionActionsComponent } from './auction-actions.component';

const AUCTION: AuctionListItem = {
  id: 'a1',
  status: 'DRAFT',
  mode: 'VISIBLE',
  lot: { itemType: 'SHIELD', name: 'Escudo del final' },
};

interface Options {
  readonly view?: Partial<AuctionCardView>;
  readonly readOnly?: boolean;
  readonly labelled?: boolean;
}

describe('AuctionActionsComponent', () => {
  let fixture: ComponentFixture<AuctionActionsComponent>;

  async function render(
    auction: Partial<AuctionListItem> = {},
    { view = {}, readOnly = false, labelled = false }: Options = {},
  ): Promise<HTMLElement> {
    await TestBed.configureTestingModule({
      imports: [AuctionActionsComponent],
      providers: [provideRouter([]), provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    const base = toAuctionCardView(
      TestBed.inject(I18nPort),
      TestBed.inject(RegionalFormatService),
      { ...AUCTION, ...auction },
    );
    fixture = TestBed.createComponent(AuctionActionsComponent);
    fixture.componentRef.setInput('auction', { ...base, ...view });
    fixture.componentRef.setInput('detailLink', ['/marketplace/manage/C1/auctions', base.id]);
    fixture.componentRef.setInput('readOnly', readOnly);
    fixture.componentRef.setInput('labelled', labelled);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function controls(root: HTMLElement): string[] {
    return Array.from(root.querySelectorAll('a, button')).map(
      control => control.getAttribute('aria-label') ?? control.textContent?.trim() ?? '',
    );
  }

  function buttonNamed(root: HTMLElement, label: string): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(
      button => button.textContent?.trim() === label,
    );
  }

  function variantOf(label: string): string | undefined {
    const buttons = fixture.debugElement.queryAll(By.directive(GenericButton));
    return (
      buttons.find(button => (button.nativeElement as HTMLElement).textContent?.trim() === label)
        ?.componentInstance as GenericButton | undefined
    )?.variant();
  }

  function menu(): GenericDropdown {
    return fixture.debugElement.query(By.directive(GenericDropdown))
      .componentInstance as GenericDropdown;
  }

  function emitted(): AuctionAction[] {
    const actions: AuctionAction[] = [];
    fixture.componentInstance.action.subscribe(action => actions.push(action));
    return actions;
  }

  it.each([
    ['DRAFT', ['Abrir ahora', 'Programar', 'Más acciones: Escudo del final']],
    ['SCHEDULED', ['Ver detalle', 'Cancelar subasta']],
    ['OPEN', ['Ver detalle', 'Cancelar subasta']],
    ['CLOSED', ['Ver detalle']],
    ['CANCELLED', ['Ver detalle']],
  ] as const)('offers the actions of a %s auction', async (status, names) => {
    const root = await render({ status });

    expect(controls(root)).toEqual(names);
  });

  it('only lets a read-only professor open the detail', async () => {
    const root = await render({ status: 'DRAFT' }, { readOnly: true });

    expect(controls(root)).toEqual(['Ver detalle']);
  });

  it('links the detail of the auction', async () => {
    const root = await render({ status: 'OPEN' });

    expect(root.querySelector('a')?.getAttribute('href')).toBe(
      '/marketplace/manage/C1/auctions/a1',
    );
  });

  it('puts "Abrir ahora" first for a draft, and leaves "Programar" secondary', async () => {
    const root = await render();
    const actions = emitted();

    expect(controls(root)).toEqual(['Abrir ahora', 'Programar', 'Más acciones: Escudo del final']);
    expect(variantOf('Abrir ahora')).toBe('primary');
    expect(variantOf('Programar')).toBe('secondary');
    buttonNamed(root, 'Abrir ahora')?.click();
    expect(actions).toEqual(['openNow']);
  });

  it('leaves "Programar" primary while a draft cannot open now', async () => {
    await render({}, { view: { canOpenNow: false } });

    expect(variantOf('Programar')).toBe('primary');
  });

  it('reports the schedule, edit and discard of a draft', async () => {
    const root = await render();
    const actions = emitted();

    buttonNamed(root, 'Programar')?.click();
    expect(menu().items()).toEqual([
      { id: 'edit', label: 'Editar' },
      { id: 'discard', label: 'Descartar borrador', danger: true },
    ]);
    menu().itemSelect.emit(menu().items()[0]);
    menu().itemSelect.emit(menu().items()[1]);

    expect(actions).toEqual(['schedule', 'edit', 'discard']);
  });

  it('reports the cancel of an open auction', async () => {
    const root = await render({ status: 'OPEN' });
    const actions = emitted();

    buttonNamed(root, 'Cancelar subasta')?.click();

    expect(actions).toEqual(['cancel']);
  });

  it.each([
    ['a draft', {}, { view: { canOpenNow: true } }, ['Abrir ahora', 'Programar']],
    ['an open auction', { status: 'OPEN' as const }, {}, ['Cancelar subasta']],
  ])('holds the buttons of %s while an action runs', async (_, auction, options, labels) => {
    const root = await render(auction, options);
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(labels.map(label => buttonNamed(root, label)?.disabled)).toEqual(labels.map(() => true));
  });

  it('names each button after the lot when the host asks for it', async () => {
    const root = await render({}, { view: { canOpenNow: true }, labelled: true });

    expect(controls(root)).toEqual([
      'Abrir ahora: Escudo del final',
      'Programar: Escudo del final',
      'Más acciones: Escudo del final',
    ]);
  });
});
