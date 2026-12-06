import { signal } from '@angular/core';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { type Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BadgesDataPort } from '../../data-access/badges/badges-data.port';
import type { StudentBadges } from '../../data-access/badges/badges.models';
import { StudentBadgesComponent } from './student-badges.component';

const BADGES: StudentBadges = {
  earned: [
    {
      badgeId: 'b-1',
      code: 'GENERIC_STAR',
      name: 'Sin rasguños',
      description: '',
      type: 'CROSS_CUTTING',
      criterion: 'SECTION_NO_LIVES_LOST',
      grantedIn: '2026-10-12T15:00:00Z',
    },
  ],
  pending: [
    {
      badgeId: 'b-2',
      code: 'GENERIC_STAR',
      name: 'Experto',
      description: '',
      type: 'CROSS_CUTTING',
      criterion: 'MIN_XP',
      valueCriterion: 500,
    },
  ],
};

const SEEN_KEY = 'tpi.badges.seen.course-1.student-1';

describe('StudentBadgesComponent («Mis insignias»)', () => {
  beforeEach(() => localStorage.clear());

  async function render(
    answer: () => Observable<StudentBadges> = () => of(BADGES),
    userId: string | null = 'student-1',
  ): Promise<{
    fixture: ComponentFixture<StudentBadgesComponent>;
    el: HTMLElement;
    getStudentBadges: ReturnType<typeof vi.fn>;
  }> {
    const getStudentBadges = vi.fn(answer);
    TestBed.configureTestingModule({
      providers: [
        provideSystemSettingsTesting(),
        provideSpanishI18n(),
        { provide: BadgesDataPort, useValue: { getStudentBadges } },
        { provide: AuthService, useValue: { currentUser: signal(userId ? { id: userId } : null) } },
      ],
    });
    const fixture = TestBed.createComponent(StudentBadgesComponent);
    fixture.componentRef.setInput('courseCohortId', 'course-1');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    // The celebration opens from an effect that runs after the badges arrive: one more pass shows it.
    await fixture.whenStable();
    fixture.detectChanges();
    return {
      fixture,
      el: fixture.nativeElement as HTMLElement,
      getStudentBadges,
    };
  }

  it('asks for the signed-in student’s badges of the course', async () => {
    const { getStudentBadges } = await render();
    expect(getStudentBadges).toHaveBeenCalledWith('course-1', 'student-1');
  });

  it('reloads when its page increments the refresh trigger', async () => {
    const { fixture, getStudentBadges } = await render();
    fixture.componentRef.setInput('refreshTrigger', 1);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(getStudentBadges).toHaveBeenCalledTimes(2);
  });

  it('shows the earned ones with why and when, and the pending ones with what earns them', async () => {
    const { el } = await render();
    const text = el.textContent ?? '';
    expect(text).toContain('Insignias obtenidas (1)');
    expect(text).toContain('Sin rasguños');
    expect(text).toContain('Sección completada sin perder vidas');
    // The date is not on the card: it shows in the detail, on click.
    expect(text).not.toContain('Obtenida el 12/10/2026');
    expect(text).toContain('Insignias pendientes (1)');
    expect(text).toContain('XP mínimo acumulado: 500');
  });

  it('says which node earns a pending badge of a node, whether or not it is unlocked', async () => {
    const nodeBadges: StudentBadges = {
      earned: [],
      pending: [
        {
          badgeId: 'b-3',
          code: 'GENERIC_STAR',
          name: 'Coleccionista',
          description: 'Insignia por nodo — se otorga al completar el nodo elegido.',
          type: 'PER_NODE',
          nodeId: 'n-1',
        },
      ],
    };
    const { fixture, el } = await render(() => of(nodeBadges));
    expect(el.textContent).toContain('nodo elegido');

    fixture.componentRef.setInput(
      'nodes',
      new Map([['n-1', { name: 'Variables y tipos', unit: 'Unidad 1' }]]),
    );
    fixture.detectChanges();

    expect(el.textContent).toContain('Variables y tipos');
    expect(el.textContent).toContain('Unidad 1');
    expect(el.textContent).not.toContain('nodo elegido');
  });

  it('draws the pending badges of the list as locked, like the cards, and the earned ones in color', async () => {
    const { fixture, el } = await render();
    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();

    const tables = el.querySelectorAll('generic-table');

    expect(tables).toHaveLength(2);
    expect(tables[0].querySelector('.row-name')?.classList.contains('row-locked')).toBe(false);
    expect(tables[1].querySelector('.row-name')?.classList.contains('row-locked')).toBe(true);
  });

  describe('detail of a badge', () => {
    const card = (el: HTMLElement, name: string): HTMLButtonElement | null =>
      el.querySelector<HTMLButtonElement>(`button[aria-label^="Insignia: ${name}"]`);

    it('opens the detail of an earned badge with how it was earned and when', async () => {
      const { fixture, el } = await render();

      card(el, 'Sin rasguños')!.click();
      fixture.detectChanges();

      const detail = el.querySelector('.detail')?.textContent ?? '';
      expect(detail).toContain('Obtenida');
      expect(detail).toContain('12/10/2026');
      expect(detail).toContain('Cómo se consigue');
      expect(detail).toContain('Sección completada sin perder vidas');
    });

    it('opens the detail of a pending badge saying it is locked and what earns it', async () => {
      const { fixture, el } = await render();

      card(el, 'Experto')!.click();
      fixture.detectChanges();

      const detail = el.querySelector('.detail')?.textContent ?? '';
      expect(detail).toContain('Bloqueada');
      expect(detail).toContain('XP mínimo acumulado: 500');
      expect(detail).not.toContain('Obtenida');
    });

    it('opens the detail from a click anywhere on a row of the list, not only on the name', async () => {
      const { fixture, el } = await render();
      fixture.componentRef.setInput('view', 'list');
      fixture.detectChanges();

      const cell = el.querySelector<HTMLElement>('generic-table td:last-child')!;
      cell.click();
      fixture.detectChanges();

      expect(el.querySelector('.detail')).not.toBeNull();
    });

    it('shows nothing of a detail until a card is clicked', async () => {
      const { el } = await render();

      expect(el.querySelector('.detail')).toBeNull();
    });
  });

  it('says there are none yet when nothing was earned', async () => {
    const { el } = await render(() => of({ earned: [], pending: [] }));
    expect(el.textContent).toContain('Todavía no hay insignias obtenidas en este curso');
    expect(el.textContent).not.toContain('Insignias pendientes');
  });

  it('offers to retry when the badges cannot be read', async () => {
    let fail = true;
    const { fixture, el, getStudentBadges } = await render(() =>
      fail ? throwError(() => new Error('down')) : of(BADGES),
    );
    expect(el.textContent).toContain('No se pudieron cargar las insignias');

    fail = false;
    el.querySelector<HTMLElement>('generic-empty-state button')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(getStudentBadges).toHaveBeenCalledTimes(2);
    expect(el.textContent).toContain('Sin rasguños');
  });

  it('asks for nothing without a signed-in student', async () => {
    const { getStudentBadges } = await render(() => of(BADGES), null);
    expect(getStudentBadges).not.toHaveBeenCalled();
  });

  describe('celebration of a badge just earned', () => {
    it('celebrates nothing the first time: the badges earned long ago are not all new', async () => {
      const { el } = await render();

      expect(el.textContent).not.toContain('¡Ganaste');
      expect(JSON.parse(localStorage.getItem(SEEN_KEY) ?? '[]')).toEqual(['b-1']);
    });

    it('celebrates a badge earned since the last visit, with a button to see them', async () => {
      localStorage.setItem(SEEN_KEY, JSON.stringify(['b-0']));

      const { el } = await render();

      expect(el.textContent).toContain('¡Ganaste una insignia!');
      expect(el.textContent).toContain('Ver mis insignias');
      expect(el.querySelectorAll('.simple-piece').length).toBeGreaterThan(0);
      expect(el.querySelector('.simple-confetti')?.getAttribute('aria-hidden')).toBe('true');
    });

    it('remembers it, so reloading the page does not celebrate it again', async () => {
      localStorage.setItem(SEEN_KEY, JSON.stringify(['b-0']));
      await render();
      TestBed.resetTestingModule();

      const { el } = await render();

      expect(el.textContent).not.toContain('¡Ganaste');
    });

    it('does not celebrate what was already seen', async () => {
      localStorage.setItem(SEEN_KEY, JSON.stringify(['b-1']));

      const { el } = await render();

      expect(el.textContent).not.toContain('¡Ganaste');
    });

    it('says how many when there are several', async () => {
      localStorage.setItem(SEEN_KEY, JSON.stringify(['b-0']));
      const many: StudentBadges = {
        pending: [],
        earned: [
          ...BADGES.earned,
          { ...BADGES.earned[0], badgeId: 'b-9', name: 'Otra', grantedIn: '2026-10-13T15:00:00Z' },
        ],
      };

      const { el } = await render(() => of(many));

      expect(el.textContent).toContain('¡Ganaste 2 insignias!');
    });
  });
});

// Register the locale used by the real regional formatter.
beforeEach(() => registerLocaleData(localeEsAr, 'es-AR'));
