import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericItemIcon } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ChestStudentPrize } from '../../data-access/chest.models';
import { ChestPrizeCardComponent } from './chest-prize-card.component';

describe('ChestPrizeCardComponent', () => {
  let fixture: ComponentFixture<ChestPrizeCardComponent>;

  const mockPrize: ChestStudentPrize = {
    prizeId: 10,
    rewardKind: 'ITEM',
    rarity: 'EPIC',
    probability: 12.5,
    itemType: 'SHIELD',
    name: 'Escudo del Fénix',
    description: 'Bloquea hasta dos intentos fallidos',
    iconShape: 2,
    iconVariant: 'default',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestPrizeCardComponent],
      providers: [
        provideFakeI18n({
          'marketplace.chests.rarity.EPIC': 'Épico',
          'marketplace.chests.coinsPrize.nameMany': '{{ amount }} monedas',
          'marketplace.chests.student.probabilitiesHidden': 'Probabilidades ocultas por el docente',
          'marketplace.chests.student.probabilitiesHiddenHint':
            'El docente configuró este cofre para no mostrar las probabilidades exactas.',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestPrizeCardComponent);
    fixture.componentRef.setInput('prize', mockPrize);
    fixture.detectChanges();
  });

  it('draws the card with the kit frame, depth shadow and studs', () => {
    const card = (fixture.nativeElement as HTMLElement).querySelector('.prize-card')!;
    expect(card.classList.contains('tpi-card')).toBe(true);
    expect(card.classList.contains('tpi-studs')).toBe(true);
    expect(card.classList.contains('rarity-epic')).toBe(true);
  });

  it('draws the stored free tint instead of dropping it to the kit default', () => {
    fixture.componentRef.setInput('prize', { ...mockPrize, iconVariant: '#e03131' });
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('rect[fill="#e03131"]'),
    ).not.toBeNull();
  });

  it('falls back safely when the backend sends an unsupported colour', () => {
    fixture.componentRef.setInput('prize', { ...mockPrize, iconVariant: 'unknown' });
    expect(() => fixture.detectChanges()).not.toThrow();
    const icon = fixture.debugElement.query(By.directive(GenericItemIcon))
      .componentInstance as GenericItemIcon;
    expect(icon.variant()).toBe('default');
  });

  it('renders prize details and formatted probability', () => {
    const root = fixture.nativeElement as HTMLElement;
    const text = root.textContent ?? '';
    expect(text).toContain('Escudo del Fénix');
    expect(text).toContain('Épico');
    expect(text).toContain('12,5 %');
    expect(text).toContain('Bloquea hasta dos intentos fallidos');
  });

  it('hides probability when showProbability is false', () => {
    fixture.componentRef.setInput('showProbability', false);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const text = root.textContent ?? '';
    expect(text).toContain('Probabilidades ocultas por el docente');
    expect(text).not.toContain('12,5');
  });

  it('shows a coins prize as a coin named by its amount (DEC-035 H6)', () => {
    fixture.componentRef.setInput('prize', {
      ...mockPrize,
      rewardKind: 'COINS',
      itemType: null,
      coinAmount: 1500,
      name: 'Etiqueta del backend',
      description: null,
    } satisfies ChestStudentPrize);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('1.500 monedas');
    expect(text).not.toContain('Etiqueta del backend');
    const icon = fixture.debugElement.query(By.directive(GenericItemIcon))
      .componentInstance as GenericItemIcon;
    expect(icon.kind()).toBe('coin');
  });
});
