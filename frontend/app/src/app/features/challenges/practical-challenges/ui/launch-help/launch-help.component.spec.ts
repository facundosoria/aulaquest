import { ComponentFixture, TestBed } from '@angular/core/testing';

import { By } from '@angular/platform-browser';

import { GenericCodeBlock } from '@2026-p4-fe/ui';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';

import { DockerRunTrouble } from '../../data-access/docker-run-help';

import { LaunchHelpComponent } from './launch-help.component';

const TROUBLES: readonly DockerRunTrouble[] = [
  { symptom: 'command not found', remedy: 'install Docker' },
  { symptom: 'daemon down', remedy: 'open Docker Desktop' },
];
const DIAGNOSTICS = 'docker version\nwsl --version';

describe('LaunchHelpComponent', () => {
  let fixture: ComponentFixture<LaunchHelpComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LaunchHelpComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LaunchHelpComponent);
    fixture.componentRef.setInput('troubles', TROUBLES);
    fixture.componentRef.setInput('diagnostics', DIAGNOSTICS);
    fixture.detectChanges();
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('lists one symptom and remedy per console error', () => {
    const symptoms = Array.from(host().querySelectorAll('.help-list dt'));
    const remedies = Array.from(host().querySelectorAll('.help-list dd'));

    expect(symptoms.map(item => item.textContent?.trim())).toEqual([
      'command not found',
      'daemon down',
    ]);
    expect(remedies.map(item => item.textContent?.trim())).toEqual([
      'install Docker',
      'open Docker Desktop',
    ]);
  });

  it('folds the three help sections', () => {
    expect(host().querySelectorAll('generic-disclosure').length).toBe(3);
  });

  it('titles the help and introduces it', () => {
    const i18n = spanishI18n();

    expect(host().querySelector('section')?.getAttribute('aria-labelledby')).toBe(
      'launch-help-title',
    );
    expect(host().querySelector('#launch-help-title')?.textContent?.trim()).toBe(
      i18n.t('attemptLaunch.helpTitle'),
    );
    expect(host().textContent).toContain(i18n.t('attemptLaunch.helpLead'));
  });

  it('gives every topic its icon and its category', () => {
    const topics = Array.from(host().querySelectorAll('generic-disclosure')).map(topic =>
      topic.getAttribute('data-topic'),
    );

    expect(topics).toEqual(['terminal', 'computer', 'records']);
  });

  describe('linking an app that is already open', () => {
    function pairing(): Element | null {
      return host().querySelector('[data-testid="pair-code"]');
    }

    it('is left out unless it applies', () => {
      expect(pairing()).toBeNull();
    });

    it('asks for a code first while there is none', () => {
      fixture.componentRef.setInput('showPairing', true);
      fixture.detectChanges();

      expect(host().querySelectorAll('generic-disclosure').length).toBe(4);
      expect(pairing()?.getAttribute('data-topic')).toBe('app');
      expect(pairing()?.querySelectorAll('ol li').length).toBe(3);
      expect(pairing()?.querySelector('[data-testid="pair-code-pending"]')).not.toBeNull();
      expect(pairing()?.querySelector('generic-code-block')).toBeNull();
    });

    it('offers the live code to copy', () => {
      fixture.componentRef.setInput('showPairing', true);
      fixture.componentRef.setInput('pairingCode', '7KQ2-M9XP');
      fixture.detectChanges();

      const block = fixture.debugElement
        .queryAll(By.directive(GenericCodeBlock))
        .map(item => item.componentInstance as GenericCodeBlock)
        .find(item => item.code() === '7KQ2-M9XP');
      expect(block).toBeDefined();
      expect(pairing()?.querySelector('[data-testid="pair-code-pending"]')).toBeNull();
    });
  });

  it('keeps all four requirements readable, each with its label', () => {
    const requirements = host().querySelector('.help-requirements');
    expect(requirements?.querySelectorAll('li').length).toBe(4);
    expect(requirements?.querySelectorAll('li strong').length).toBe(4);
    expect(requirements?.textContent).toContain('Windows 10');
    expect(requirements?.textContent).toContain('Docker Desktop');
    expect(requirements?.textContent).toContain('WSLg');
    expect(requirements?.textContent).toContain('8 GB');
  });

  it('offers the diagnostics as a copyable code block', () => {
    const codeBlock = fixture.debugElement.query(By.directive(GenericCodeBlock))
      .componentInstance as GenericCodeBlock;

    expect(codeBlock.code()).toBe(DIAGNOSTICS);
  });
});
