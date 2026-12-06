import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { NotificationGuideDrawerComponent } from './notification-guide-drawer.component';

describe('NotificationGuideDrawerComponent', () => {
  let fixture: ComponentFixture<NotificationGuideDrawerComponent>;
  let component: NotificationGuideDrawerComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NotificationGuideDrawerComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(NotificationGuideDrawerComponent);
    component = fixture.componentInstance;
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the student channel steps and hides the course-bot setup', async () => {
    component.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).toContain('Guía de notificaciones');
    expect(host().textContent).toContain('Estás viendo lo que te toca como alumno');
    expect(component.tabs().map(tab => tab.id)).toEqual(['personal']);
    expect(component.activeTab()).toBe('personal');
    expect(host().textContent).toContain('Esto es un chat privado');
    expect(component.steps().length).toBe(3);
    expect(host().textContent).not.toContain('Discord');
    expect(host().textContent).not.toContain('Agregá el bot de la facultad');
    expect(host().textContent).not.toContain('Mirá tus invitaciones');
    expect(host().textContent).not.toContain('1:1');
    expect(host().textContent).not.toContain('1:N');
    expect(host().textContent?.toLowerCase()).not.toContain('webhook');
  });

  it('shows the invitation steps instead of the channel setup', async () => {
    fixture.componentRef.setInput('topic', 'invitations');
    component.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).toContain('Guía de invitaciones');
    expect(component.tabs().map(tab => tab.id)).toEqual(['join']);
    expect(host().textContent).toContain('Mirá tus invitaciones');
    expect(component.steps().length).toBe(3);
    expect(host().textContent).not.toContain('Discord');
    expect(host().textContent).not.toContain('Agregá el bot de la facultad');

    fixture.componentRef.setInput('forProfessor', true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.tabs().map(tab => tab.id)).toEqual(['send']);
    expect(host().textContent).toContain('Elegí el curso');
    expect(host().textContent).not.toContain('Creá el grupo del curso');
  });

  it('shows the professor channel setup tabs', async () => {
    fixture.componentRef.setInput('forProfessor', true);
    component.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(host().textContent).toContain('Estás viendo lo que te toca como docente');
    expect(component.tabs().map(tab => tab.id)).toEqual(['telegram', 'personal', 'alerts']);
    expect(component.activeTab()).toBe('telegram');
    expect(host().textContent).toContain('Agregá el bot de la facultad');

    component.onTabChange('alerts');
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.activeTab()).toBe('alerts');
    expect(host().textContent).toContain('Avisos si el curso se enfría');
  });

  it('closes drawer when open is updated to false', async () => {
    component.open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    component.open.set(false);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(component.open()).toBe(false);
  });

  it('emits closed output and sets open to false when handleClose is called', () => {
    component.open.set(true);
    let closedEmitted = false;
    component.closed.subscribe(() => {
      closedEmitted = true;
    });

    component.handleClose();

    expect(component.open()).toBe(false);
    expect(closedEmitted).toBe(true);
  });
});
