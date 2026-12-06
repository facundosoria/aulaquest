import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ChestResponse } from '../../data-access/chest.models';
import { ChestManageRowComponent } from './chest-manage-row.component';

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
  ],
  warnings: [],
  createdAt: '2026-10-26T10:00:00Z',
  updatedAt: '2026-10-26T10:00:00Z',
  version: 1,
};

describe('ChestManageRowComponent', () => {
  let fixture: ComponentFixture<ChestManageRowComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestManageRowComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestManageRowComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('chest', MOCK_CHEST);
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('wears the kit card frame with its studs', () => {
    const row = host().querySelector('.chest-row');

    expect(row?.classList).toContain('tpi-card');
    expect(row?.classList).toContain('tpi-studs');
  });

  it('draws the chest with the icon the professor picked', () => {
    const art = (): string => host().querySelector('.art svg')?.innerHTML ?? '';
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
    expect(host().textContent).toContain('1 premio');
    expect(host().textContent).not.toContain('1 premios');
  });

  it('shows no warnings badge when the chest has no warnings', () => {
    expect(host().textContent).not.toContain('aviso');
  });

  it('names the warnings badge with its count and plural', () => {
    const one = { code: 'AVERAGE_RETURN_ABOVE_PRICE', message: 'x' } as const;
    fixture.componentRef.setInput('chest', { ...MOCK_CHEST, warnings: [one] });
    fixture.detectChanges();
    expect(host().textContent).toContain('1 aviso');
    expect(host().textContent).not.toContain('1 avisos');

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
    const controls = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('.actions button, .actions a'));
    const labels = (): string[] => controls().map(c => c.textContent?.trim() ?? '');
    const control = (label: string): HTMLElement | undefined =>
      controls().find(c => c.textContent?.trim() === label);
    const variantOf = (label: string): string | undefined =>
      Array.from(control(label)?.classList ?? [])
        .find(name => /^tpi-btn-(?!sm|md|lg)/.test(name))
        ?.replace('tpi-btn-', '');
    const setChest = (patch: Partial<ChestResponse>): void => {
      fixture.componentRef.setInput('chest', { ...MOCK_CHEST, ...patch });
      fixture.detectChanges();
    };

    it.each<[ChestResponse['status'], string[]]>([
      ['DRAFT', ['Ver detalle', 'Publicar', 'Editar', 'Descartar borrador']],
      ['PUBLISHED', ['Ver detalle', 'Editar', 'Desactivar']],
      ['DEACTIVATED', ['Ver detalle', 'Reactivar', 'Editar']],
    ])('offers a %s chest its actions in the order of Metas', (status, expected) => {
      setChest({ status });
      expect(labels()).toEqual(expected);
    });

    it('uses the variants of goal-row, with the edit icon', () => {
      setChest({ status: 'DRAFT' });
      expect(variantOf('Ver detalle')).toBe('ghost');
      expect(variantOf('Editar')).toBe('secondary');
      expect(control('Editar')?.querySelector('generic-icon')).toBeTruthy();
      expect(variantOf('Publicar')).toBe('primary');
      expect(variantOf('Descartar borrador')).toBe('danger');
      setChest({ status: 'PUBLISHED' });
      expect(variantOf('Desactivar')).toBe('danger');
      setChest({ status: 'DEACTIVATED' });
      expect(variantOf('Reactivar')).toBe('primary');
    });

    it('emits the chest of each command', () => {
      const emitted: string[] = [];
      const component = fixture.componentInstance;
      component.publish.subscribe(c => emitted.push(`publish ${c.chestId}`));
      component.discard.subscribe(c => emitted.push(`discard ${c.chestId}`));
      component.deactivate.subscribe(c => emitted.push(`deactivate ${c.chestId}`));
      component.reactivate.subscribe(c => emitted.push(`reactivate ${c.chestId}`));

      setChest({ status: 'DRAFT' });
      control('Publicar')?.click();
      control('Descartar borrador')?.click();
      setChest({ status: 'PUBLISHED' });
      control('Desactivar')?.click();
      setChest({ status: 'DEACTIVATED' });
      control('Reactivar')?.click();

      expect(emitted).toEqual(['publish 42', 'discard 42', 'deactivate 42', 'reactivate 42']);
    });

    it('shows the busy text on the running command and disables the others', () => {
      setChest({ status: 'DRAFT' });
      fixture.componentRef.setInput('busy', true);
      fixture.componentRef.setInput('running', 'discardDraft');
      fixture.detectChanges();

      expect(labels()).toEqual(['Ver detalle', 'Publicar', 'Editar', 'Descartando…']);
      expect(control('Publicar')?.hasAttribute('disabled')).toBe(true);
      expect(control('Descartando…')?.getAttribute('aria-label')).toBe(
        'Descartando…: Cofre Legendario',
      );
    });

    it('only offers the detail to a read-only professor', () => {
      setChest({ status: 'PUBLISHED' });
      fixture.componentRef.setInput('readOnly', true);
      fixture.detectChanges();
      expect(labels()).toEqual(['Ver detalle']);
    });
  });
});
