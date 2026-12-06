import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { LaunchPreparingComponent } from './launch-preparing.component';

describe('LaunchPreparingComponent', () => {
  let fixture: ComponentFixture<LaunchPreparingComponent>;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [LaunchPreparingComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(LaunchPreparingComponent);
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
    fixture.detectChanges();
  });

  it('announces the preparing moment as a busy status region', () => {
    const status = host.querySelector('[data-testid="preparing-status"]');

    expect(host.querySelector('.preparing')?.getAttribute('aria-busy')).toBe('true');
    expect(status?.getAttribute('role')).toBe('status');
    expect(status?.textContent).toContain(i18n.t('attemptPreparing.statusTitle'));
    expect(status?.textContent).toContain(i18n.t('attemptPreparing.statusBody'));
  });

  it('holds the command place with a skeleton while it is created', () => {
    const command = host.querySelector('[data-testid="preparing-command"]');

    expect(command).not.toBeNull();
    expect(command?.querySelector('generic-skeleton')).not.toBeNull();
    expect(command?.textContent).toContain(i18n.t('attemptPreparing.commandLoading'));
  });
});
