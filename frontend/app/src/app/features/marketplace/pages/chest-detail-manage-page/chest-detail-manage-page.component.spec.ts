import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { expect, vi } from 'vitest';
import { GenericItemIcon } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { CatalogManageService } from '../../data-access/catalog-manage.service';
import { ChestManageService } from '../../data-access/chest-manage.service';
import { ChestResponse } from '../../data-access/chest.models';
import { ChestDetailManagePageComponent } from './chest-detail-manage-page.component';

const MOCK_CHEST_DRAFT: ChestResponse = {
  chestId: 55,
  courseId: 'C1',
  name: 'Cofre en Borrador',
  description: 'Descripción de prueba',
  coinPrice: 300,
  status: 'DRAFT',
  showProbabilities: true,
  rarityWeights: { common: 60, rare: 25, epic: 12, legendary: 3 },
  purchaseLimit: { maxPerStudent: 5, period: 'WEEK' },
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
      name: 'Escudo Simple',
    },
    {
      prizeId: 2,
      rewardKind: 'ITEM',
      position: 1,
      rarity: 'RARE',
      suggestedRarity: 'RARE',
      probability: 40,
      sourceOfferId: 20,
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

describe('ChestDetailManagePageComponent', () => {
  let fixture: ComponentFixture<ChestDetailManagePageComponent>;
  let component: ChestDetailManagePageComponent;
  let chestService: {
    chest: ReturnType<typeof vi.fn>;
    publish: ReturnType<typeof vi.fn>;
    deactivate: ReturnType<typeof vi.fn>;
    delete: ReturnType<typeof vi.fn>;
  };
  let chestSignal: ReturnType<typeof signal<ChestResponse | undefined>>;
  let toast: { show: ReturnType<typeof vi.fn> };
  let router: Router;

  beforeEach(async () => {
    chestSignal = signal<ChestResponse | undefined>(MOCK_CHEST_DRAFT);

    chestService = {
      chest: vi.fn(() => ({
        value: chestSignal,
        isLoading: signal(false),
        error: signal(null),
        reload: vi.fn(),
      })),
      publish: vi.fn(() => of({ ...MOCK_CHEST_DRAFT, status: 'PUBLISHED' })),
      deactivate: vi.fn(() => of({ ...MOCK_CHEST_DRAFT, status: 'DEACTIVATED' })),
      delete: vi.fn(() => of(undefined)),
    };

    const permissions = {
      can: vi.fn(() => true),
    };

    toast = {
      show: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [ChestDetailManagePageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ChestManageService, useValue: chestService },
        // The whole course catalog, for the icon each offer shows today: none here.
        {
          provide: CatalogManageService,
          useValue: {
            catalogResource: vi.fn(() => ({
              value: signal([]),
              isLoading: signal(false),
              error: signal(undefined),
            })),
          },
        },
        courseMarketContextDouble(signal(false), {
          name: signal('Curso de Prueba'),
        }),
        { provide: PermissionsService, useValue: permissions },
        { provide: ToastService, useValue: toast },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    fixture = TestBed.createComponent(ChestDetailManagePageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('chestId', '55');
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** Text with the non-breaking space of es-AR percentages turned into a plain one. */
  const plain = (node: Element | null | undefined): string =>
    (node?.textContent ?? '').replace(/\u00a0/g, ' ');

  it('shows its own warning texts naming the prize, never the backend message', () => {
    chestSignal.set({
      ...MOCK_CHEST_DRAFT,
      warnings: [
        { code: 'PRIZE_WORTH_MORE_THAN_CHEST', message: 'Mensaje del backend', prizePosition: 1 },
        { code: 'EMPTY_RARITY_WITH_WEIGHT', message: 'Mensaje del backend', rarity: 'LEGENDARY' },
      ],
    });
    fixture.detectChanges();

    const text = host().textContent ?? '';
    expect(text).toContain('Poción de Vida vale más que el cofre.');
    expect(text).toContain('La rareza Legendaria tiene peso pero ningún premio');
    expect(text).not.toContain('Mensaje del backend');
  });

  it('draws the chest with the icon the professor picked', () => {
    const art = (chest: ChestResponse): string => {
      chestSignal.set(chest);
      fixture.detectChanges();
      return (
        (fixture.nativeElement as HTMLElement).querySelector('.summary-art svg')?.innerHTML ?? ''
      );
    };
    const classic = art(MOCK_CHEST_DRAFT);

    expect(classic).not.toBe('');
    expect(art({ ...MOCK_CHEST_DRAFT, iconShape: 3, iconVariant: 'azure' })).not.toBe(classic);
  });

  it('renders the chest details, summary and prizes table', () => {
    expect(host().textContent).toContain('Cofre en Borrador');
    expect(host().textContent).toContain('Borrador');
    expect(host().textContent).toContain('300');
    expect(host().textContent).toContain('Escudo Simple');
    expect(host().textContent).toContain('Poción de Vida');
    expect(host().textContent).toContain('Hasta 5 por estudiante (por semana)');
  });

  it('shows each prize probability in the es-AR format', () => {
    const text = host().textContent ?? '';
    expect(text).toContain('60 %');
    expect(text).toContain('40 %');
  });

  it('groups the prizes from Legendary to Common, each group with its weight and share', () => {
    const rows = [...host().querySelectorAll('tbody tr')].map(r => plain(r).trim());

    expect(rows[0]).toContain('Rara');
    expect(rows[0]).toContain('Peso 25 · 40 % del sorteo');
    expect(rows[1]).toContain('Poción de Vida');
    expect(rows[2]).toContain('Común');
    expect(rows[2]).toContain('Peso 60 · 60 % del sorteo');
    expect(rows[3]).toContain('Escudo Simple');
  });

  it('names the rarity of each prize for screen readers, since the group row is not a header', () => {
    const hidden = [...host().querySelectorAll('tbody .tpi-sr-only')].map(e =>
      e.textContent?.trim(),
    );

    expect(hidden).toEqual(['Rara:', 'Común:']);
  });

  it('shows a coins prize as a coin named by its amount, of type Monedas (DEC-035 H6)', () => {
    chestSignal.set({
      ...MOCK_CHEST_DRAFT,
      prizes: [
        MOCK_CHEST_DRAFT.prizes[0],
        {
          ...MOCK_CHEST_DRAFT.prizes[1],
          rewardKind: 'COINS',
          itemType: null,
          coinAmount: 1500,
          itemValue: 1500,
          name: 'Etiqueta del backend',
        },
      ],
      warnings: [
        { code: 'PRIZE_WORTH_MORE_THAN_CHEST', message: 'Mensaje del backend', prizePosition: 1 },
      ],
    });
    fixture.detectChanges();

    const text = host().textContent ?? '';
    expect(text).toContain('1.500 monedas vale más que el cofre.');
    expect(text).toContain('Monedas');
    expect(text).not.toContain('Etiqueta del backend');
    const kinds = fixture.debugElement
      .queryAll(By.directive(GenericItemIcon))
      .map(icon => (icon.componentInstance as GenericItemIcon).kind());
    expect(kinds).toContain('coin');
  });

  it('shows an XP prize as XP named by its amount, with no coin value nor suggestion (DEC-033)', () => {
    chestSignal.set({
      ...MOCK_CHEST_DRAFT,
      prizes: [
        MOCK_CHEST_DRAFT.prizes[0],
        {
          ...MOCK_CHEST_DRAFT.prizes[1],
          rewardKind: 'XP',
          rarity: 'EPIC',
          suggestedRarity: null,
          sourceOfferId: null as unknown as number,
          itemType: null,
          itemValue: null,
          xpAmount: 1500,
          name: 'Etiqueta del backend',
        },
      ],
    });
    fixture.detectChanges();

    const text = plain(host());
    expect(text).toContain('1.500 XP');
    expect(text).toContain('Sin valor en monedas');
    expect(text).not.toContain('Etiqueta del backend');
    expect(text).not.toContain('Rareza sugerida');
    expect(text).not.toContain('itemType.null');
    const kinds = fixture.debugElement
      .queryAll(By.directive(GenericItemIcon))
      .map(icon => (icon.componentInstance as GenericItemIcon).kind());
    expect(kinds).toContain('xp');
  });

  it('says that a rarity with weight 0 never comes out', () => {
    chestSignal.set({
      ...MOCK_CHEST_DRAFT,
      rarityWeights: { common: 60, rare: 0, epic: 12, legendary: 3 },
      prizes: [
        { ...MOCK_CHEST_DRAFT.prizes[0], probability: 100 },
        { ...MOCK_CHEST_DRAFT.prizes[1], probability: 0 },
      ],
    });
    fixture.detectChanges();

    expect(host().textContent).toContain('Peso 0 · no sale en el sorteo');
  });

  it('shows the summary strip with price, prizes, average value and weights', () => {
    const strip = plain(host().querySelector('.tpi-stat-strip'));

    expect(strip).toContain('2 premios en 2 rarezas');
    // (60 * 50 + 25 * 200) / 85 = 94.1176...
    expect(strip).toContain('94,12');
    expect(strip).toContain('31,37 % del precio');
    expect(strip).toContain('Legendaria 3 · Épica 12 · Rara 25 · Común 60');
    expect(strip).not.toContain('Por encima del precio');
  });

  it('marks the average above the price with the same rule as the backend warning', () => {
    chestSignal.set({ ...MOCK_CHEST_DRAFT, coinPrice: 94 });
    fixture.detectChanges();

    const strip = plain(host().querySelector('.tpi-stat-strip'));
    expect(strip).toContain('Por encima del precio');
    expect(strip).toContain('100,13 % del precio');
  });

  it('flags a prize worth more than the chest without relying on the icon alone', () => {
    const flagged = [...host().querySelectorAll('tbody tr')].filter(r =>
      r.textContent?.includes('(vale más que el cofre)'),
    );

    expect(flagged.length).toBe(0);

    chestSignal.set({ ...MOCK_CHEST_DRAFT, coinPrice: 100 });
    fixture.detectChanges();

    const rows = [...host().querySelectorAll('tbody tr')].filter(r =>
      r.textContent?.includes('(vale más que el cofre)'),
    );
    expect(rows.length).toBe(1);
    expect(rows[0].textContent).toContain('Poción de Vida');
  });

  it('opens publish confirm modal and calls publish when confirmed', () => {
    expect(component.publishModalOpen()).toBe(false);

    component.onPublish();

    expect(chestService.publish).toHaveBeenCalledWith('C1', '55');
    expect(toast.show).toHaveBeenCalledWith('success', expect.any(String));
  });

  it('renders the discard button with "Descartar borrador" for draft chests', () => {
    const discardBtn = host().querySelector('generic-button[destructive][variant="ghost"]');
    expect(discardBtn).not.toBeNull();
    expect(discardBtn?.textContent).toContain('Descartar borrador');
  });

  it('opens discard confirmation modal with aligned texts', () => {
    expect(component.deleteModalOpen()).toBe(false);

    const discardBtn = host().querySelector<HTMLElement>(
      'generic-button[destructive][variant="ghost"]',
    )!;
    discardBtn.click();
    fixture.detectChanges();

    expect(component.deleteModalOpen()).toBe(true);
    const modal = host().querySelector('generic-confirm-modal');
    expect(modal).not.toBeNull();
  });

  it('shows "Descartando…" while discard is in flight', () => {
    component.actionInFlight.set(true);
    component.actionKind.set('discard');
    fixture.detectChanges();

    const hostEl = host().querySelector('generic-button[destructive][variant="ghost"]');
    expect(hostEl?.textContent).toContain('Descartando…');
    const nativeBtn = hostEl?.querySelector('button');
    expect(nativeBtn?.disabled).toBe(true);
  });

  it('calls delete when confirmed, shows success toast and navigates', () => {
    component.onDelete();

    expect(chestService.delete).toHaveBeenCalledWith('C1', '55');
    expect(toast.show).toHaveBeenCalledWith('success', 'Borrador descartado.');
    expect(router.navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'chests']);
  });

  describe('in the side panel', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('returnTo', 'chests');
      fixture.detectChanges();
    });

    it('draws the chest without the page header or its back link', () => {
      expect(host().querySelector('app-page')).toBeNull();
      expect(host().querySelector('app-back-link')).toBeNull();
      expect(host().classList.contains('is-embedded')).toBe(true);
      expect(host().querySelector('.embedded-title')?.textContent).toContain('Cofre en Borrador');
      expect(host().querySelector('generic-card')).not.toBeNull();
    });

    it('keeps the status and the actions, with Editar pointing at the edit form', () => {
      expect(host().querySelector('.embedded-head generic-badge')).not.toBeNull();
      const edit = host().querySelector('.embedded-head a');
      expect(edit?.getAttribute('href')).toBe('/courses/C1/market/chests/55/edit');
      expect(host().querySelector('.embedded-head .head-actions')?.textContent).toContain(
        'Descartar borrador',
      );
    });

    it('returns to the section it was opened from after discarding the draft', () => {
      component.onDelete();

      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'chests']);
    });

    it('returns to the catalog when the route says so', () => {
      fixture.componentRef.setInput('returnTo', '');
      component.onDelete();

      expect(router.navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market']);
    });
  });

  it('keeps the page header outside the side panel', () => {
    expect(host().querySelector('app-page')).not.toBeNull();
    expect(host().classList.contains('is-embedded')).toBe(false);
  });

  it('does not render discard button for non-draft chests', () => {
    chestSignal.set({ ...MOCK_CHEST_DRAFT, status: 'PUBLISHED' });
    fixture.detectChanges();

    const discardBtn = host().querySelector('generic-button[destructive][variant="ghost"]');
    expect(discardBtn).toBeNull();
  });

  it('calls deactivate when confirmed for a published chest', () => {
    chestSignal.set({ ...MOCK_CHEST_DRAFT, status: 'PUBLISHED' });
    fixture.detectChanges();

    component.onDeactivate();

    expect(chestService.deactivate).toHaveBeenCalledWith('C1', '55');
    expect(toast.show).toHaveBeenCalledWith('success', expect.any(String));
  });
});
