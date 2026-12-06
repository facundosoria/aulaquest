import { OverlayContainer } from '@angular/cdk/overlay';
import { untracked } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';

import { DomainConsumption } from '../../data-access/ai-consumption.models';
import { DomainsRankingTableComponent } from './domains-ranking-table.component';

const SAMPLE_ITEMS: DomainConsumption[] = [
  {
    domain: 'tutor',
    calls: 1500,
    tokensIn: 50000,
    tokensOut: 20000,
    costUsd: '60.0000',
    avgCostPerCallUsd: '0.0400',
    errors: 0,
    errorRatePct: '0.00',
  },
  {
    domain: 'agent',
    calls: 500,
    tokensIn: 30000,
    tokensOut: 10000,
    costUsd: '40.0000',
    avgCostPerCallUsd: '0.0800',
    errors: 5,
    errorRatePct: '1.00',
  },
];

describe('DomainsRankingTableComponent', () => {
  let fixture: ComponentFixture<DomainsRankingTableComponent>;
  let component: DomainsRankingTableComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DomainsRankingTableComponent],
      providers: [provideRouter([]), provideSwitchableI18n()],
    });
    const i18n = TestBed.inject(I18nPort);
    const translate = i18n.t.bind(i18n);
    // Production t() translates once without tracking the active language.
    i18n.t = (key, params): string => untracked(() => translate(key, params));
    fixture = TestBed.createComponent(DomainsRankingTableComponent);
    component = fixture.componentInstance;
  });

  it('renders rows in the order given by items', () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const rows = host.querySelectorAll('tbody tr');
    expect(rows.length).toBe(2);

    expect(rows[0].textContent).toContain('Tutor');
    expect(rows[0].textContent).toContain('US$ 60,00');
    expect(rows[1].textContent).toContain('Asistente del cuaderno');
    expect(rows[1].textContent).toContain('US$ 40,00');
    expect(rows[1].textContent).toContain('5 (1 %)');
  });

  it('emits detailRequested when clicking the domain name button', () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    let emittedDomain: string | undefined;
    component.detailRequested.subscribe(domain => {
      emittedDomain = domain;
    });

    const host = fixture.nativeElement as HTMLElement;
    const btn =
      host.querySelector<HTMLElement>('.domain-btn button') ??
      host.querySelector<HTMLElement>('generic-button button');
    btn?.click();

    expect(emittedDomain).toBe('tutor');
  });

  it('emits detailRequested when picking Ver detalle from row actions menu', () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    let emittedDomain: string | undefined;
    component.detailRequested.subscribe(domain => {
      emittedDomain = domain;
    });

    const host = fixture.nativeElement as HTMLElement;
    const menuBtn = host.querySelector<HTMLButtonElement>('tbody tr generic-dropdown button');
    menuBtn?.click();
    fixture.detectChanges();

    const overlay = TestBed.inject(OverlayContainer).getContainerElement();
    const actionItem = Array.from(overlay.querySelectorAll<HTMLElement>('[role="menuitem"]')).find(
      el => el.textContent?.trim().includes('Ver detalle'),
    );
    actionItem?.click();

    expect(emittedDomain).toBe('tutor');
  });
  it('updates the row action label when the language changes without recreating the table', async () => {
    fixture.componentRef.setInput('items', SAMPLE_ITEMS);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const menuButton = host.querySelector<HTMLButtonElement>('tbody tr generic-dropdown button')!;
    const overlay = TestBed.inject(OverlayContainer).getContainerElement();
    menuButton.click();
    fixture.detectChanges();
    expect(overlay.textContent).toContain('Ver detalle');
    overlay.querySelector<HTMLElement>('[role="menuitem"]')!.click();
    fixture.detectChanges();

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();
    menuButton.click();
    fixture.detectChanges();

    expect(overlay.textContent).toContain('View detail');
    expect(overlay.textContent).not.toContain('Ver detalle');
  });
});
