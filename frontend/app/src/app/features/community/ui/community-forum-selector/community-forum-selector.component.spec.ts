import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { GenericIcon } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { Forum } from '../../data-access/community.models';
import { CommunityForumSelectorComponent } from './community-forum-selector.component';

describe('CommunityForumSelectorComponent', () => {
  let component: CommunityForumSelectorComponent;
  let fixture: ComponentFixture<CommunityForumSelectorComponent>;

  const mockForums: Forum[] = [
    {
      id: 'f-1',
      cohortId: 'cohort-1',
      title: 'General',
      description: 'Foro general',
      displayOrder: 1,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-2',
      cohortId: 'cohort-1',
      title: 'Dudas TP',
      description: 'Dudas sobre trabajos prácticos',
      displayOrder: 2,
      isOfficial: true,
      isArchived: false,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
    {
      id: 'f-3',
      cohortId: 'cohort-1',
      title: 'Foro viejo',
      description: null,
      displayOrder: 3,
      isOfficial: false,
      isArchived: true,
      createdByUserId: 'u-1',
      createdAt: '2026-10-19T00:00:00Z',
    },
  ];

  const dictionary: Record<string, string> = {
    'community.forums.listTitle': 'Foros',
    'community.forums.archivedBadge': 'Archivado',
    'community.forums.actions.menuLabel': 'Acciones del foro {{ title }}',
    'community.forums.actions.edit': 'Editar',
    'community.forums.actions.archive': 'Archivar',
    'community.forums.actions.restore': 'Restaurar',
    'community.forums.actions.delete': 'Eliminar',
    'community.forums.list.showMore': 'Ver {{ count }} foros más',
    'community.forums.list.showOneMore': 'Ver 1 foro más',
    'community.forums.list.showLess': 'Ver menos',
    'community.forums.reorder.start': 'Ordenar foros',
  };

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const items = (): HTMLElement[] =>
    Array.from(root().querySelectorAll<HTMLElement>('[role="list"] generic-list-item'));
  const itemButton = (index: number): HTMLButtonElement | null =>
    items()[index]?.querySelector('button') ?? null;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CommunityForumSelectorComponent],
      providers: [provideFakeI18n(dictionary)],
    }).compileComponents();

    fixture = TestBed.createComponent(CommunityForumSelectorComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('forums', mockForums);
    fixture.detectChanges();
  });

  it('is a navigation landmark named by its «Foros» heading', () => {
    const nav = root().querySelector('nav');
    const heading = root().querySelector('h2');

    expect(heading?.textContent?.trim()).toBe('Foros');
    expect(nav?.getAttribute('aria-labelledby')).toBe(heading?.id);
  });

  it('lists one item per forum in server order, with the title only', () => {
    expect(items().map(item => item.querySelector('.title')?.textContent?.trim())).toEqual([
      'General',
      'Dudas TP',
      'Foro viejo',
    ]);
    expect(root().textContent).not.toContain('c/');
    expect(root().querySelector('select')).toBeNull();
  });

  it('marks an archived forum with text, never by color alone', () => {
    expect(items()[2].textContent).toContain('Archivado');
    expect(items()[0].textContent).not.toContain('Archivado');
  });

  it('marks the selected forum with aria-current on its button and a visible style', () => {
    fixture.componentRef.setInput('selectedForumId', 'f-2');
    fixture.detectChanges();

    expect(itemButton(1)?.getAttribute('aria-current')).toBe('page');
    expect(items()[1].classList).toContain('is-selected');
    expect(itemButton(0)?.hasAttribute('aria-current')).toBe(false);
    expect(items()[0].classList).not.toContain('is-selected');
  });

  it('emits the forum id the person activates, archived ones included', () => {
    const spy = vi.fn();
    component.forumSelected.subscribe(spy);

    itemButton(2)?.click();

    expect(spy).toHaveBeenCalledWith('f-3');
  });

  it('emits an empty id when the person activates the selected forum, to unselect it', () => {
    fixture.componentRef.setInput('selectedForumId', 'f-2');
    fixture.detectChanges();
    const spy = vi.fn();
    component.forumSelected.subscribe(spy);

    itemButton(1)?.click();

    expect(spy).toHaveBeenCalledWith('');
  });

  it('falls back to the first forum when the selected id is no longer listed', () => {
    fixture.componentRef.setInput('selectedForumId', 'gone');
    fixture.detectChanges();

    expect(itemButton(0)?.getAttribute('aria-current')).toBe('page');
  });

  it('marks no forum while none is selected, which is the «All forums» view', () => {
    fixture.componentRef.setInput('selectedForumId', null);
    fixture.detectChanges();

    expect(items().some(item => item.classList.contains('is-selected'))).toBe(false);
    expect(itemButton(0)?.hasAttribute('aria-current')).toBe(false);
  });

  it('renders no list when there are no forums', () => {
    fixture.componentRef.setInput('forums', []);
    fixture.detectChanges();

    expect(root().querySelector('[role="list"]')).toBeNull();
  });

  /** Entries of the open menu, which the kit draws in an overlay outside the component. */
  const menuEntries = (): string[] =>
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]')).map(
      item => item.textContent?.trim() ?? '',
    );
  const pickMenuEntry = (label: string): void => {
    Array.from(document.querySelectorAll<HTMLElement>('[role="menuitem"]'))
      .find(item => item.textContent?.trim() === label)
      ?.click();
    fixture.detectChanges();
  };

  describe('reorder button', () => {
    /** The icon-only button of the header, which only asks the page to open the reorder drawer. */
    const reorderButton = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>('.forum-nav-head [data-action="reorder"]');
    /** The icon is bound through the kit's `name` input, so it is read from the component. */
    const buttonIconName = (): string | undefined =>
      (
        fixture.debugElement.query(By.css('.forum-nav-head [data-action="reorder"] generic-icon'))
          ?.componentInstance as GenericIcon | undefined
      )?.name();
    const setSortable = (value = true): void => {
      fixture.componentRef.setInput('sortable', value);
      fixture.detectChanges();
    };

    it('is absent when reordering is not allowed', () => {
      expect(reorderButton()).toBeNull();
    });

    it('is an icon-only «Ordenar foros» button in the header when sortable', () => {
      setSortable();

      expect(reorderButton()?.getAttribute('aria-label')).toBe('Ordenar foros');
      expect(buttonIconName()).toBe('sort');
      expect(reorderButton()?.getAttribute('aria-haspopup')).toBe('dialog');
      expect(reorderButton()?.hasAttribute('aria-pressed')).toBe(false);
    });

    it('sits in the header before the projected actions, as a plain button and no menu', () => {
      setSortable();

      const head = root().querySelector('.forum-nav-head');
      expect(head?.querySelector('.forum-nav-actions [data-action="reorder"]')).not.toBeNull();
      expect(head?.querySelector('generic-dropdown')).toBeNull();
    });

    it('is absent with a single forum', () => {
      fixture.componentRef.setInput('forums', [mockForums[0]]);
      setSortable();

      expect(reorderButton()).toBeNull();
    });

    it('is absent again when sortable turns off', () => {
      setSortable();

      setSortable(false);

      expect(reorderButton()).toBeNull();
    });

    it('emits reorderRequested and leaves the list exactly as it was', () => {
      setSortable();
      const spy = vi.fn();
      component.reorderRequested.subscribe(spy);

      reorderButton()?.click();
      fixture.detectChanges();

      expect(spy).toHaveBeenCalledTimes(1);
      expect(reorderButton()?.getAttribute('aria-label')).toBe('Ordenar foros');
      expect(items()).toHaveLength(3);
      expect(root().querySelector('generic-reorder-list')).toBeNull();
      expect(items().every(item => item.querySelector(':scope > button') !== null)).toBe(true);
    });

    it('still selects a forum from its row after the button was used', () => {
      setSortable();
      reorderButton()?.click();
      const spy = vi.fn();
      component.forumSelected.subscribe(spy);

      itemButton(1)?.click();

      expect(spy).toHaveBeenCalledWith('f-2');
    });

    it('keeps aria-current on the selected forum after the list is reordered', () => {
      fixture.componentRef.setInput('selectedForumId', 'f-2');
      setSortable();

      fixture.componentRef.setInput('forums', [mockForums[1], mockForums[0], mockForums[2]]);
      fixture.detectChanges();

      expect(itemButton(0)?.getAttribute('aria-current')).toBe('page');
      expect(items()[0].classList).toContain('is-selected');
      expect(itemButton(1)?.hasAttribute('aria-current')).toBe(false);
    });
  });

  describe('row menus', () => {
    const rowMenuTrigger = (index: number): HTMLButtonElement | null =>
      items()[index]?.querySelector<HTMLButtonElement>('generic-dropdown button') ?? null;
    const setManageable = (value = true): void => {
      fixture.componentRef.setInput('manageable', value);
      fixture.detectChanges();
    };
    const openRowMenu = (index: number): void => {
      rowMenuTrigger(index)?.click();
      fixture.detectChanges();
    };

    it('renders no row menus for people who cannot manage forums', () => {
      expect(root().querySelector('generic-list-item generic-dropdown')).toBeNull();
    });

    it('renders one ⋮ menu per row for managers, named after its forum', () => {
      setManageable();

      expect(root().querySelectorAll('generic-list-item generic-dropdown')).toHaveLength(3);
      expect(rowMenuTrigger(0)?.getAttribute('aria-label')).toBe('Acciones del foro General');
      expect(rowMenuTrigger(2)?.getAttribute('aria-label')).toBe('Acciones del foro Foro viejo');
    });

    it('keeps the title of each row in its title attribute', () => {
      setManageable();

      expect(items()[1].getAttribute('title')).toBe('Dudas TP');
    });

    it('offers Edit, Archive and Delete for an active forum', () => {
      setManageable();
      openRowMenu(0);

      expect(menuEntries()).toEqual(['Editar', 'Archivar', 'Eliminar']);
    });

    it('offers Edit, Restore and Delete for an archived forum', () => {
      setManageable();
      openRowMenu(2);

      expect(menuEntries()).toEqual(['Editar', 'Restaurar', 'Eliminar']);
    });

    it.each([
      [0, 'Editar', 'edit', 'f-1'],
      [0, 'Archivar', 'archive', 'f-1'],
      [2, 'Restaurar', 'restore', 'f-3'],
      [1, 'Eliminar', 'delete', 'f-2'],
    ])(
      'row %i, entry «%s»: emits %s with the forum of that row',
      (index, label, action, forumId) => {
        setManageable();
        const spy = vi.fn();
        component.forumAction.subscribe(spy);
        openRowMenu(index);

        pickMenuEntry(label);

        expect(spy).toHaveBeenCalledTimes(1);
        const request = spy.mock.calls[0][0] as { action: string; forum: Forum };
        expect(request.action).toBe(action);
        expect(request.forum.id).toBe(forumId);
      },
    );

    it('never selects the forum when its menu is opened or used', () => {
      setManageable();
      fixture.componentRef.setInput('selectedForumId', 'f-1');
      fixture.detectChanges();
      const selected = vi.fn();
      component.forumSelected.subscribe(selected);

      openRowMenu(1);
      pickMenuEntry('Eliminar');

      expect(selected).not.toHaveBeenCalled();
    });

    it('still selects a forum from its row button', () => {
      setManageable();
      const selected = vi.fn();
      component.forumSelected.subscribe(selected);

      itemButton(1)?.click();

      expect(selected).toHaveBeenCalledWith('f-2');
    });

    it('keeps aria-current on the row button of the selected forum', () => {
      setManageable();
      fixture.componentRef.setInput('selectedForumId', 'f-2');
      fixture.detectChanges();

      expect(itemButton(1)?.getAttribute('aria-current')).toBe('page');
      expect(rowMenuTrigger(1)?.hasAttribute('aria-current')).toBe(false);
    });

    it('keeps the row menus when the reorder button is there too', () => {
      setManageable();
      fixture.componentRef.setInput('sortable', true);
      fixture.detectChanges();

      expect(root().querySelectorAll('generic-list-item generic-dropdown')).toHaveLength(3);
      expect(root().querySelector('.forum-nav-head [data-action="reorder"]')).not.toBeNull();
    });
  });

  describe('titles', () => {
    it('keeps the full title in the title attribute of every row', () => {
      expect(items().map(item => item.getAttribute('title'))).toEqual([
        'General',
        'Dudas TP',
        'Foro viejo',
      ]);
    });

    it('does not truncate by itself: titles are clamped by CSS, not cut in the template', () => {
      const long = 'Preguntas frecuentes sobre la entrega del trabajo práctico integrador final';
      fixture.componentRef.setInput('forums', [{ ...mockForums[0], title: long }]);
      fixture.detectChanges();

      expect(items()[0].querySelector('.title')?.textContent?.trim()).toBe(long);
      expect(items()[0].getAttribute('title')).toBe(long);
    });
  });

  describe('long lists', () => {
    const forumList = (count: number): Forum[] =>
      Array.from({ length: count }, (_, index) => ({
        ...mockForums[0],
        id: `g-${index + 1}`,
        title: `Foro ${index + 1}`,
        displayOrder: index,
      }));
    const titles = (): (string | undefined)[] =>
      items().map(item => item.querySelector('.title')?.textContent?.trim());
    const showAll = (): HTMLButtonElement | null =>
      root().querySelector<HTMLButtonElement>('button.show-all');
    const setForums = (forums: Forum[]): void => {
      fixture.componentRef.setInput('forums', forums);
      fixture.detectChanges();
    };

    it('shows every forum and no toggle with 8 or fewer', () => {
      setForums(forumList(8));

      expect(items()).toHaveLength(8);
      expect(showAll()).toBeNull();
    });

    it('shows the first 8 and «Ver N foros más» with more than 8', () => {
      setForums(forumList(11));

      expect(titles()).toEqual(forumList(8).map(forum => forum.title));
      expect(showAll()?.textContent?.trim()).toBe('Ver 3 foros más');
      expect(showAll()?.getAttribute('aria-expanded')).toBe('false');
      expect(showAll()?.getAttribute('aria-controls')).toBe(
        root().querySelector('[role="list"]')?.id,
      );
    });

    it('expands in place and collapses again', () => {
      setForums(forumList(11));

      showAll()?.click();
      fixture.detectChanges();
      expect(items()).toHaveLength(11);
      expect(showAll()?.textContent?.trim()).toBe('Ver menos');
      expect(showAll()?.getAttribute('aria-expanded')).toBe('true');

      showAll()?.click();
      fixture.detectChanges();
      expect(items()).toHaveLength(8);
      expect(showAll()?.textContent?.trim()).toBe('Ver 3 foros más');
    });

    it('lists the selected forum after the first 8 when it is further down', () => {
      setForums(forumList(11));
      fixture.componentRef.setInput('selectedForumId', 'g-10');
      fixture.detectChanges();

      expect(titles()).toEqual([...forumList(8).map(forum => forum.title), 'Foro 10']);
      expect(items()[8].classList).toContain('is-selected');
      expect(itemButton(8)?.getAttribute('aria-current')).toBe('page');
    });

    it('makes only the expanded list scroll inside the card', () => {
      setForums(forumList(11));
      const list = (): Element | null => root().querySelector('[role="list"]');

      expect(list()?.classList).not.toContain('is-scrollable');
      showAll()?.click();
      fixture.detectChanges();
      expect(list()?.classList).toContain('is-scrollable');
      showAll()?.click();
      fixture.detectChanges();
      expect(list()?.classList).not.toContain('is-scrollable');
    });

    it('uses the singular when one forum is left out', () => {
      setForums(forumList(9));

      expect(showAll()?.textContent?.trim()).toBe('Ver 1 foro más');
    });

    it('does not count the selected forum shown after the first 8 as hidden', () => {
      setForums(forumList(11));
      fixture.componentRef.setInput('selectedForumId', 'g-10');
      fixture.detectChanges();

      expect(showAll()?.textContent?.trim()).toBe('Ver 2 foros más');
    });

    it('adds nothing extra when the selected forum is already among the first 8', () => {
      setForums(forumList(11));
      fixture.componentRef.setInput('selectedForumId', 'g-3');
      fixture.detectChanges();

      expect(items()).toHaveLength(8);
    });
  });
});
