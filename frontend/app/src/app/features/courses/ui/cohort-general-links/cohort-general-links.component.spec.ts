import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseGeneralLink } from '../../data-access/cohort-settings.models';
import {
  CohortGeneralLinksComponent,
  MAX_LINK_DESCRIPTION_LENGTH,
} from './cohort-general-links.component';

describe('CohortGeneralLinksComponent', () => {
  let fixture: ComponentFixture<CohortGeneralLinksComponent>;
  let component: CohortGeneralLinksComponent;
  let emitted: CourseGeneralLink[][];

  const mockLinks: CourseGeneralLink[] = [
    {
      id: 'link-1',
      name: 'Discord Oficial',
      description: 'Canal de dudas',
      url: 'https://discord.gg/utn',
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGeneralLinksComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortGeneralLinksComponent);
    component = fixture.componentInstance;
    emitted = [];
    component.linksChange.subscribe(links => emitted.push(links));
  });

  it('renders existing links in the list', () => {
    fixture.componentRef.setInput('links', mockLinks);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Discord Oficial');
    expect(compiled.textContent).toContain('Canal de dudas');
  });

  it('renders empty state when there are no links', () => {
    fixture.componentRef.setInput('links', []);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.empty-links-state')).toBeTruthy();
  });

  it('rejects saving a link when description exceeds max length', () => {
    fixture.componentRef.setInput('links', []);
    fixture.detectChanges();

    component.openAddForm();
    fixture.detectChanges();

    // Set valid name and url, but description longer than MAX_LINK_DESCRIPTION_LENGTH (150)
    const longDesc = 'a'.repeat(MAX_LINK_DESCRIPTION_LENGTH + 1);
    (component as unknown as { formName: { set: (v: string) => void } }).formName.set('Drive');
    (component as unknown as { formUrl: { set: (v: string) => void } }).formUrl.set(
      'https://drive.google.com',
    );
    (component as unknown as { formDescription: { set: (v: string) => void } }).formDescription.set(
      longDesc,
    );

    component.saveLink();
    fixture.detectChanges();

    expect(emitted.length).toBe(0);
    // The error sits under the description field.
    const descriptionError = (
      component as unknown as { descriptionError: () => string }
    ).descriptionError();
    expect(descriptionError).toContain(MAX_LINK_DESCRIPTION_LENGTH.toString());
  });

  it('saves a valid link and emits updated links list', () => {
    fixture.componentRef.setInput('links', []);
    fixture.detectChanges();

    component.openAddForm();
    fixture.detectChanges();

    (component as unknown as { formName: { set: (v: string) => void } }).formName.set('Drive');
    (component as unknown as { formUrl: { set: (v: string) => void } }).formUrl.set(
      'drive.google.com',
    );
    (component as unknown as { formDescription: { set: (v: string) => void } }).formDescription.set(
      'Carpeta compartida',
    );

    component.saveLink();
    fixture.detectChanges();

    expect(emitted.length).toBe(1);
    expect(emitted[0][0].name).toBe('Drive');
    expect(emitted[0][0].url).toBe('https://drive.google.com');
    expect(emitted[0][0].description).toBe('Carpeta compartida');
  });

  describe('deleting a link', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const dialog = (): Element | null =>
      host().querySelector('generic-confirm-modal [role="alertdialog"]');

    it('asks before deleting and removes the link only on confirm', () => {
      fixture.componentRef.setInput('links', mockLinks);
      fixture.detectChanges();

      host().querySelector<HTMLElement>('.btn-delete-link')!.click();
      fixture.detectChanges();

      expect(dialog()).not.toBeNull();
      expect(dialog()!.textContent).toContain('Discord Oficial');
      expect(emitted).toEqual([]);

      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(emitted).toEqual([[]]);
      expect(dialog()).toBeNull();
    });

    it('deletes the link the dialog names even if the list changed while it was open', () => {
      const second = {
        id: 'link-2',
        name: 'Drive',
        description: '',
        url: 'https://drive.google.com',
      };
      const inserted = {
        id: 'link-3',
        name: 'Meet',
        description: '',
        url: 'https://meet.google.com',
      };
      fixture.componentRef.setInput('links', [...mockLinks, second]);
      fixture.detectChanges();

      host().querySelectorAll<HTMLElement>('.btn-delete-link')[1].click();
      fixture.detectChanges();
      expect(dialog()!.textContent).toContain('Drive');

      // A link arrives at the top while the question is open: the index of "Drive" moves.
      fixture.componentRef.setInput('links', [inserted, ...mockLinks, second]);
      fixture.detectChanges();
      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(emitted).toEqual([[inserted, ...mockLinks]]);
    });

    it('deletes the right link when several saved links have no id', () => {
      const first = { id: '', name: 'Uno', description: '', url: 'https://uno.example' };
      const second = { id: '', name: 'Dos', description: '', url: 'https://dos.example' };
      fixture.componentRef.setInput('links', [first, second]);
      fixture.detectChanges();

      host().querySelectorAll<HTMLElement>('.btn-delete-link')[1].click();
      fixture.detectChanges();
      expect(dialog()!.textContent).toContain('Dos');
      const buttons = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].click();
      fixture.detectChanges();

      expect(emitted).toEqual([[first]]);
    });

    it('keeps the link when the deletion is cancelled', () => {
      fixture.componentRef.setInput('links', mockLinks);
      fixture.detectChanges();

      host().querySelector<HTMLElement>('.btn-delete-link')!.click();
      fixture.detectChanges();
      dialog()!.querySelector<HTMLButtonElement>('button')!.click();
      fixture.detectChanges();

      expect(emitted).toEqual([]);
      expect(dialog()).toBeNull();
    });
  });

  it('deletes a link when delete button is triggered', () => {
    fixture.componentRef.setInput('links', mockLinks);
    fixture.detectChanges();

    component.deleteLink(0);
    fixture.detectChanges();

    expect(emitted.length).toBe(1);
    expect(emitted[0]).toEqual([]);
  });
});
