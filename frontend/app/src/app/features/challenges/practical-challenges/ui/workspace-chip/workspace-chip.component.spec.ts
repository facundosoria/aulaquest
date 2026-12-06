import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { WorkspaceStatus } from '../../data-access/assessment-pairing.models';
import { WorkspaceChipComponent } from './workspace-chip.component';

describe('WorkspaceChipComponent', () => {
  let fixture: ComponentFixture<WorkspaceChipComponent>;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WorkspaceChipComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(WorkspaceChipComponent);
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
  });

  const render = (status: WorkspaceStatus): void => {
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
  };

  it('announces the repository state with a polite live region', () => {
    render('PROVISIONING');

    expect(host.querySelector('[data-status="PROVISIONING"]')).not.toBeNull();
    expect(host.querySelector('[aria-live="polite"]')).not.toBeNull();
    expect(host.textContent).toContain(i18n.t('workspaceStatus.chip.PROVISIONING'));
  });

  it('uses the success tone and text when the repository is ready', () => {
    render('READY');

    expect(host.querySelector('[data-status="READY"]')).not.toBeNull();
    expect(host.textContent).toContain(i18n.t('workspaceStatus.chip.READY'));
    expect(host.querySelector('.tpi-badge-success')).not.toBeNull();
  });

  it('uses the danger tone and text when the repository failed', () => {
    render('FAILED');

    expect(host.querySelector('[data-status="FAILED"]')).not.toBeNull();
    expect(host.textContent).toContain(i18n.t('workspaceStatus.chip.FAILED'));
    expect(host.querySelector('.tpi-badge-danger')).not.toBeNull();
  });
});
