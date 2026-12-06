import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { Router } from '@angular/router';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { RoleLabelPipe } from '../../../../core/utils/role-label.pipe';
import { Role } from '../../../../core/models/auth.model';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorCopy, userFacingErrorMessage } from '../../data-access/user-facing-error';
import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDrawer,
  GenericRadioGroup,
  GenericRadioOption,
  GenericTitle,
} from '@2026-p4-fe/ui';

const ROLE_ERROR_COPY: ErrorCopy = {
  bySlug: {
    'last-admin': 'admin.userRole.errors.lastAdmin',
    'invalid-transition': 'admin.userRole.errors.invalidTransition',
    'user-not-found': 'admin.userRole.errors.userNotFound',
  },
  fallback: 'admin.userRole.errors.generic',
};

@Component({
  selector: 'app-user-role-page',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    OverlayFocusDirective,
    GenericCard,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericRadioGroup,
    GenericTitle,
    TPipe,
  ],
  // RoleLabelPipe names the roles exactly as the rest of the app does.
  providers: [RoleLabelPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './user-role-page.component.html',
  styleUrl: './user-role-page.component.css',
})
export class UserRolePageComponent {
  private readonly adminService = inject(AdminUsersService);
  private readonly permissions = inject(PermissionsService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly router = inject(Router);
  private readonly roleLabel = inject(RoleLabelPipe);

  readonly id = input.required<string>();
  /** Renders as a drawer over a table and emits `saved` instead of navigating. */
  readonly embedded = input(false);
  /** Preselected; saving it again is blocked because nothing would change. */
  readonly currentRole = input<Role>();
  /** Shown under the panel title so the admin sees whose role is changing. */
  readonly userName = input<string>();
  readonly saved = output<Role>();
  readonly cancelled = output();

  protected readonly allRoles = computed(() => this.permissions.assignableRoles());
  protected readonly roleOptions = computed<GenericRadioOption[]>(() =>
    this.allRoles().map(role => ({ value: role, label: this.roleLabel.transform(role) })),
  );
  protected readonly selectedRole = linkedSignal<Role | null>(() => this.currentRole() ?? null);
  protected readonly unchanged = computed(
    () => this.selectedRole() === null || this.selectedRole() === this.currentRole(),
  );
  protected readonly loading = signal(false);
  /** Builds the banner text; read inside `errorMessage` so it follows the language. */
  private readonly errorSource = signal<(() => string) | null>(null);
  protected readonly errorMessage = computed(() => this.errorSource()?.() ?? null);

  selectRole(role: Role): void {
    this.selectedRole.set(role);
  }

  /** Keeps only a role this session can assign; the radios never offer any other. */
  protected onRoleChange(value: string | undefined): void {
    const role = this.allRoles().find(candidate => candidate === value);
    if (role !== undefined) this.selectRole(role);
  }

  submit(): void {
    const role = this.selectedRole();
    if (role === null || this.loading()) return;
    this.loading.set(true);
    this.errorSource.set(null);

    this.adminService.changeRole(this.id(), { role }).subscribe({
      next: () => {
        this.loading.set(false);
        this.toast.success(this.i18n.t('admin.userRole.updated'));
        if (this.embedded()) {
          this.saved.emit(role);
        } else {
          void this.router.navigateByUrl('/admin/users');
        }
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.errorSource.set(() => userFacingErrorMessage(error, ROLE_ERROR_COPY, this.i18n));
      },
    });
  }
}
