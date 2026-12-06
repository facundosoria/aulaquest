import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ChestStudentView } from '../../data-access/chest.models';
import { ChestCardComponent } from './chest-card.component';

describe('ChestCardComponent', () => {
  let fixture: ComponentFixture<ChestCardComponent>;
  let component: ChestCardComponent;

  const mockChest: ChestStudentView = {
    chestId: 101,
    courseId: 'course-1',
    name: 'Cofre Legendario',
    description: 'Contiene ítems épicos y legendarios',
    coinPrice: 350,
    showProbabilities: true,
    purchaseLimit: {
      maxPerStudent: 5,
      period: 'WEEK',
      remainingInPeriod: 3,
    },
    prizes: [
      {
        prizeId: 1,
        rewardKind: 'ITEM',
        rarity: 'COMMON',
        itemType: 'SHIELD',
        name: 'Escudo Simple',
      },
      {
        prizeId: 2,
        rewardKind: 'ITEM',
        rarity: 'LEGENDARY',
        itemType: 'BOOST_XP',
        name: 'Corona Dorada',
      },
    ],
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestCardComponent],
      providers: [
        provideFakeI18n({
          'marketplace.chests.rarity.LEGENDARY': 'Legendario',
          'marketplace.chests.student.remainingInPeriod':
            'Restantes este período: {{ remaining }} de {{ max }}',
          'marketplace.chests.student.unlimited': 'Sin límite de compras',
          'marketplace.chests.student.pick': 'Elegir',
          'marketplace.chests.student.pickAria': 'Elegir cofre {{ name }}',
          'marketplace.shop.insufficientBalance': 'Saldo insuficiente',
          'marketplace.shop.blockedAria': '{{ name }}: {{ reason }}',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestCardComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('chest', mockChest);
    fixture.detectChanges();
  });

  it('renders chest name, price and highest rarity badge', () => {
    const root = fixture.nativeElement as HTMLElement;
    const text = root.textContent ?? '';
    expect(text).toContain('Cofre Legendario');
    expect(text).toContain('350');
    expect(text).toContain('Legendario');
    expect(text).toContain('Restantes este período: 3 de 5');
  });

  it('draws the classic chest until the professor picks another icon', () => {
    const artOf = (chest: ChestStudentView): string => {
      fixture.componentRef.setInput('chest', chest);
      fixture.detectChanges();
      return (
        (fixture.nativeElement as HTMLElement).querySelector('.chest-art svg')?.innerHTML ?? ''
      );
    };
    const classic = artOf(mockChest);

    expect(classic).not.toBe('');
    expect(artOf({ ...mockChest, iconShape: 3 })).not.toBe(classic);
    expect(artOf({ ...mockChest, iconVariant: 'emerald' })).not.toBe(classic);
  });

  it('emits selected when the pick button is clicked', () => {
    let emitted: ChestStudentView | null = null;
    component.selected.subscribe(chest => {
      emitted = chest;
    });

    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector<HTMLButtonElement>('button');
    expect(button).toBeTruthy();
    button?.click();

    expect<ChestStudentView | null>(emitted).toEqual(mockChest);
  });

  it('emits selected once when the card body is clicked', () => {
    const picked = vi.fn();
    component.selected.subscribe(picked);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.chest-name')!.click();

    expect(picked).toHaveBeenCalledTimes(1);
    expect(picked).toHaveBeenCalledWith(mockChest);
  });

  it('emits selected only once when the button is clicked (the click also reaches the card)', () => {
    const picked = vi.fn();
    component.selected.subscribe(picked);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')!.click();

    expect(picked).toHaveBeenCalledTimes(1);
  });

  it('ignores a click on the card body when the limit is exhausted', () => {
    fixture.componentRef.setInput('chest', {
      ...mockChest,
      purchaseLimit: { ...mockChest.purchaseLimit!, remainingInPeriod: 0 },
    });
    fixture.detectChanges();
    const picked = vi.fn();
    component.selected.subscribe(picked);

    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.chest-name')!.click();

    expect(picked).not.toHaveBeenCalled();
  });

  it('disables pick button when limit is exhausted', () => {
    fixture.componentRef.setInput('chest', {
      ...mockChest,
      purchaseLimit: { ...mockChest.purchaseLimit!, remainingInPeriod: 0 },
    });
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector<HTMLButtonElement>('button');
    expect(button?.disabled).toBe(true);
  });

  it('shows disabled "Saldo insuficiente" when student balance is below the chest price (A24)', () => {
    fixture.componentRef.setInput('balance', 0);
    fixture.detectChanges();

    const picked = vi.fn();
    component.selected.subscribe(picked);

    const root = fixture.nativeElement as HTMLElement;
    const button = root.querySelector<HTMLButtonElement>('button')!;
    expect(button.disabled).toBe(true);
    expect(button.textContent?.trim()).toBe('Saldo insuficiente');
    expect(button.getAttribute('aria-label')).toBe('Cofre Legendario: Saldo insuficiente');

    root.querySelector<HTMLElement>('.chest-name')!.click();
    expect(picked).not.toHaveBeenCalled();

    fixture.componentRef.setInput('balance', 350);
    fixture.detectChanges();
    expect(button.disabled).toBe(false);
    expect(button.textContent?.trim()).toBe('Elegir');
  });
});
