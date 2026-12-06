import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { ChallengeProvisioningStatus } from '../../data-access/challenge-authoring.models';
import { ProvisioningBannersComponent } from './provisioning-banners.component';

describe('ProvisioningBannersComponent', () => {
  let fixture: ComponentFixture<ProvisioningBannersComponent>;
  let component: ProvisioningBannersComponent;
  let host: HTMLElement;
  let i18n: I18nPort;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ProvisioningBannersComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ProvisioningBannersComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    i18n = TestBed.inject(I18nPort);
  });

  const render = (status: ChallengeProvisioningStatus): void => {
    fixture.componentRef.setInput('status', status);
    fixture.detectChanges();
  };

  const text = (): string => host.textContent ?? '';
  const buttons = (): HTMLButtonElement[] =>
    Array.from(host.querySelectorAll<HTMLButtonElement>('generic-button button'));

  it('announces that the repository is being created', () => {
    render('PROVISIONING');

    const callout = host.querySelector('#provisioning-banner');
    expect(callout?.textContent).toContain(i18n.t('challengeProvisioning.creatingTitle'));
    expect(callout?.textContent).toContain(i18n.t('challengeProvisioning.creatingBody'));
    expect(host.querySelector('[role="status"]')?.getAttribute('aria-live')).toBe('polite');
  });

  it('offers a retry with the error code when the creation is retryable', () => {
    fixture.componentRef.setInput('errorCode', 'GITHUB_RATE_LIMIT');
    fixture.componentRef.setInput('retryFailed', true);
    render('FAILED');

    expect(text()).toContain(i18n.t('challengeProvisioning.failedTitle'));
    expect(text()).toContain(i18n.t('challengeProvisioning.failedBody'));
    expect(text()).toContain(
      i18n.t('challengeProvisioning.errorCode', { code: 'GITHUB_RATE_LIMIT' }),
    );
    expect(text()).toContain(i18n.t('challengeProvisioning.retryFailed'));
    expect(buttons().length).toBe(1);
  });

  it('does not offer a retry when the user cannot retry', () => {
    fixture.componentRef.setInput('retryable', false);
    render('FAILED');

    expect(text()).toContain(i18n.t('challengeProvisioning.failedBodyFinal'));
    expect(buttons().length).toBe(0);
  });

  it('explains that the challenge no longer exists when provisioning returns 404', () => {
    fixture.componentRef.setInput('retryable', false);
    fixture.componentRef.setInput('errorCode', 'not-found');
    render('FAILED');

    expect(text()).toContain(i18n.t('challengeProvisioning.notFoundTitle'));
    expect(text()).toContain(i18n.t('challengeProvisioning.notFound'));
    expect(buttons()).toHaveLength(0);
  });

  it('explains that the teacher cannot access the challenge when provisioning returns 403', () => {
    fixture.componentRef.setInput('retryable', false);
    fixture.componentRef.setInput('errorCode', 'access-denied');
    render('FAILED');

    expect(text()).toContain(i18n.t('challengeProvisioning.accessDeniedTitle'));
    expect(text()).toContain(i18n.t('challengeProvisioning.accessDenied'));
    expect(buttons()).toHaveLength(0);
  });

  it('disables and relabels the retry while the request is in flight', () => {
    fixture.componentRef.setInput('retrying', true);
    render('FAILED');

    expect(buttons()[0].disabled).toBe(true);
    expect(text()).toContain(i18n.t('challengeProvisioning.retrying'));
  });

  it('emits the retry request', () => {
    const retry = vi.fn();
    component.retry.subscribe(retry);
    render('FAILED');

    buttons()[0].click();

    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('shows the verification states and emits their retry', () => {
    fixture.componentRef.setInput('verifying', true);
    render('READY');
    expect(text()).toContain(i18n.t('challengeProvisioning.verifyingTitle'));

    fixture.componentRef.setInput('verifying', false);
    fixture.componentRef.setInput('verifyFailed', true);
    fixture.detectChanges();
    expect(text()).toContain(i18n.t('challengeProvisioning.verifyFailedTitle'));
    expect(text()).toContain(i18n.t('challengeProvisioning.verifyFailedBody'));

    const verifyRetry = vi.fn();
    component.verifyRetry.subscribe(verifyRetry);
    buttons()[0].click();
    expect(verifyRetry).toHaveBeenCalledTimes(1);
  });

  it('lists the conflicting paths and emits the resolution choice', () => {
    const keepMine = vi.fn();
    const useRepository = vi.fn();
    component.keepMine.subscribe(keepMine);
    component.useRepository.subscribe(useRepository);

    fixture.componentRef.setInput('conflictPaths', ['Main.java', 'Util.java']);
    render('READY');

    expect(text()).toContain(i18n.t('challengeProvisioning.conflictTitle'));
    expect(text()).toContain('Main.java');
    expect(text()).toContain('Util.java');

    buttons()[0].click();
    buttons()[1].click();

    expect(keepMine).toHaveBeenCalledTimes(1);
    expect(useRepository).toHaveBeenCalledTimes(1);
  });

  it('moves focus to the retry only when the creation fails after editing', async () => {
    render('PROVISIONING');
    expect(host.contains(document.activeElement)).toBe(false);

    fixture.componentRef.setInput('status', 'FAILED');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(buttons()[0]);
  });

  it('returns focus to the banners when a retry starts, and to the retry if it fails', async () => {
    render('FAILED');
    buttons()[0].click();
    fixture.componentRef.setInput('retrying', true);
    fixture.componentRef.setInput('status', 'PROVISIONING');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(host.querySelector('[role="status"]'));

    fixture.componentRef.setInput('retrying', false);
    fixture.componentRef.setInput('status', 'FAILED');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(buttons()[0]);
  });

  it('does not take focus when it opens already failed or ready', async () => {
    render('FAILED');
    await fixture.whenStable();
    expect(host.contains(document.activeElement)).toBe(false);

    fixture.componentRef.setInput('status', 'READY');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(host.contains(document.activeElement)).toBe(false);
  });
});
