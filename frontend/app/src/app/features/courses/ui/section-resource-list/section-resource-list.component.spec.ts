import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { SectionResourceListComponent } from './section-resource-list.component';

const BASE: CourseContent = {
  id: 'content-1',
  courseCohortId: 'cohort-1',
  courseSectionId: 'section-1',
  type: 'FILE',
  title: 'Guía.pdf',
  externalUrl: null,
  fileName: 'guia.pdf',
  contentType: 'application/pdf',
  size: 2048,
  status: 'READY',
  createdDatetime: '2026-10-10T12:00:00Z',
};

describe('SectionResourceListComponent', () => {
  let fixture: ComponentFixture<SectionResourceListComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: CourseContentService,
          useValue: {
            repositoryFolder: (): unknown => ({
              error: () => undefined,
              isLoading: () => false,
              value: () => ({
                entries: [{ name: 'src', path: 'src', type: 'DIRECTORY', size: null }],
              }),
              reload: () => undefined,
            }),
          },
        },
      ],
      imports: [SectionResourceListComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(SectionResourceListComponent);
  });

  it('renders files, links and videos assigned to the node', () => {
    fixture.componentRef.setInput('contents', [
      BASE,
      {
        ...BASE,
        id: 'link-1',
        type: 'LINK',
        title: 'Bibliografía',
        externalUrl: 'https://example.test',
      },
      {
        ...BASE,
        id: 'video-1',
        type: 'VIDEO_EXTERNAL',
        title: 'Clase grabada',
        externalUrl: 'https://video.test',
      },
    ]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Guía.pdf');
    expect(host.textContent).toContain('Bibliografía');
    expect(host.textContent).toContain('Clase grabada');
    expect(host.textContent).not.toContain('Abrir archivo');
    expect(host.querySelectorAll('a').length).toBe(2);

    // A link opens from its own anchor: a plain href that Angular sanitises, a new tab, and the
    // screen-reader note that says so.
    const link = host.querySelector<HTMLAnchorElement>('a[href="https://example.test"]');
    expect(link?.getAttribute('target')).toBe('_blank');
    expect(link?.getAttribute('rel')).toBe('noopener noreferrer');
    expect(link?.getAttribute('href')).toBe('https://example.test');
    expect(link?.querySelector('.sr-only')?.textContent).toContain('pestaña nueva');
  });

  it('does not open a reading whose progress is still loading, and labels it', () => {
    fixture.componentRef.setInput('contents', [BASE]);
    fixture.componentRef.setInput('entries', [
      {
        key: 'node-1',
        content: BASE,
        info: { name: 'Lectura', state: 'loading', chips: [], modeKey: null },
      },
    ]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('a')).toBeNull();
    expect(host.querySelector('.resource-title-link')).toBeNull();
    expect(host.textContent).toContain('Cargando');
  });

  it('shows a repository by its owner and name and opens its folders under its title', () => {
    fixture.componentRef.setInput('contents', [
      {
        ...BASE,
        id: 'repo-1',
        type: 'GITHUB_REPO',
        title: 'TP final',
        externalUrl: 'https://github.com/utn/tp-final/tree/0123abc',
        fileName: null,
        contentType: null,
        size: null,
        repository: {
          owner: 'utn',
          name: 'tp-final',
          ref: 'main',
          commitSha: '0123abc',
          description: null,
          treeTruncated: false,
        },
      },
    ]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    let emitted: CourseContent | undefined;
    fixture.componentInstance.openFileRequested.subscribe(content => (emitted = content));

    expect(host.textContent).toContain('Repositorio de GitHub · utn/tp-final');
    expect(host.querySelector('a')).toBeNull();
    expect(host.querySelector('app-repository-folder-tree')).toBeNull();
    const title = host.querySelector<HTMLButtonElement>('button[aria-expanded]');
    expect(title?.textContent).toContain('TP final');
    expect(title?.getAttribute('aria-expanded')).toBe('false');

    title?.click();
    fixture.detectChanges();

    expect(title?.getAttribute('aria-expanded')).toBe('true');
    expect(host.querySelector('app-repository-folder-tree')?.textContent).toContain('src');
    expect(emitted).toBeUndefined();

    title?.click();
    fixture.detectChanges();
    expect(host.querySelector('app-repository-folder-tree')).toBeNull();
  });

  it('marks a private repository in its second line', () => {
    fixture.componentRef.setInput('contents', [
      {
        ...BASE,
        id: 'repo-2',
        type: 'GITHUB_REPO',
        title: 'TP privado',
        externalUrl: 'https://github.com/utn/tp-privado/tree/0123abc',
        fileName: null,
        contentType: null,
        size: null,
        repository: {
          owner: 'utn',
          name: 'tp-privado',
          ref: 'main',
          commitSha: '0123abc',
          description: null,
          treeTruncated: false,
          visibility: 'PRIVATE',
        },
      },
    ]);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Repositorio privado de GitHub · utn/tp-privado',
    );
  });

  it('emits a file when its open action is activated', () => {
    fixture.componentRef.setInput('contents', [BASE]);
    fixture.detectChanges();
    let emitted: CourseContent | undefined;
    fixture.componentInstance.openFileRequested.subscribe(content => (emitted = content));

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')?.click();

    expect(emitted).toEqual(BASE);
  });

  describe('material the AI tutor cannot use yet', () => {
    const FAILED: CourseContent = {
      ...BASE,
      id: 'failed',
      title: 'Roto.pdf',
      indexingStatus: 'FAILED',
      indexingFailureReason: 'INVALID_FILE',
    };

    function noticesWith(contents: CourseContent[], show: boolean): HTMLElement[] {
      fixture.componentRef.setInput('contents', contents);
      if (show) fixture.componentRef.setInput('showIndexingNotice', true);
      fixture.detectChanges();
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('.resource-indexing'),
      );
    }

    it('draws nothing unless the page turns the notice on', () => {
      expect(noticesWith([FAILED], false).length).toBe(0);
    });

    it('tells the student only that it is not available yet, without the reason', () => {
      const notices = noticesWith([FAILED], true);
      expect(notices.length).toBe(1);
      expect(notices[0].textContent).toContain('todavía no está disponible para el tutor IA');
      expect(notices[0].textContent).not.toContain('INVALID_FILE');
      expect(notices[0].textContent).not.toContain('dañado');
    });

    it('says nothing while the material is pending, indexed or not announced', () => {
      const notices = noticesWith(
        [
          { ...BASE, id: 'pending', indexingStatus: 'PENDING' },
          { ...BASE, id: 'indexed', indexingStatus: 'INDEXED' },
          { ...BASE, id: 'none' },
        ],
        true,
      );
      expect(notices.length).toBe(0);
    });
  });
});
