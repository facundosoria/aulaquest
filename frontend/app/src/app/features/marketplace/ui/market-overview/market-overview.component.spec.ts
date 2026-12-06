import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketOverviewComponent } from './market-overview.component';

describe('MarketOverviewComponent', () => {
  let fixture: ComponentFixture<MarketOverviewComponent>;

  function render(inputs: Record<string, unknown> = {}): string {
    fixture = TestBed.createComponent(MarketOverviewComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [MarketOverviewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  it('shows a dash for every figure that is still unknown', () => {
    const text = render();

    expect(text).toContain('Publicado ahora —');
    expect(text).toContain('Compras esta semana —');
    expect(text).toContain('Meta del curso —');
  });

  it('says how many offers are published and how many are paused', () => {
    expect(render({ published: 9, paused: 2 })).toContain('9 2 pausados');
    expect(render({ published: 9, paused: 1 })).toContain('1 pausado');
    expect(render({ published: 9, paused: 0 })).toContain('Ninguno pausado');
  });

  it('shows the purchases of the week with the coins they spent', () => {
    const text = render({ purchases: 37, purchaseCoins: 5400 });

    expect(text).toContain('37');
    expect(text).toContain('5.400 monedas');
  });

  it('shows how far the open goal has got, or that there is none', () => {
    const goal = render({ goal: { percent: 64, confirmed: 3200, target: 5000 } });
    expect(goal).toContain('64 %');
    expect(goal).toContain('3.200 de 5.000 monedas');

    expect(render({ goal: null })).toContain('Sin meta activa');
  });
});
