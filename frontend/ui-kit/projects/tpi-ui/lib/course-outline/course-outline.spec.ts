import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericCourseOutline } from './course-outline';
import type { GenericOutlineLesson, GenericOutlineModule } from './course-outline.models';

describe('GenericCourseOutline', () => {
  const module = {
    id: 'm1',
    title: 'Module 1',
    label: 'Module 1',
    lessons: [
      { id: 'l1', label: 'Open', title: 'Open', completed: true, locked: false },
      { id: 'l2', label: 'Locked', title: 'Locked', completed: false, locked: true },
    ],
  };

  it('tracks collapsed modules and completed lesson count', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    fixture.componentRef.setInput('modules', [module]);
    fixture.detectChanges();
    expect(fixture.componentInstance.isExpanded(module)).toBe(true);
    expect(fixture.componentInstance.doneCount(module)).toBe(1);
    fixture.componentInstance.toggleModule(module);
    expect(fixture.componentInstance.isExpanded(module)).toBe(false);
  });

  it('does not emit for locked lessons', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    fixture.componentRef.setInput('modules', [module]);
    fixture.detectChanges();
    const selected: string[] = [];
    fixture.componentInstance.lessonClick.subscribe(({ lesson }) => selected.push(lesson.id));
    fixture.componentInstance.onLessonClick(module, module.lessons[1]);
    fixture.componentInstance.onLessonClick(module, module.lessons[0]);
    expect(selected).toEqual(['l1']);
  });
});

describe('GenericCourseOutline sections', () => {
  const lessons: GenericOutlineLesson[] = [
    {
      id: 'a1',
      label: 'hola',
      icon: 'folder',
      meta: 'Archivo · 205 KB · Obligatorio',
      action: 'read',
    },
    {
      id: 'a2',
      label: 'abcdario',
      icon: 'folder',
      meta: 'Archivo · Obligatorio',
      note: 'Disponible hasta el 12/11/26 23:36',
      action: 'markAsRead',
    },
    { id: 'a3', label: 'spring boot 1', icon: 'terminal', category: 1, action: 'start' },
    {
      id: 'a4',
      label: 'sql inyection',
      icon: 'terminal',
      action: 'locked',
      actionLabel: 'Bloqueado · sin vidas',
    },
  ];
  const sections: GenericOutlineModule[] = [
    {
      id: 's1',
      label: 'Introducción',
      state: 'completed',
      statusLabel: '✓ Completada',
      lessons: [],
    },
    {
      id: 's2',
      label: 'Spring',
      state: 'current',
      statusLabel: '1 subsección · 4 actividades',
      lessons: [],
      subsections: [{ id: 'ss1', label: '3.1 Teoría', statusLabel: '4 actividades', lessons }],
    },
    {
      id: 's3',
      label: 'Cierre',
      state: 'locked',
      statusLabel: 'Se abre al completar la anterior',
      lessons: [{ id: 'x', label: 'Final' }],
    },
  ];

  function render(): ComponentFixture<GenericCourseOutline> {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    fixture.componentRef.setInput('modules', sections);
    fixture.detectChanges();
    return fixture;
  }

  function headers(fixture: ComponentFixture<GenericCourseOutline>): HTMLButtonElement[] {
    return Array.from(fixture.nativeElement.querySelectorAll('button.module'));
  }

  it('opens only the current section and writes each section status', () => {
    const fixture = render();
    const [done, current, locked] = headers(fixture);
    expect(done.getAttribute('aria-expanded')).toBe('false');
    expect(current.getAttribute('aria-expanded')).toBe('true');
    expect(current.getAttribute('aria-current')).toBe('step');
    expect(current.textContent).toContain('1 subsección · 4 actividades');
    expect(locked.textContent).toContain('Se abre al completar la anterior');
    expect(fixture.nativeElement.querySelector('.tag')).toBeNull();
  });

  it('keeps a locked section closed and not expandable', () => {
    const fixture = render();
    const locked = headers(fixture)[2];
    expect(locked.getAttribute('aria-disabled')).toBe('true');
    expect(locked.hasAttribute('aria-expanded')).toBe(false);
    locked.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.isExpanded(sections[2])).toBe(false);
    expect(fixture.nativeElement.textContent).not.toContain('Final');
  });

  it('toggles sections and subsections', () => {
    const fixture = render();
    headers(fixture)[0].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.isExpanded(sections[0])).toBe(true);

    const sub: HTMLButtonElement = fixture.nativeElement.querySelector('button.sub-head');
    expect(sub.getAttribute('aria-expanded')).toBe('true');
    sub.click();
    fixture.detectChanges();
    expect(sub.getAttribute('aria-expanded')).toBe('false');
    expect(fixture.nativeElement.textContent).not.toContain('abcdario');
  });

  it('renders activity rows with meta, status text and action buttons', () => {
    const fixture = render();
    const el: HTMLElement = fixture.nativeElement;
    const rows = el.querySelectorAll('.activity');
    expect(rows.length).toBe(4);
    expect(rows[0].textContent).toContain('Archivo · 205 KB · Obligatorio');
    expect(rows[0].textContent).toContain('✓ Leído');
    expect(rows[1].textContent).toContain('Disponible hasta el 12/11/26 23:36');
    expect(rows[2].classList).toContain('is-next');
    expect(rows[3].textContent).toContain('Bloqueado · sin vidas');

    const buttons = Array.from(el.querySelectorAll<HTMLButtonElement>('generic-button button'));
    expect(buttons.map(b => b.getAttribute('aria-label'))).toEqual([
      'Marcar como leído: abcdario',
      'Empezar: spring boot 1',
    ]);
  });

  it('links each row to its written status and disables locked rows', () => {
    const fixture = render();
    const opens = fixture.nativeElement.querySelectorAll('button.activity-open');
    expect(opens[0].getAttribute('aria-describedby')).toBe('a1-state');
    expect(fixture.nativeElement.querySelector('#a1-state').textContent).toContain('✓ Leído');
    expect(opens[1].hasAttribute('aria-describedby')).toBe(false);
    expect((opens[3] as HTMLButtonElement).disabled).toBe(true);
  });

  it('emits markAsRead and start with the section and subsection', () => {
    const fixture = render();
    const read: string[] = [];
    const started: string[] = [];
    fixture.componentInstance.markAsRead.subscribe(e =>
      read.push(`${e.module.id}/${e.subsection?.id}/${e.lesson.id}`),
    );
    fixture.componentInstance.start.subscribe(e =>
      started.push(`${e.module.id}/${e.subsection?.id}/${e.lesson.id}`),
    );
    const buttons = fixture.nativeElement.querySelectorAll('generic-button button');
    (buttons[0] as HTMLButtonElement).click();
    (buttons[1] as HTMLButtonElement).click();
    expect(read).toEqual(['s2/ss1/a2']);
    expect(started).toEqual(['s2/ss1/a3']);
  });

  it('does not emit lessonClick for a locked activity', () => {
    const fixture = render();
    const opened: string[] = [];
    fixture.componentInstance.lessonClick.subscribe(({ lesson }) => opened.push(lesson.id));
    fixture.componentInstance.onLessonClick(sections[1], lessons[3]);
    fixture.componentInstance.onLessonClick(sections[1], lessons[0]);
    expect(opened).toEqual(['a1']);
  });

  it('uses the labels input for default texts and the category colour for the type icon', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    fixture.componentRef.setInput('labels', { read: 'Read' });
    fixture.componentRef.setInput('modules', [
      {
        id: 'm',
        label: 'M',
        lessons: [{ id: 'z', label: 'Z', icon: 'video', category: 2, action: 'read' }],
      },
    ]);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.state')?.textContent).toContain('Read');
    const type = el.querySelector<HTMLElement>('.type');
    expect(type?.style.getPropertyValue('--outline-type-color')).toBe('var(--category-2)');
  });

  it('keeps the open or closed choice when the section state changes', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    const current: GenericOutlineModule = { id: 'q', label: 'Q', state: 'current', lessons: [] };
    fixture.componentRef.setInput('modules', [current]);
    fixture.detectChanges();
    fixture.componentInstance.toggleModule(current);
    expect(fixture.componentInstance.isExpanded(current)).toBe(false);

    const completed: GenericOutlineModule = { ...current, state: 'completed' };
    fixture.componentRef.setInput('modules', [completed]);
    fixture.detectChanges();
    expect(fixture.componentInstance.isExpanded(completed)).toBe(false);

    const pending: GenericOutlineModule = { id: 'p', label: 'P', state: 'pending', lessons: [] };
    fixture.componentInstance.toggleModule(pending);
    expect(fixture.componentInstance.isExpanded({ ...pending, state: 'current' })).toBe(true);
    expect(fixture.componentInstance.isExpanded({ ...pending, state: 'completed' })).toBe(true);
  });

  it('disables the action buttons of a locked activity and never emits', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    const locked: GenericOutlineLesson[] = [
      { id: 'r', label: 'R', locked: true, action: 'markAsRead' },
      { id: 's', label: 'S', locked: true, action: 'start' },
    ];
    const module: GenericOutlineModule = { id: 'm', label: 'M', lessons: locked };
    fixture.componentRef.setInput('modules', [module]);
    fixture.detectChanges();
    const buttons = Array.from(
      fixture.nativeElement.querySelectorAll('generic-button button'),
    ) as HTMLButtonElement[];
    expect(buttons.map(b => b.disabled)).toEqual([true, true]);

    const emitted: string[] = [];
    fixture.componentInstance.markAsRead.subscribe(e => emitted.push(e.lesson.id));
    fixture.componentInstance.start.subscribe(e => emitted.push(e.lesson.id));
    fixture.componentInstance.onMarkAsRead(module, null, locked[0]);
    fixture.componentInstance.onStart(module, null, locked[1]);
    expect(emitted).toEqual([]);
  });

  it('counts subsection lessons in the tag and hides it when there are none', () => {
    const fixture = TestBed.createComponent(GenericCourseOutline);
    fixture.componentRef.setInput('modules', [
      {
        id: 'with-subs',
        label: 'With subsections',
        state: 'current',
        lessons: [],
        subsections: [
          {
            id: 'sub',
            label: 'Sub',
            lessons: [
              { id: 'd', label: 'D', completed: true },
              { id: 'e', label: 'E' },
            ],
          },
        ],
      },
      { id: 'empty', label: 'Empty', state: 'pending', lessons: [] },
    ]);
    fixture.detectChanges();
    const tags = Array.from(fixture.nativeElement.querySelectorAll('.tag')) as HTMLElement[];
    expect(tags.map(tag => tag.textContent?.trim())).toEqual(['1/2']);
  });
});
