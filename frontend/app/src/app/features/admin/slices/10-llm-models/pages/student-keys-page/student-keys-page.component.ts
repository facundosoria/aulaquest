import { ChangeDetectionStrategy, Component, OnInit, inject } from '@angular/core';

import { GenericSkeleton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { StudentKeysPanelComponent } from '../../../../../../shared/student-keys/ui/student-keys-panel/student-keys-panel.component';
import { StudentKeysAdminFacade } from '../../data-access/student-keys-admin.facade';

/**
 * Backoffice → IA → Keys de alumnos (ADMIN): the organization's switch, its providers and the
 * models a student may use with their own key. The shared panel does the rendering; this page
 * only joins it with the admin facade.
 */
@Component({
  selector: 'app-student-keys-page',
  imports: [ErrorStateComponent, GenericSkeleton, StudentKeysPanelComponent, TPipe],
  providers: [StudentKeysAdminFacade],
  templateUrl: './student-keys-page.component.html',
  styleUrl: './student-keys-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentKeysPageComponent implements OnInit {
  protected readonly facade = inject(StudentKeysAdminFacade);
  private readonly i18n = inject(I18nPort);

  ngOnInit(): void {
    this.facade.load();
  }

  /** Text of a load failure, already translated by the error contract. */
  protected errorText(): string {
    return this.facade.error() ?? this.i18n.t('errors.unexpected');
  }
}
