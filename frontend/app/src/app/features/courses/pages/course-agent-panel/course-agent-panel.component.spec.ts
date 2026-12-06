import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, Subject } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CourseAgentSetting } from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { CourseAgentPanelComponent } from './course-agent-panel.component';

describe('CourseAgentPanelComponent', () => {
  let fixture: ComponentFixture<CourseAgentPanelComponent>;
  let saves: Subject<CourseAgentSetting>;
  const toast = { success: vi.fn(), error: vi.fn() };

  const resource = {
    value: signal<CourseAgentSetting>({ enabled: false }),
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    hasValue: (): boolean => true,
    set(value: CourseAgentSetting): void {
      resource.value.set(value);
    },
    reload: vi.fn(),
  };
  const models = {
    courseAgentResource: vi.fn<(courseId: () => string) => typeof resource>(() => resource),
    setCourseAgent: vi.fn<(courseId: string, enabled: boolean) => Observable<CourseAgentSetting>>(
      () => saves.asObservable(),
    ),
  };

  function render(): HTMLElement {
    saves = new Subject<CourseAgentSetting>();
    resource.value.set({ enabled: false });
    resource.error.set(undefined);
    resource.isLoading.set(false);
    models.setCourseAgent.mockClear();
    toast.success.mockClear();
    toast.error.mockClear();
    TestBed.configureTestingModule({
      imports: [CourseAgentPanelComponent],
      providers: [
        provideSpanishI18n(),
        { provide: FunctionModelsService, useValue: models },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(CourseAgentPanelComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the switch off and reads the setting of the course', () => {
    const host = render();

    expect(host.textContent).toContain('Asistente del cuaderno');
    expect(host.querySelector('generic-switch')).not.toBeNull();
    expect(host.textContent).toContain('chat privado');
    expect(host.textContent).not.toContain('@agente');
    const [courseId] = models.courseAgentResource.mock.calls.at(-1)!;
    expect(courseId()).toBe('c1');
  });

  it('turns the agent on right away and keeps what the server saved', () => {
    render();

    fixture.componentInstance.setEnabled(true);
    expect(resource.value().enabled).toBe(true);
    expect(fixture.componentInstance.saving()).toBe(true);
    expect(models.setCourseAgent).toHaveBeenCalledWith('c1', true);

    saves.next({ enabled: true, updatedBy: 'me' });
    expect(fixture.componentInstance.saving()).toBe(false);
    expect(resource.value()).toEqual({ enabled: true, updatedBy: 'me' });
    expect(toast.success).toHaveBeenCalledWith('El agente quedó encendido en el curso');
  });

  it('puts the previous value back when the change fails', () => {
    render();

    fixture.componentInstance.setEnabled(true);
    saves.error(new Error('500'));

    expect(resource.value().enabled).toBe(false);
    expect(fixture.componentInstance.saving()).toBe(false);
    // The request is not quiet: the global toast tells why, so the panel adds nothing.
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows a skeleton, not an "off" switch, and ignores changes while it reads', () => {
    const host = render();
    resource.isLoading.set(true);
    fixture.detectChanges();

    expect(host.querySelector('generic-skeleton')).not.toBeNull();
    expect(host.querySelector('generic-switch')).toBeNull();
    expect(host.querySelector('generic-card')?.getAttribute('aria-busy')).toBe('true');
    fixture.componentInstance.setEnabled(true);
    expect(models.setCourseAgent).not.toHaveBeenCalled();
    resource.isLoading.set(false);
  });

  it('offers to try again when the setting cannot be read', () => {
    const host = render();
    resource.error.set(new Error('503'));
    fixture.detectChanges();

    expect(host.textContent).toContain('No se pudo leer si el agente está encendido.');
    host.querySelector<HTMLButtonElement>('generic-callout button')!.click();
    expect(resource.reload).toHaveBeenCalled();
  });
});
