import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChestResponse } from '../../data-access/chest.models';
import { ChestManageCardComponent } from './chest-manage-card.component';

const MOCK_CHEST: ChestResponse = {
  chestId: 42,
  courseId: 'course-1',
  name: 'Cofre Legendario',
  description: 'Un cofre con grandes tesoros',
  coinPrice: 250,
  status: 'PUBLISHED',
  showProbabilities: true,
  rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
  purchaseLimit: { maxPerStudent: 2, period: 'DAY' },
  prizes: [
    {
      prizeId: 1,
      rewardKind: 'ITEM',
      position: 0,
      rarity: 'COMMON',
      suggestedRarity: 'COMMON',
      probability: 60,
      sourceOfferId: 10,
      itemValue: 50,
      itemType: 'SHIELD',
      name: 'Escudo Básico',
    },
    {
      prizeId: 2,
      rewardKind: 'ITEM',
      position: 1,
      rarity: 'RARE',
      suggestedRarity: 'RARE',
      probability: 40,
      sourceOfferId: 11,
      itemValue: 200,
      itemType: 'LIFE',
      name: 'Poción de Vida',
    },
  ],
  warnings: [],
  createdAt: '2026-10-26T10:00:00Z',
  updatedAt: '2026-10-26T10:00:00Z',
  version: 1,
};

describe('ChestManageCardComponent', () => {
  let fixture: ComponentFixture<ChestManageCardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestManageCardComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestManageCardComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('chest', MOCK_CHEST);
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('draws the chest with the icon the professor picked', () => {
    const art = (): string => host().querySelector('.chest-art svg')?.innerHTML ?? '';
    const classic = art();

    fixture.componentRef.setInput('chest', { ...MOCK_CHEST, iconShape: 3, iconVariant: 'azure' });
    fixture.detectChanges();

    expect(classic).not.toBe('');
    expect(art()).not.toBe(classic);
  });

  it('renders the chest name and status badge', () => {
    expect(host().textContent).toContain('Cofre Legendario');
    expect(host().textContent).toContain('Publicado');
  });

  it('renders the coin price and prizes count', () => {
    expect(host().textContent).toContain('250');
    expect(host().textContent).toContain('2 premios');
  });

  it('keeps the "+N" counter in the prizes box, outside the sprites that can clip', () => {
    const prizes = Array.from({ length: 6 }, (_, index) => ({
      ...MOCK_CHEST.prizes[0],
      prizeId: index + 1,
      position: index,
    }));
    fixture.componentRef.setInput('chest', { ...MOCK_CHEST, prizes });
    fixture.detectChanges();

    const box = host().querySelector('.prizes-value');
    const sprites = box?.querySelector('.prize-sprites');
    const more = box?.querySelector('.more-prizes');
    expect(sprites?.querySelectorAll('app-item-art').length).toBe(4);
    expect(more?.textContent?.trim()).toBe('+2');
    expect(box?.contains(more ?? null)).toBe(true);
    expect(sprites?.contains(more ?? null)).toBe(false);
  });

  it('shows no warnings badge when the chest has no warnings', () => {
    expect(host().textContent).not.toContain('aviso');
  });

  it('names the warnings badge with its count, plural, and tooltip explanation (P7)', () => {
    const one = { code: 'AVERAGE_RETURN_ABOVE_PRICE', message: 'x' } as const;
    fixture.componentRef.setInput('chest', { ...MOCK_CHEST, warnings: [one] });
    fixture.detectChanges();
    expect(host().textContent).toContain('1 aviso');
    expect(host().textContent).not.toContain('1 avisos');
    const goldBadge = host().querySelectorAll('generic-badge')[1];
    expect(goldBadge?.getAttribute('title') ?? goldBadge?.textContent).toBeTruthy();

    fixture.componentRef.setInput('chest', { ...MOCK_CHEST, warnings: [one, one, one] });
    fixture.detectChanges();
    expect(host().textContent).toContain('3 avisos');
  });

  it('renders the purchase limit if set', () => {
    expect(host().textContent).toContain('Hasta 2 por estudiante (por día)');
  });

  it('links to the chest detail page', () => {
    const links = host().querySelectorAll<HTMLAnchorElement>('a[href]');
    const hrefs = Array.from(links).map(l => l.getAttribute('href'));
    expect(hrefs.some(h => h?.includes('/courses/course-1/market/chests/42'))).toBe(true);
  });

  describe('status actions (Taiga #14150)', () => {
    /** The visible buttons; the menu trigger has no text and is left out. */
    const controls = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('.card-actions button')).filter(
        c => !!c.textContent?.trim(),
      );
    const labels = (): string[] => controls().map(c => c.textContent?.trim() ?? '');
    const control = (label: string): HTMLElement | undefined =>
      controls().find(c => c.textContent?.trim() === label);
    const variantOf = (label: string): string | undefined =>
      Array.from(control(label)?.classList ?? [])
        .find(name => /^tpi-btn-(?!sm|md|lg)/.test(name))
        ?.replace('tpi-btn-', '');
    /** The entries of the "more" menu, as the card hands them to the kit dropdown. */
    const menu = (): { id: string; label: string; danger?: boolean }[] =>
      fixture.componentInstance.menuItems();
    const setChest = (patch: Partial<ChestResponse>): void => {
      fixture.componentRef.setInput('chest', { ...MOCK_CHEST, ...patch });
      fixture.detectChanges();
    };

    it.each<[ChestResponse['status'], string[]]>([
      ['DRAFT', ['Publicar']],
      ['PUBLISHED', []],
      ['DEACTIVATED', ['Reactivar']],
    ])('keeps only non-destructive commands of a %s chest in view (P7)', (status, expected) => {
      setChest({ status });
      expect(labels()).toEqual(expected);
    });

    it('puts seeing, editing, and destructive commands in the menu with danger flag (P7)', () => {
      expect(menu()).toEqual([
        { id: 'viewDetail', label: 'Ver detalle' },
        { id: 'edit', label: 'Editar' },
        { id: 'deactivate', label: 'Desactivar', danger: true },
      ]);

      setChest({ status: 'DRAFT' });
      expect(menu()).toEqual([
        { id: 'viewDetail', label: 'Ver detalle' },
        { id: 'edit', label: 'Editar' },
        { id: 'discardDraft', label: 'Descartar borrador', danger: true },
      ]);
    });

    it('emits detail and edit requests without navigating from the card', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const view = vi.fn();
      const edit = vi.fn();
      fixture.componentInstance.viewDetail.subscribe(view);
      fixture.componentInstance.edit.subscribe(edit);
      fixture.componentInstance.pick(menu()[0]);
      fixture.componentInstance.pick(menu()[1]);
      expect(view).toHaveBeenCalledWith(MOCK_CHEST);
      expect(edit).toHaveBeenCalledWith(MOCK_CHEST);
      expect(navigate).not.toHaveBeenCalled();
    });

    it('uses primary variants for visible non-destructive commands', () => {
      setChest({ status: 'DRAFT' });
      expect(variantOf('Publicar')).toBe('primary');
      setChest({ status: 'DEACTIVATED' });
      expect(variantOf('Reactivar')).toBe('primary');
    });

    it('names every command with the chest, since every card repeats them', () => {
      setChest({ status: 'DRAFT' });
      expect(control('Publicar')?.getAttribute('aria-label')).toBe('Publicar: Cofre Legendario');
    });

    it('emits the chest of each command (from buttons or menu)', () => {
      const emitted: string[] = [];
      const component = fixture.componentInstance;
      component.publish.subscribe(c => emitted.push(`publish ${c.chestId}`));
      component.discard.subscribe(c => emitted.push(`discard ${c.chestId}`));
      component.deactivate.subscribe(c => emitted.push(`deactivate ${c.chestId}`));
      component.reactivate.subscribe(c => emitted.push(`reactivate ${c.chestId}`));

      setChest({ status: 'DRAFT' });
      control('Publicar')?.click();
      component.pick(menu()[2]);
      setChest({ status: 'PUBLISHED' });
      component.pick(menu()[2]);
      setChest({ status: 'DEACTIVATED' });
      control('Reactivar')?.click();

      expect(emitted).toEqual(['publish 42', 'discard 42', 'deactivate 42', 'reactivate 42']);
    });

    it('disables the commands while the list is busy and emits nothing', () => {
      setChest({ status: 'DRAFT' });
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();
      let emitted = false;
      fixture.componentInstance.publish.subscribe(() => (emitted = true));

      expect(control('Publicar')?.hasAttribute('disabled')).toBe(true);
      control('Publicar')?.click();
      expect(emitted).toBe(false);
    });

    it('shows the busy text only on the command running on this chest', () => {
      setChest({ status: 'DEACTIVATED' });
      fixture.componentRef.setInput('busy', true);
      fixture.componentRef.setInput('running', 'reactivate');
      fixture.detectChanges();
      expect(labels()).toEqual(['Reactivando…']);
      expect(control('Reactivando…')?.getAttribute('aria-label')).toBe(
        'Reactivando…: Cofre Legendario',
      );

      fixture.componentRef.setInput('running', null);
      fixture.detectChanges();
      expect(labels()).toContain('Reactivar');
    });

    it('only offers the detail to a read-only professor', () => {
      setChest({ status: 'DRAFT' });
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();
      expect(labels()).toEqual([]);
      expect(menu().map(item => item.label)).toEqual(['Ver detalle']);
    });
  });
});
