import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  GenericBadge,
  GenericCoinCounter,
  GenericIcon,
  GenericLevelBadge,
  GenericProgress,
  GenericXpBar,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { StudentRowView } from '../../data-access/teacher-panel.view';
import { TeacherPanelStudentDetailComponent } from './student-detail.component';

const student = (overrides: Partial<StudentRowView> = {}): StudentRowView => ({
  studentId: '3f2b1c00-7d4e-4b8a-9c1d-0e5f6a7b8c00',
  courseId: 'C-1',
  name: 'Ana Pérez',
  listName: 'Pérez, Ana',
  sortName: 'Pérez Ana',
  email: 'usuario40@example.com',
  hasAccount: true,
  legajo: '100001',
  riskWords: 'Riesgo alto',
  riskRank: 0,
  riskTone: 'danger',
  progressTone: 'danger',
  factorList: ['Más de 10 días sin actividad', 'Se quedó sin vidas'],
  evolution: {
    trend: 'WORSENED',
    words: 'Empeoró',
    symbol: '▼',
    from: 'Riesgo medio',
    to: 'Riesgo alto',
  },
  computedAt: '02/10/2026 10:00',
  lastActivity: '01/10/2026 10:00',
  attempts: 10,
  passed: 4,
  passedText: '4 aprobados',
  progressMax: 10,
  failed: 6,
  failedText: '6 fallidos',
  livesExhausted: 3,
  livesExhaustedText: '3 veces',
  level: 3,
  currentXp: 250,
  levelXp: 500,
  lives: 4,
  maxLives: 5,
  livesSource: 'COHORT',
  coins: 125,
  actions: [
    {
      id: 'act-1',
      action: 'Aprobó 4 desafíos',
      category: 'challenge',
      badgeTone: 'success',
      timestamp: '01/10/2026 10:00',
      detail: 'Suma XP y recompensas en el curso.',
    },
    {
      id: 'act-2',
      action: 'Registró 6 intentos fallidos',
      category: 'challenge',
      badgeTone: 'danger',
      timestamp: '01/10/2026 10:00',
      detail: 'Intentos pendientes de superación.',
    },
  ],
  ...overrides,
});

describe('TeacherPanelStudentDetailComponent', () => {
  let fixture: ComponentFixture<TeacherPanelStudentDetailComponent>;
  let closedTimes: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TeacherPanelStudentDetailComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(TeacherPanelStudentDetailComponent);
    closedTimes = 0;
    fixture.componentInstance.closed.subscribe(() => (closedTimes += 1));
  });

  function show(row: StudentRowView | null): void {
    fixture.componentRef.setInput('row', row);
    fixture.detectChanges();
  }

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  const dialog = (): HTMLElement | null => element().querySelector('[role="dialog"]');
  const text = (): string => dialog()?.textContent ?? '';

  it('should stay closed while there is no student', () => {
    show(null);

    expect(dialog()).toBeNull();
  });

  it('should open as a named dialog with the name and the email of the student', () => {
    show(student());

    expect(dialog()?.getAttribute('aria-label')).toBe('Ana Pérez');
    expect(dialog()?.getAttribute('aria-modal')).toBe('true');
    expect(text()).toContain('usuario40@example.com');
  });

  describe('profile photo', () => {
    /** Image loader the test controls: an url containing "expired" fails, any other one loads. */
    class FakeImage {
      onload: (() => void) | null = null;
      onerror: (() => void) | null = null;
      set src(url: string) {
        queueMicrotask(() => (url.includes('expired') ? this.onerror?.() : this.onload?.()));
      }
    }
    const photo = (): string | null | undefined =>
      element().querySelector<HTMLImageElement>('generic-avatar img')?.getAttribute('src');
    const hasInitials = (): boolean =>
      element().querySelector('generic-avatar .tpi-initials') !== null;
    const settle = async (): Promise<void> => {
      await Promise.resolve();
      await fixture.whenStable();
      fixture.detectChanges();
    };

    beforeEach(() => {
      vi.stubGlobal('Image', FakeImage);
    });

    afterEach(() => {
      vi.unstubAllGlobals();
    });

    it('should show the initials while the photo is still loading', () => {
      show(student({ avatarUrl: 'https://storage/ana.png' }));

      expect(photo()).toBeUndefined();
      expect(hasInitials()).toBe(true);
    });

    it('should draw the photo once it is known to load', async () => {
      show(student({ avatarUrl: 'https://storage/ana.png' }));

      await settle();

      expect(photo()).toBe('https://storage/ana.png');
    });

    it('should keep the initials, never a broken image, when the photo fails to load', async () => {
      show(student({ avatarUrl: 'https://storage/expired.png' }));

      await settle();

      expect(photo()).toBeUndefined();
      expect(hasInitials()).toBe(true);
    });

    it('should show the initials for a student without a photo', async () => {
      show(student());

      await settle();

      expect(photo()).toBeUndefined();
      expect(hasInitials()).toBe(true);
    });
  });

  it('should show the legajo and the last activity', () => {
    show(student());

    expect(text()).toContain('100001');
    expect(text()).toContain('01/10/2026 10:00');
  });

  it('should not show the internal id of a student whose account is known', () => {
    show(student());

    expect(text()).not.toContain('3f2b1c00-7d4e-4b8a-9c1d-0e5f6a7b8c00');
    expect(text()).not.toContain('Identificador');
  });

  it('should say the account is not in the directory without ever showing the id', () => {
    show(student({ hasAccount: false, name: 'Alumno sin datos de cuenta', email: '' }));

    expect(text()).toContain('No se encontró la cuenta de este alumno');
    expect(text()).not.toContain('3f2b1c00');
    expect(text()).not.toContain('Identificador');
    expect(dialog()?.outerHTML).not.toContain('3f2b1c00');
  });

  it('should use the widest drawer of the kit so the data does not need scrolling', () => {
    show(student());

    expect(dialog()?.className).toContain('size-lg');
  });

  it('should lay the blocks out in two columns, with the risk block across both', () => {
    show(student());

    expect(dialog()?.querySelector('.detail')).not.toBeNull();
    expect(dialog()?.querySelector('section.wide')?.textContent).toContain('Riesgo y evolución');
  });

  it('should show how many challenges were passed and failed, and the attempts', () => {
    show(student());

    expect(text()).toContain('4 aprobados');
    expect(text()).toContain('6 fallidos');
    expect(text()).toContain('10 intentos en total');
    const bar = dialog()?.querySelector('[role="progressbar"]');
    expect(bar?.getAttribute('aria-valuenow')).toBe('4');
    expect(bar?.getAttribute('aria-valuemax')).toBe('10');
  });

  it('should say how often the lives of the student ran out', () => {
    show(student());

    expect(text()).toContain('Se quedó sin vidas 3 veces.');
  });

  it('should not show lives, XP or level, which the backend does not send', () => {
    show(student());

    expect(dialog()?.querySelector('[role="meter"]')).toBeNull();
    expect(text()).not.toContain('Experiencia');
    expect(text()).not.toContain('Todavía no disponible');
  });

  it('should show the evolution from where to where, and when it was computed', () => {
    show(student());

    expect(text()).toContain('Empeoró');
    expect(text()).toContain('Riesgo medio');
    expect(text()).toContain('Riesgo alto');
    expect(text()).toContain('Calculado el 02/10/2026 10:00');
    expect(dialog()?.querySelector('.trend')?.getAttribute('data-trend')).toBe('WORSENED');
  });

  it('should say it is the first measurement when there is no earlier one', () => {
    show(
      student({
        evolution: {
          trend: 'UNKNOWN',
          words: 'Primera medición',
          symbol: '•',
          from: null,
          to: 'Riesgo bajo',
        },
      }),
    );

    expect(text()).toContain('Primera medición');
    expect(text()).not.toContain('pasó a');
  });

  it('should show Sin cambios on a neutral badge without repeating risk levels when there is no change', () => {
    show(
      student({
        evolution: {
          trend: 'SAME',
          words: 'Sin cambios',
          symbol: '=',
          from: 'Riesgo bajo',
          to: 'Riesgo bajo',
        },
      }),
    );

    const trend = dialog()?.querySelector('.trend');
    expect(trend?.getAttribute('data-trend')).toBe('SAME');
    expect(trend?.querySelector('generic-badge')?.textContent?.trim()).toBe('Sin cambios');
    expect(trend?.textContent).not.toContain('pasó a');
  });

  describe('lives indicator', () => {
    const partialLives: readonly [string, Partial<StudentRowView>][] = [
      ['no balance and no maximum', { lives: null, maxLives: null }],
      ['a balance but no maximum', { lives: 2, maxLives: null }],
      ['a maximum but no balance', { lives: null, maxLives: 3 }],
    ];

    for (const [label, lives] of partialLives) {
      it(`should say the balance was not reported, never that there is no policy, with ${label}`, () => {
        show(student({ ...lives, livesSource: null, livesExhausted: 0 }));

        expect(text()).toContain('Saldo de vidas no informado');
        expect(text()).not.toContain('política');
        expect(dialog()?.querySelector('.lives-unavailable')).not.toBeNull();
        expect(dialog()?.querySelector('.lives-loss-indicator')).toBeNull();
      });

      it(`should keep the times the lives ran out as a danger badge with ${label}`, () => {
        show(
          student({
            ...lives,
            livesSource: null,
            livesExhausted: 2,
            livesExhaustedText: '2 veces',
          }),
        );

        const badge = dialog()?.querySelector('.lives-loss-indicator generic-badge');
        expect(badge?.textContent).toContain('Se quedó sin vidas 2 veces.');
        expect(text()).not.toContain('Saldo de vidas no informado');
      });
    }

    it('should draw a badge with the heart when the balance and the maximum are known', () => {
      show(student({ lives: 3, maxLives: 3, livesExhausted: 0, livesExhaustedText: '0 veces' }));

      expect(dialog()?.querySelector('.lives-loss-indicator generic-badge')).not.toBeNull();
      expect(dialog()?.querySelector('.lives-unavailable')).toBeNull();
    });
  });

  it('should list the reasons of the status one by one', () => {
    show(student());

    const reasons = Array.from(dialog()?.querySelectorAll('.factors li') ?? []).map(item =>
      item.textContent?.trim(),
    );
    expect(reasons).toEqual(['Más de 10 días sin actividad', 'Se quedó sin vidas']);
  });

  it('should say there are no reasons when the student has none', () => {
    show(student({ factorList: [] }));

    expect(text()).toContain('Sin motivos registrados.');
    expect(dialog()?.querySelector('.factors')).toBeNull();
  });

  it('should tell the parent when the user closes it', () => {
    show(student());

    dialog()?.querySelector<HTMLButtonElement>('.tpi-drawer-head button')?.click();

    expect(closedTimes).toBe(1);
  });

  it('should disappear when the student is taken away', () => {
    show(student());

    show(null);

    expect(dialog()).toBeNull();
  });

  // --- Semaphore, accessibility and edge cases the specs above do not reach ---

  /** Text of a node as a screen reader says it: without what is hidden from it. */
  function spokenText(node: Element | null | undefined): string {
    const copy = node?.cloneNode(true) as HTMLElement | undefined;
    copy?.querySelectorAll('[aria-hidden="true"]').forEach(hidden => hidden.remove());
    return (copy?.textContent ?? '').replace(/\s+/g, ' ').trim();
  }

  /** Badge of the risk block: the only one of the dialog whose tone depends on the student. */
  const riskBadge = (): HTMLElement | undefined =>
    fixture.debugElement.query(By.css('section.wide generic-badge'))?.nativeElement as
      HTMLElement | undefined;

  const riskBadgeTone = (): string =>
    (
      fixture.debugElement.query(By.css('section.wide generic-badge'))
        .componentInstance as GenericBadge
    ).tone();

  const progressTone = (): string =>
    (
      fixture.debugElement.query(By.directive(GenericProgress)).componentInstance as GenericProgress
    ).tone();

  const progressBar = (): HTMLElement | null | undefined =>
    dialog()?.querySelector<HTMLElement>('[role="progressbar"]');

  const riskCases: readonly (readonly [
    string,
    StudentRowView['riskTone'],
    StudentRowView['progressTone'],
  ])[] = [
    ['Riesgo alto', 'danger', 'danger'],
    ['Sin calcular', 'neutral', 'primary'],
  ];

  for (const [words, tone, barTone] of riskCases) {
    it(`should show "${words}" in words on a ${tone} badge, with a ${barTone} bar`, () => {
      show(student({ riskWords: words, riskTone: tone, progressTone: barTone }));

      expect(riskBadge()?.textContent?.trim()).toBe(words);
      expect(riskBadgeTone()).toBe(tone);
      expect(progressTone()).toBe(barTone);
    });
  }

  // Known gap (HU12, follow-up task pending): a null `riskComputedAt` reuses the "Sin actividad" label, so the
  // risk block reads "Calculado el Sin actividad". Left pending instead of pinning that text.
  it.todo(
    'should not say "Calculado el Sin actividad" for a student whose risk is not computed (HU12, follow-up task pending)',
  );

  it('should name the progress bar with how many challenges were passed', () => {
    show(student());

    expect(progressBar()?.getAttribute('aria-label')).toBe('4 de 10 intentos aprobados');
  });

  it('should show an empty bar, not a broken one, for a student without attempts', () => {
    show(
      student({
        attempts: 0,
        passed: 0,
        failed: 0,
        progressMax: 1,
        passedText: '0 aprobados',
        failedText: '0 fallidos',
        livesExhaustedText: '0 veces',
      }),
    );

    expect(progressBar()?.getAttribute('aria-valuenow')).toBe('0');
    expect(progressBar()?.getAttribute('aria-valuemax')).toBe('1');
    expect(progressBar()?.getAttribute('aria-label')).toBe('0 de 0 intentos aprobados');
    expect(text()).toContain('0 intentos en total');
    expect(text()).toContain('Se quedó sin vidas 0 veces.');
  });

  it('should name each block after its own heading', () => {
    fixture.componentRef.setInput('canNotify', true);
    show(student());

    const sections = Array.from(dialog()?.querySelectorAll('section[aria-labelledby]') ?? []);
    const names = sections.map(section =>
      section.querySelector(`h3#${section.getAttribute('aria-labelledby')}`)?.textContent?.trim(),
    );
    expect(names).toEqual([
      'Alumno',
      'Desafíos',
      'Riesgo y evolución',
      'Gamificación',
      'Resumen de actividad',
      'Recordatorio pedagógico',
    ]);
  });

  it('should give the close button a name that says what it closes', () => {
    show(student());

    expect(dialog()?.querySelector('.tpi-drawer-head button')?.getAttribute('aria-label')).toBe(
      'Cerrar el detalle del alumno',
    );
  });

  it('should read the evolution to a screen reader in words, without the symbols', () => {
    show(student());

    const trend = dialog()?.querySelector('.trend');
    expect(spokenText(trend)).toBe('Empeoró (Riesgo medio pasó a Riesgo alto)');
    const hidden = Array.from(trend?.querySelectorAll('span[aria-hidden="true"]') ?? []).map(node =>
      node.textContent?.trim(),
    );
    expect(hidden).toEqual(['▼']);
    expect(trend?.querySelector('generic-icon')).not.toBeNull();
  });

  it('should read the passed and failed chips in words, without the check and the cross', () => {
    show(student());

    const chips = Array.from(dialog()?.querySelectorAll('.chips generic-badge') ?? []);
    expect(chips.map(chip => spokenText(chip))).toEqual(['4 aprobados', '6 fallidos']);
    expect(chips.map(chip => chip.querySelector('generic-icon') !== null)).toEqual([true, true]);
  });

  it('should show a risk that improved from where to where', () => {
    show(
      student({
        evolution: {
          trend: 'IMPROVED',
          words: 'Mejoró',
          symbol: '▲',
          from: 'Riesgo alto',
          to: 'Riesgo medio',
        },
      }),
    );

    const trend = dialog()?.querySelector('.trend');
    expect(trend?.getAttribute('data-trend')).toBe('IMPROVED');
    expect(spokenText(trend)).toBe('Mejoró (Riesgo alto pasó a Riesgo medio)');
  });

  it('should show only the words of a first measurement, with no risk to compare with', () => {
    show(
      student({
        evolution: {
          trend: 'UNKNOWN',
          words: 'Primera medición',
          symbol: '•',
          from: null,
          to: 'Riesgo bajo',
        },
      }),
    );

    const trend = dialog()?.querySelector('.trend');
    expect(trend?.getAttribute('data-trend')).toBe('UNKNOWN');
    expect(spokenText(trend)).toBe('Primera medición');
  });

  it('should show another student when the row changes with the dialog open', () => {
    show(student());

    show(
      student({
        name: 'Bruno Díaz',
        email: 'usuario48@example.com',
        legajo: '100002',
        riskWords: 'Riesgo bajo',
        riskRank: 2,
        riskTone: 'success',
        factorList: ['Aprobación del 70 % o más'],
      }),
    );

    expect(dialog()?.getAttribute('aria-label')).toBe('Bruno Díaz');
    expect(text()).toContain('usuario48@example.com');
    expect(text()).toContain('100002');
    expect(text()).not.toContain('Ana Pérez');
    expect(riskBadge()?.textContent?.trim()).toBe('Riesgo bajo');
    const reasons = Array.from(dialog()?.querySelectorAll('.factors li') ?? []).map(item =>
      item.textContent?.trim(),
    );
    expect(reasons).toEqual(['Aprobación del 70 % o más']);
  });

  it('should say when a student never had activity', () => {
    show(student({ lastActivity: 'Sin actividad' }));

    const activity = Array.from(dialog()?.querySelectorAll('dl > div') ?? []).map(
      item =>
        `${item.querySelector('dt')?.textContent?.trim()}: ${item.querySelector('dd')?.textContent?.trim()}`,
    );
    expect(activity).toEqual(['Legajo: 100001', 'Última actividad: Sin actividad']);
  });

  it('should render gamification section with level badge, coin counter, hearts and xp bar', () => {
    // GIVEN
    show(
      student({
        level: 5,
        currentXp: 300,
        levelXp: 500,
        lives: 3,
        maxLives: 5,
        coins: 200,
      }),
    );

    // WHEN
    const levelBadge = fixture.debugElement.query(By.directive(GenericLevelBadge));
    const coinCounter = fixture.debugElement.query(By.directive(GenericCoinCounter));
    const xpBar = fixture.debugElement.query(By.directive(GenericXpBar));
    // Only the hearts row: the lives badge above it carries its own heart icon.
    const icons = fixture.debugElement
      .query(By.css('app-teacher-panel-lives-hearts'))
      .queryAll(By.directive(GenericIcon));

    // THEN
    expect(levelBadge).toBeTruthy();
    expect((levelBadge.componentInstance as GenericLevelBadge).level()).toBe(5);

    expect(coinCounter).toBeTruthy();
    expect((coinCounter.componentInstance as GenericCoinCounter).count()).toBe(200);

    expect(xpBar).toBeTruthy();
    const xpInstance = xpBar.componentInstance as GenericXpBar;
    expect(xpInstance.currentXp()).toBe(300);
    expect(xpInstance.levelXp()).toBe(500);

    const heartIcons = icons.filter(
      icon =>
        (icon.componentInstance as GenericIcon).name() === 'heart' ||
        (icon.componentInstance as GenericIcon).name() === 'heart-empty',
    );
    expect(heartIcons.length).toBe(5);
    const filledHearts = heartIcons.filter(
      icon => (icon.componentInstance as GenericIcon).name() === 'heart',
    );
    expect(filledHearts.length).toBe(3);

    // The lives badge above the row keeps its own heart, asserted apart from the hearts row.
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.lives-loss-indicator generic-icon'),
    ).not.toBeNull();
  });

  it('inlineNotice_whenOpenClicked_showsTextareaAndControls', () => {
    // GIVEN
    fixture.componentRef.setInput('canNotify', true);
    show(student());
    expect(fixture.debugElement.query(By.css('.notice-inline-form'))).toBeNull();

    // WHEN
    fixture.componentInstance.toggleNoticeForm();
    fixture.detectChanges();

    // THEN
    const form = fixture.debugElement.query(By.css('.notice-inline-form'));
    expect(form).not.toBeNull();
    expect(fixture.componentInstance.showNoticeForm()).toBe(true);
    expect(fixture.componentInstance.remainingChars()).toBe(450);
  });

  it('inlineNotice_whenTheAccountCannotNotify_isNotOffered', () => {
    // GIVEN: the page says the account has no `backoffice.alerts.write`
    fixture.componentRef.setInput('canNotify', false);
    show(student());

    // THEN
    expect(fixture.debugElement.query(By.css('.notice-section'))).toBeNull();
  });

  it('inlineNotice_withoutThePageSayingSo_isNotOffered', () => {
    // GIVEN: the section stays closed unless the page grants it, the safe side of the default
    show(student());

    // THEN
    expect(fixture.debugElement.query(By.css('.notice-section'))).toBeNull();
  });

  it('inlineNotice_whenTheReasonPassesWhatTheBackendAccepts_cannotBeSent', () => {
    // GIVEN: 451 characters, one over the 450 of a manual alert message
    fixture.componentRef.setInput('canNotify', true);
    show(student());
    fixture.componentInstance.toggleNoticeForm();

    // WHEN
    fixture.componentInstance.onReasonInput('a'.repeat(451));

    // THEN
    expect(fixture.componentInstance.canSendNotice()).toBe(false);
    fixture.componentInstance.onReasonInput('a'.repeat(450));
    expect(fixture.componentInstance.canSendNotice()).toBe(true);
  });

  it('inlineNotice_whenReasonTyped_updatesValidityAndEmitsOnSubmit', () => {
    // GIVEN
    let emittedNotice: { student: StudentRowView; reason: string } | null = null;
    fixture.componentInstance.sendNotice.subscribe(val => (emittedNotice = val));
    fixture.componentRef.setInput('canNotify', true);
    const currentStudent = student();
    show(currentStudent);
    fixture.componentInstance.toggleNoticeForm();
    fixture.detectChanges();

    // WHEN - initially empty, cannot submit
    expect(fixture.componentInstance.canSendNotice()).toBe(false);
    fixture.componentInstance.onReasonInput('   Por favor entrega el TP 1   ');

    // THEN
    expect(fixture.componentInstance.canSendNotice()).toBe(true);
    expect(fixture.componentInstance.noticeReasonTrimmed()).toBe('Por favor entrega el TP 1');

    // WHEN - submit
    fixture.componentInstance.submitNotice();

    // THEN
    expect(emittedNotice).toEqual({
      student: currentStudent,
      reason: 'Por favor entrega el TP 1',
    });
    // Draft stays open until confirmed success
    expect(fixture.componentInstance.showNoticeForm()).toBe(true);
    expect(fixture.componentInstance.noticeReason()).toBe('   Por favor entrega el TP 1   ');

    // WHEN - confirmed success
    fixture.componentRef.setInput('noticeSent', Date.now());
    fixture.detectChanges();

    // THEN - form resets cleanly
    expect(fixture.componentInstance.showNoticeForm()).toBe(false);
    expect(fixture.componentInstance.noticeReason()).toBe('');
  });

  it('gamification_whenAllFieldsNull_doesNotRenderGamificationSection', () => {
    // GIVEN
    show(
      student({
        level: null,
        currentXp: null,
        levelXp: null,
        lives: null,
        maxLives: null,
        livesSource: null,
        coins: null,
      }),
    );

    // THEN
    expect(dialog()?.querySelector('#detail-gamification')).toBeNull();
  });

  it('gamification_whenLivesProvidedWithoutMaxLives_doesNotRenderLivesBadge', () => {
    // GIVEN: lives is present, but maxLives is null (not provided by backend)
    show(
      student({
        level: 2,
        currentXp: null,
        levelXp: null,
        lives: 3,
        maxLives: null,
        livesSource: null,
        coins: null,
      }),
    );

    // THEN: level badge renders, but lives badge does not assume a default of 5
    expect(dialog()?.querySelector('#detail-gamification')).not.toBeNull();
    expect(dialog()?.querySelector('.lives-badge-container')).toBeNull();
  });

  it('gamification_whenNonDefaultMaxLivesProvided_rendersExactPoolFromBackend', () => {
    // GIVEN: PAR-12 configured with maxLives = 3
    show(student({ lives: 2, maxLives: 3 }));

    // THEN
    const badge = dialog()?.querySelector('.lives-badge-container');
    expect(badge).not.toBeNull();
    expect(badge?.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe('2 de 3 vidas');
    expect(badge?.querySelector('.value')?.textContent?.trim()).toBe('2/3 vidas');
    expect(badge?.querySelectorAll('generic-icon').length).toBe(3);
  });

  it('lives_whenCohortHasNoOwnConfig_saysTheHeartsFollowTheGlobalSetting', () => {
    // GIVEN
    show(student({ lives: 2, maxLives: 3, livesSource: 'GLOBAL' }));

    // THEN
    expect(dialog()?.querySelector('.lives-source')?.textContent?.trim()).toBe(
      'Las vidas siguen la configuración general de la plataforma: este curso no tiene una propia.',
    );
  });

  it('lives_whenOnlyTheFactoryDefaultApplies_saysSo', () => {
    // GIVEN
    show(student({ lives: 2, maxLives: 3, livesSource: 'FACTORY_DEFAULT' }));

    // THEN
    expect(dialog()?.querySelector('.lives-source')?.textContent).toContain(
      'valor predeterminado del sistema',
    );
  });

  it('lives_whenTheCohortHasItsOwnConfig_addsNoNote', () => {
    // GIVEN
    show(student({ lives: 2, maxLives: 3, livesSource: 'COHORT' }));

    // THEN
    expect(dialog()?.querySelector('.lives-source')).toBeNull();
  });

  it('lives_withoutABalance_keepsTheTimesTheyRanOutAndDrawsNoHearts', () => {
    // GIVEN: T08 sent no balance for the student, even though the cohort says it is GLOBAL
    show(student({ lives: null, maxLives: 5, livesSource: 'GLOBAL' }));

    // THEN
    expect(dialog()?.querySelector('app-teacher-panel-lives-hearts')).toBeNull();
    expect(dialog()?.querySelector('.lives-source')).toBeNull();
    expect(text()).toContain('Se quedó sin vidas 3 veces.');
  });

  it('inlineNotice_whenCancelClicked_resetsFormAndHides', () => {
    // GIVEN
    fixture.componentRef.setInput('canNotify', true);
    show(student());
    fixture.componentInstance.toggleNoticeForm();
    fixture.componentInstance.onReasonInput('Mensaje descartado');

    // WHEN
    fixture.componentInstance.cancelNotice();
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.showNoticeForm()).toBe(false);
    expect(fixture.componentInstance.noticeReason()).toBe('');
    expect(fixture.debugElement.query(By.css('.notice-inline-form'))).toBeNull();
  });

  it('actionHistory_whenStudentHasActions_rendersTimelineItems', () => {
    // GIVEN
    show(student());

    // THEN
    const actionItems = dialog()?.querySelectorAll('.action-item');
    expect(actionItems?.length).toBe(2);
    expect(text()).toContain('Aprobó 4 desafíos');
    expect(text()).toContain('Suma XP y recompensas en el curso.');
    expect(text()).toContain('Registró 6 intentos fallidos');
  });

  it('actionHistory_whenStudentHasNoActions_rendersEmptyMessage', () => {
    // GIVEN
    show(student({ actions: [] }));

    // THEN
    expect(dialog()?.querySelectorAll('.action-item').length).toBe(0);
    expect(text()).toContain('Sin acciones recientes registradas.');
  });

  describe('full progress of the student', () => {
    const openButton = (): HTMLElement | null =>
      element().querySelector<HTMLElement>('.progress-link button');

    it('does not offer it until the page says it can be opened', () => {
      show(student());

      expect(openButton()).toBeNull();
    });

    it('offers it, in words, when the page can open it', () => {
      fixture.componentRef.setInput('canOpenProgress', true);
      show(student());

      expect(openButton()?.textContent?.trim()).toBe('Ver el progreso completo');
    });

    it('asks the page to open it when it is picked', () => {
      let requested = 0;
      fixture.componentInstance.openProgress.subscribe(() => (requested += 1));
      fixture.componentRef.setInput('canOpenProgress', true);
      show(student());

      openButton()?.click();

      expect(requested).toBe(1);
    });
  });
});
