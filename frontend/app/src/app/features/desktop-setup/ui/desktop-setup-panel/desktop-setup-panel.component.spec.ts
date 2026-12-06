import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  PracticalEnvironment,
  PracticalEnvironmentService,
} from '../../../challenges/practical-challenges/data-access/practical-environment.service';
import { DesktopSetupPanelComponent } from './desktop-setup-panel.component';

describe('DesktopSetupPanelComponent', () => {
  const environment: PracticalEnvironment = {
    imageRef: null,
    requirements: {
      minimum: { ramGb: 8, diskGb: 4, cpuCores: 2 },
      recommended: { ramGb: 16, diskGb: 15, cpuCores: 4 },
      dockerVersion: '24.0',
      windowsBuild: 19044,
    },
    installCommands: { windows: 'install', linux: 'install' },
    openCommands: { windows: 'open-windows', linux: 'open-linux' },
  };
  let fixture: ComponentFixture<DesktopSetupPanelComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [DesktopSetupPanelComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: PracticalEnvironmentService,
          useValue: {
            environment: {
              value: signal(environment),
              hasValue: (): boolean => true,
              error: signal(undefined),
            },
            reload: vi.fn(),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(DesktopSetupPanelComponent);
  });

  it('wraps each block in a card by default', () => {
    fixture.detectChanges();

    expect(host().classList.contains('compact')).toBe(false);
    expect(host().querySelectorAll('generic-card').length).toBe(3);
  });

  it('keeps its titles at level 2 on its own page and one level under a step that has its own', () => {
    fixture.detectChanges();
    const levels = (): (string | null)[] =>
      Array.from(host().querySelectorAll('h2')).map(title => title.getAttribute('aria-level'));
    expect(levels()).toEqual(['2', '2', '2']);

    fixture.componentRef.setInput('framed', false);
    fixture.detectChanges();
    expect(levels().every(level => level === '3')).toBe(true);
  });

  it('lets the explanation and the requirements share a row, with the command across', () => {
    fixture.detectChanges();

    const cards = Array.from(host().querySelectorAll('generic-card'));
    expect(cards.map(card => card.className)).toEqual(['what-card', 'req-card', 'wide']);
    expect(host().querySelector('.what-card + .req-card')).not.toBeNull();
  });

  it('draws the blocks bare and compact inside another card, without the explanation', () => {
    fixture.componentRef.setInput('framed', false);
    fixture.componentRef.setInput('showWhat', false);
    fixture.detectChanges();

    expect(host().classList.contains('compact')).toBe(true);
    expect(host().querySelectorAll('generic-card').length).toBe(0);
    expect(host().querySelector('[data-testid="desktop-setup-size"]')).toBeNull();
    expect(host().querySelector('[data-testid="desktop-setup-command"]')).not.toBeNull();
  });
});
