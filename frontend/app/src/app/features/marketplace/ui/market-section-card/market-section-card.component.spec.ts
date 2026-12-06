import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ButtonVariant, GenericIconName } from '@2026-p4-fe/ui';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketFeaturedItem, MarketSectionCardComponent } from './market-section-card.component';

describe('MarketSectionCardComponent', () => {
  async function createComponent(
    inputs: Partial<{
      heading: string;
      description: string;
      icon: GenericIconName;
      link: readonly (string | number)[] | null;
      linkLabel: string;
      buttonVariant: ButtonVariant;
      featured: MarketFeaturedItem | null;
      loading: boolean;
      error: boolean;
    }> = {},
  ): Promise<ComponentFixture<MarketSectionCardComponent>> {
    await TestBed.configureTestingModule({
      imports: [MarketSectionCardComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    const fixture = TestBed.createComponent(MarketSectionCardComponent);
    fixture.componentRef.setInput('heading', inputs.heading ?? 'Subasta por cerrar');
    fixture.componentRef.setInput('description', inputs.description ?? 'Descripción de prueba');
    fixture.componentRef.setInput('icon', inputs.icon ?? 'clock');
    if (inputs.link !== undefined) {
      fixture.componentRef.setInput('link', inputs.link);
    }
    if (inputs.linkLabel !== undefined) {
      fixture.componentRef.setInput('linkLabel', inputs.linkLabel);
    }
    if (inputs.buttonVariant !== undefined) {
      fixture.componentRef.setInput('buttonVariant', inputs.buttonVariant);
    }
    if (inputs.featured !== undefined) {
      fixture.componentRef.setInput('featured', inputs.featured);
    }
    if (inputs.loading !== undefined) {
      fixture.componentRef.setInput('loading', inputs.loading);
    }
    if (inputs.error !== undefined) {
      fixture.componentRef.setInput('error', inputs.error);
    }
    fixture.detectChanges();
    return fixture;
  }

  it('renders heading, description and badge when there is no link', async () => {
    const fixture = await createComponent({ link: null });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('h2')?.textContent?.trim()).toBe('Subasta por cerrar');
    expect(el.querySelector('p')?.textContent?.trim()).toBe('Descripción de prueba');
    expect(el.querySelector('generic-badge')?.textContent?.trim()).toBe('Próximamente');
    expect(el.querySelector('a')).toBeNull();
  });

  it('renders an action button as an accessible anchor when link is supplied', async () => {
    const fixture = await createComponent({
      link: ['/courses', '123', 'market', 'goals'],
      linkLabel: 'Ver metas',
    });
    const el = fixture.nativeElement as HTMLElement;
    const link = el.querySelector<HTMLAnchorElement>('a[genericButton]');

    expect(link).not.toBeNull();
    expect(link?.getAttribute('href')).toBe('/courses/123/market/goals');
    expect(link?.textContent?.trim()).toBe('Ver metas');
    expect(link?.classList.contains('tpi-btn-secondary')).toBe(true);
    expect(el.querySelector('generic-badge')).toBeNull();
  });

  it('honors a custom buttonVariant input', async () => {
    const fixture = await createComponent({
      link: ['/courses', '123', 'market', 'goals'],
      linkLabel: 'Ver metas',
      buttonVariant: 'primary',
    });
    const el = fixture.nativeElement as HTMLElement;
    const link = el.querySelector<HTMLAnchorElement>('a[genericButton]');

    expect(link?.classList.contains('tpi-btn-primary')).toBe(true);
    expect(link?.classList.contains('tpi-btn-secondary')).toBe(false);
  });

  it('renders a featured item with its name and facts', async () => {
    const fixture = await createComponent({
      link: ['/courses', '123', 'market', 'goals'],
      linkLabel: 'Ver metas',
      featured: {
        name: 'Meta grupal',
        icon: { kind: 'coin', tier: 1, variant: 'default' },
        facts: [{ text: '500 monedas', coins: true }],
        progress: 50,
      },
    });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.featured-name')?.textContent?.trim()).toBe('Meta grupal');
    expect(el.querySelector('.featured-facts')?.textContent?.trim()).toContain('500 monedas');
    expect(el.querySelector('generic-progress')).not.toBeNull();
  });

  it('renders loading skeleton when loading input is true', async () => {
    const fixture = await createComponent({
      link: ['/courses', '123', 'market', 'goals'],
      loading: true,
    });
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('generic-skeleton')).not.toBeNull();
  });
});
