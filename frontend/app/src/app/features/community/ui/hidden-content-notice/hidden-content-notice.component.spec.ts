import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  HiddenContentNoticeComponent,
  type HiddenContentRestoreRequest,
} from './hidden-content-notice.component';

describe('HiddenContentNoticeComponent', () => {
  let fixture: ComponentFixture<HiddenContentNoticeComponent>;
  let host: HTMLElement;
  let requested: HiddenContentRestoreRequest[];

  const show = (): void => fixture.detectChanges();

  const restoreButton = (): HTMLButtonElement => {
    const button = Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => candidate.textContent?.trim() === 'Restaurar',
    );
    if (!button) throw new Error('Restore action not rendered');
    return button;
  };

  const reasonField = (): HTMLTextAreaElement => {
    const field = host.querySelector<HTMLTextAreaElement>(
      'app-community-moderation-decision-modal generic-textarea textarea',
    );
    if (!field) throw new Error('Reason textarea not rendered');
    return field;
  };

  const typeReason = (text: string): void => {
    const field = reasonField();
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  const confirmRestore = (): void => {
    const button = Array.from(
      host.querySelectorAll<HTMLButtonElement>('app-community-moderation-decision-modal button'),
    ).find(candidate => candidate.textContent?.trim() === 'Restaurar contenido');
    if (!button) throw new Error('Confirm action not rendered');
    button.click();
    fixture.detectChanges();
  };

  beforeEach(async () => {
    // Presentational: no service is provided, so a stray request would fail to inject.
    await TestBed.configureTestingModule({
      imports: [HiddenContentNoticeComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();

    fixture = TestBed.createComponent(HiddenContentNoticeComponent);
    fixture.componentRef.setInput('targetType', 'ANSWER');
    fixture.componentRef.setInput('targetId', 'answer-4');
    requested = [];
    fixture.componentInstance.restoreRequested.subscribe(request => requested.push(request));
    show();
    host = fixture.nativeElement as HTMLElement;
  });

  it('marks the place of the content as hidden, whatever the reader may do', () => {
    expect(host.querySelector('generic-badge')?.textContent).toContain('Oculto');
  });

  it('shows the reason of the report as a badge when the host knows it', () => {
    fixture.componentRef.setInput('reason', 'OFFENSIVE');
    show();

    expect(host.textContent).toContain('Ofensivo');
  });

  it('explains the moderation reason with the text the backend left', () => {
    fixture.componentRef.setInput('reasonText', 'insultos');
    show();

    expect(host.querySelector('.hidden-reason')?.textContent).toContain(
      'Contenido oculto por moderación · razón: «insultos»',
    );
  });

  it('says who hid the content and when, in the format the admin configured', () => {
    fixture.componentRef.setInput('moderatorName', 'Marta');
    show();
    expect(host.querySelector('.hidden-byline')?.textContent).toContain('Oculto por Marta');

    fixture.componentRef.setInput('hiddenAt', '2026-10-19T14:05:00Z');
    show();
    expect(host.querySelector('.hidden-byline')?.textContent).toContain(
      'Oculto por Marta · 19/10/2026 11:05',
    );
  });

  it('offers no restore to a reader who is not a moderator, and asks for nothing', () => {
    expect(host.querySelector('section')).not.toBeNull();
    expect(
      Array.from(host.querySelectorAll('button')).some(
        candidate => candidate.textContent?.trim() === 'Restaurar',
      ),
    ).toBe(false);
    expect(requested).toEqual([]);
  });

  it('lets a moderator open the restore dialog, and only after writing a reason', () => {
    fixture.componentRef.setInput('canRestore', true);
    show();

    restoreButton().click();
    fixture.detectChanges();

    expect(fixture.componentInstance.restoreOpen()).toBe(true);
    expect(reasonField()).not.toBeNull();
    expect(requested).toEqual([]);
  });

  it('asks the host to restore the content with the reason it was given', () => {
    fixture.componentRef.setInput('canRestore', true);
    fixture.componentRef.setInput('reportId', 'report-7');
    show();

    restoreButton().click();
    fixture.detectChanges();
    typeReason('  ya no incumple  ');
    confirmRestore();

    expect(requested).toEqual([
      {
        targetType: 'ANSWER',
        targetId: 'answer-4',
        reportId: 'report-7',
        reason: 'ya no incumple',
      },
    ]);
  });

  it('shows the failure the host reports and keeps the dialog open', () => {
    fixture.componentRef.setInput('canRestore', true);
    show();
    restoreButton().click();
    fixture.detectChanges();

    fixture.componentRef.setInput('errorKey', 'community.errors.restore.conflict');
    fixture.detectChanges();

    expect(fixture.componentInstance.restoreOpen()).toBe(true);
    expect(
      host.querySelector('app-community-moderation-decision-modal generic-callout[tone="danger"]')
        ?.textContent,
    ).toContain('Otro moderador ya cambió este contenido');
  });

  it('closes the dialog when the host sets it closed after the restore', () => {
    fixture.componentRef.setInput('canRestore', true);
    show();
    restoreButton().click();
    fixture.detectChanges();

    fixture.componentRef.setInput('restoreOpen', false);
    fixture.detectChanges();

    expect(
      host.querySelector('app-community-moderation-decision-modal generic-textarea textarea'),
    ).toBeNull();
  });
});
