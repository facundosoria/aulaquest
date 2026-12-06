import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericItemIcon } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';

import { ChestStudentPrize, OrderChestReward } from '../../data-access/chest.models';
import {
  ChestRouletteComponent,
  ROULETTE_TILES,
  ROULETTE_WINNER_INDEX,
} from './chest-roulette.component';

describe('ChestRouletteComponent', () => {
  let fixture: ComponentFixture<ChestRouletteComponent>;
  let component: ChestRouletteComponent;

  const mockPrizes: readonly ChestStudentPrize[] = [
    {
      prizeId: 1,
      rewardKind: 'ITEM',
      rarity: 'COMMON',
      itemType: 'SHIELD',
      name: 'Escudo de Bronce',
    },
    {
      prizeId: 2,
      rewardKind: 'ITEM',
      rarity: 'EPIC',
      itemType: 'BOOST_XP',
      name: 'Poción Mayor',
    },
  ];

  const mockWinner: OrderChestReward = {
    rewardId: 99,
    chestId: 10,
    chestName: 'Cofre',
    rewardName: 'Espada Legendaria',
    rarity: 'LEGENDARY',
    itemType: 'SHIELD',
    itemValue: 500,
    iconShape: 3,
    iconVariant: 'gold',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestRouletteComponent],
      providers: [
        provideFakeI18n({
          'marketplace.chests.coinsPrize.nameMany': '{{ amount }} monedas',
          'marketplace.chests.xpPrize.name': '{{ amount }} XP',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestRouletteComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('prizes', mockPrizes);
    fixture.detectChanges();
  });

  it('draws the strip window with the kit frame, depth shadow and studs', () => {
    const track = (fixture.nativeElement as HTMLElement).querySelector('.roulette')!;
    expect(track.classList.contains('tpi-card')).toBe(true);
    expect(track.classList.contains('tpi-studs')).toBe(true);
  });

  it('keeps the stored free tint on the winning roulette tile', () => {
    fixture.componentRef.setInput('round', {
      winner: { ...mockWinner, iconVariant: '#e03131' },
      nonce: 1,
    });
    fixture.detectChanges();
    const tile = (fixture.nativeElement as HTMLElement).querySelectorAll('li.tile')[
      ROULETTE_WINNER_INDEX
    ];
    expect(tile.querySelector('rect[fill="#e03131"]')).not.toBeNull();
  });

  it('generates a full strip of tiles on initialization', () => {
    const root = fixture.nativeElement as HTMLElement;
    const tiles = root.querySelectorAll('li.tile');
    expect(tiles.length).toBe(ROULETTE_TILES);
  });

  it('places the drawn prize at the winner index when round is triggered', () => {
    fixture.componentRef.setInput('round', { winner: mockWinner, nonce: 1 });
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const tiles = root.querySelectorAll('li.tile');
    const winnerTile = tiles[ROULETTE_WINNER_INDEX];
    expect(winnerTile.textContent).toContain('Espada Legendaria');
    expect(winnerTile.classList.contains('rarity-legendary')).toBe(true);
  });

  it('draws a coins winner as a coin named by its amount (DEC-035 H6)', () => {
    const coinsWinner: OrderChestReward = {
      rewardId: 98,
      chestId: 10,
      chestName: 'Cofre',
      rewardName: '150 monedas (backend)',
      rarity: 'EPIC',
      rewardKind: 'COINS',
      coinAmount: 150,
      itemValue: 150,
    };
    fixture.componentRef.setInput('round', { winner: coinsWinner, nonce: 1 });
    fixture.detectChanges();

    const winnerTile = (fixture.nativeElement as HTMLElement).querySelectorAll('li.tile')[
      ROULETTE_WINNER_INDEX
    ];
    expect(winnerTile.textContent).toContain('150 monedas');
    expect(winnerTile.textContent).not.toContain('(backend)');
    const icons = fixture.debugElement.queryAll(By.directive(GenericItemIcon));
    const winnerIcon = icons[ROULETTE_WINNER_INDEX].componentInstance as GenericItemIcon;
    expect(winnerIcon.kind()).toBe('coin');
  });

  it('draws an XP winner with the xp sprite, named by its amount (DEC-033)', () => {
    const xpWinner: OrderChestReward = {
      rewardId: 97,
      chestId: 10,
      chestName: 'Cofre',
      rewardName: '1.500 XP (backend)',
      rarity: 'RARE',
      rewardKind: 'XP',
      xpAmount: 1500,
    };
    fixture.componentRef.setInput('round', { winner: xpWinner, nonce: 1 });
    fixture.detectChanges();

    const winnerTile = (fixture.nativeElement as HTMLElement).querySelectorAll('li.tile')[
      ROULETTE_WINNER_INDEX
    ];
    expect(winnerTile.textContent).toContain('1.500 XP');
    expect(winnerTile.textContent).not.toContain('(backend)');
    const icons = fixture.debugElement.queryAll(By.directive(GenericItemIcon));
    const winnerIcon = icons[ROULETTE_WINNER_INDEX].componentInstance as GenericItemIcon;
    expect(winnerIcon.kind()).toBe('xp');
  });

  it('loops the strip while the draw is pending and stops looping when the round arrives', () => {
    const root = fixture.nativeElement as HTMLElement;
    const roulette = root.querySelector('.roulette')!;

    fixture.componentRef.setInput('waiting', true);
    fixture.detectChanges();
    expect(roulette.classList.contains('looping')).toBe(true);

    fixture.componentRef.setInput('waiting', false);
    fixture.componentRef.setInput('round', { winner: mockWinner, nonce: 4 });
    fixture.detectChanges();
    expect(roulette.classList.contains('looping')).toBe(false);
    expect(roulette.classList.contains('spinning')).toBe(true);
  });

  it('stops looping without a result when the draw fails', () => {
    const root = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('waiting', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('waiting', false);
    fixture.detectChanges();

    expect(root.querySelector('.roulette')!.classList.contains('looping')).toBe(false);
  });

  it('skips animation and immediately resolves when prefers-reduced-motion is active', () => {
    const originalMatchMedia = window.matchMedia;
    window.matchMedia = vi.fn().mockImplementation((query: string) => ({
      matches: query.includes('prefers-reduced-motion'),
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }));

    let stoppedPrize: OrderChestReward | ChestStudentPrize | null = null;
    component.stopped.subscribe(prize => {
      stoppedPrize = prize;
    });

    fixture.componentRef.setInput('round', { winner: mockWinner, nonce: 2 });
    fixture.detectChanges();

    expect<OrderChestReward | ChestStudentPrize | null>(stoppedPrize).toEqual(mockWinner);

    window.matchMedia = originalMatchMedia;
  });

  it('emits stopped event and resets spinning state on finish', () => {
    let stoppedPrize: OrderChestReward | ChestStudentPrize | null = null;
    component.stopped.subscribe(prize => {
      stoppedPrize = prize;
    });

    fixture.componentRef.setInput('round', { winner: mockWinner, nonce: 3 });
    fixture.detectChanges();

    // Trigger transitionend on the strip
    const root = fixture.nativeElement as HTMLElement;
    const strip = root.querySelector('ol.strip')!;
    strip.dispatchEvent(new Event('transitionend'));

    expect<OrderChestReward | ChestStudentPrize | null>(stoppedPrize).toEqual(mockWinner);
  });

  it('keeps the winner on the strip when the same prizes are reloaded after the spin', () => {
    fixture.componentRef.setInput('round', { winner: mockWinner, nonce: 5 });
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    root.querySelector('ol.strip')!.dispatchEvent(new Event('transitionend'));
    fixture.componentRef.setInput('round', null);
    fixture.detectChanges();

    // The chests reload after a win and bring the same prizes in a new array.
    fixture.componentRef.setInput(
      'prizes',
      mockPrizes.map(prize => ({ ...prize })),
    );
    fixture.detectChanges();

    const tiles = root.querySelectorAll('li.tile');
    expect(tiles[ROULETTE_WINNER_INDEX].textContent).toContain('Espada Legendaria');
  });
});
