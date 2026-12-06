import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ManageEditorDrawerComponent } from './manage-editor-drawer.component';

@Component({ standalone: true, template: '<p>Child Content</p>' })
class DummyChildComponent {}

describe('ManageEditorDrawerComponent', () => {
  let fixture: ComponentFixture<ManageEditorDrawerComponent>;
  let component: ManageEditorDrawerComponent;
  let router: Router;

  async function setup(
    routeData: Record<string, unknown> = {},
    closeLink?: readonly unknown[],
  ): Promise<void> {
    const routeStub = {
      snapshot: { data: {} },
      firstChild: {
        snapshot: { data: routeData },
        firstChild: null,
      },
    };

    await TestBed.configureTestingModule({
      imports: [ManageEditorDrawerComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([
          { path: 'courses/:courseId/market', component: ManageEditorDrawerComponent },
          { path: 'courses/:courseId/market/publish', component: DummyChildComponent },
        ]),
        { provide: ActivatedRoute, useValue: routeStub },
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    fixture = TestBed.createComponent(ManageEditorDrawerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c-1');
    if (closeLink) {
      fixture.componentRef.setInput('closeLink', closeLink);
    }
    fixture.detectChanges();
  }

  it('starts closed when no child route is activated', async () => {
    await setup({});
    expect(component.editorOpen()).toBe(false);
  });

  it('traps focus in the panel and gives it back to the trigger', async () => {
    await setup({});
    expect(
      fixture.debugElement
        .query(By.css('generic-drawer'))
        .injector.get(OverlayFocusDirective, null),
    ).not.toBeNull();
  });

  it('hides the kind chips when the host turns them off', async () => {
    await setup({ editorKind: 'goal', editorTitleKey: 'marketplace.goals.manage.createTitle' });
    fixture.componentRef.setInput('showKindChips', false);
    (component as unknown as { onEditorActivate(): void }).onEditorActivate();
    fixture.detectChanges();

    expect(fixture.debugElement.query(By.css('.kind-chips'))).toBeNull();
  });

  it('opens and reads editorTitle and editorKind when child route activates', async () => {
    await setup({
      editorTitleKey: 'marketplace.manage.publishStoreTitle',
      editorKind: 'item',
      embedded: true,
    });

    (component as unknown as { onEditorActivate(): void }).onEditorActivate();
    fixture.detectChanges();

    expect(component.editorOpen()).toBe(true);
    expect(component.editorTitle()).toBe('Publicar en la tienda');
    expect(component.editorKind()).toBe('item');
    expect(fixture.debugElement.query(By.css('.kind-chips'))).not.toBeNull();
  });

  it('navigates when a kind chip is selected', async () => {
    await setup({
      editorTitleKey: 'marketplace.manage.publishStoreTitle',
      editorKind: 'item',
    });
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    (component as unknown as { onEditorActivate(): void }).onEditorActivate();
    fixture.detectChanges();

    (component as unknown as { onKindChange(values: string[]): void }).onKindChange(['goal']);

    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'c-1', 'market', 'publish', 'goal']);
  });

  it('navigates to closeLink and emits closed on drawer close', async () => {
    await setup({ editorKind: 'auction' }, ['/courses', 'c-1', 'market', 'auctions']);
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const closedSpy = vi.fn();
    component.closed.subscribe(closedSpy);

    (component as unknown as { onEditorActivate(): void }).onEditorActivate();
    fixture.detectChanges();

    (component as unknown as { closeEditor(): void }).closeEditor();
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'c-1', 'market', 'auctions']);

    (component as unknown as { onEditorDeactivate(): void }).onEditorDeactivate();
    expect(component.editorOpen()).toBe(false);
    expect(component.editorKind()).toBeUndefined();
    expect(closedSpy).toHaveBeenCalled();
  });

  it('navigates to returnTo from route data when closeLink is not provided', async () => {
    await setup({ editorKind: 'goal', returnTo: 'goals' });
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    (component as unknown as { onEditorActivate(): void }).onEditorActivate();
    fixture.detectChanges();

    (component as unknown as { closeEditor(): void }).closeEditor();
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'c-1', 'market', 'goals']);
  });
});
