import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericEmptyState,
  GenericInput,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { resetOnOrganizationScopeChange } from '../../../../core/organization/organization-scope-reset';
import { ApiError } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { HelpHintBesideTitleDirective } from '../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ToastService } from '../../../../core/services/toast.service';
import { latched } from '../../data-access/latched-permission';
import { AllowedDomainListComponent } from '../../ui/allowed-domain-list/allowed-domain-list.component';
import { parseAllowedEmailDomains } from '../../data-access/organization-domains.models';
import { OrganizationDomainsService } from '../../data-access/organization-domains.service';

/** Users accepts at most 100 allowed domains. */
const DOMAINS_MAX_COUNT = 100;

interface DomainFieldIssue {
  readonly field: string;
  readonly code: string;
}

function domainFieldIssues(error: unknown): DomainFieldIssue[] {
  let body: unknown = null;
  if (error instanceof ApiError) body = error.problem;
  else if (error instanceof HttpErrorResponse) body = error.error;

  const items = (body as { errors?: unknown } | null)?.errors;
  if (!Array.isArray(items)) return [];

  return items.flatMap((item: unknown) => {
    if (typeof item !== 'object' || item === null) return [];
    const issue = item as { field?: unknown; code?: unknown };
    if (typeof issue.field !== 'string') return [];
    return [
      {
        field: issue.field
          .replace(/\[\d*\]/g, '')
          .replace(/[_-]/g, '')
          .toLowerCase(),
        code: typeof issue.code === 'string' ? issue.code : 'invalid',
      },
    ];
  });
}

/**
 * Edits the active organization's email-domain policy (saved in the Backoffice; an empty list
 * means no restriction). Adding a domain or removing one saves at once: the policy only applies
 * to new accounts and invitations, so nothing existing changes.
 */
@Component({
  selector: 'app-organization-domains-page',
  standalone: true,
  imports: [
    AllowedDomainListComponent,
    GenericBadge,
    GenericButton,
    GenericEmptyState,
    GenericInput,
    GenericSkeleton,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './organization-domains-page.component.html',
  styleUrl: './organization-domains-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OrganizationDomainsPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly domainsService = inject(OrganizationDomainsService);
  private readonly toast = inject(ToastService);

  protected readonly canRead = latched(() => this.permissions.can('readOrganizationEmailDomains'));
  protected readonly canWrite = latched(() =>
    this.permissions.can('manageOrganizationEmailDomains'),
  );
  protected readonly organizationDomains = this.domainsService.currentOrganization();

  readonly domainInput = signal('');
  readonly saving = signal(false);

  /** Another organization or account: nothing typed for the previous one survives. */
  private readonly dropPreviousScope = resetOnOrganizationScopeChange(() => {
    this.domainInput.set('');
    this.touchedFields.set([]);
    this.saving.set(false);
  });

  protected readonly domains = computed(
    () => this.organizationDomains.value()?.allowedEmailDomains ?? [],
  );

  private readonly touchedFields = signal<readonly string[]>([]);

  /** A field reports its error once it was left, or after the first save attempt. */
  protected shows(field: string): boolean {
    return this.touchedFields().includes(field);
  }

  protected touch(field: string): void {
    if (!this.touchedFields().includes(field)) this.touchedFields.update(list => [...list, field]);
  }

  protected readonly domainInputError = computed(() =>
    parseAllowedEmailDomains(this.domainInput()).invalid.length > 0
      ? this.i18n.t('organization.domains.errors.invalid')
      : '',
  );

  constructor() {
    // The settings are read once, early; a failed first read would otherwise stay on screen until
    // "Reintentar". Opening the tab reads them again, so it shows fresh data.
    this.organizationDomains.reload();
  }

  protected retry(): void {
    this.organizationDomains.reload();
  }

  protected submit(event: Event): void {
    event.preventDefault();
    this.addDomains();
  }

  protected addDomains(): void {
    if (!this.canWrite() || this.saving()) return;
    this.touch('allowedEmailDomains');
    const parsed = parseAllowedEmailDomains(this.domainInput());
    if (parsed.invalid.length > 0) {
      this.toast.error(this.i18n.t('organization.domains.errors.invalid'));
      return;
    }
    if (parsed.domains.length === 0) {
      this.toast.error(this.i18n.t('organization.domains.errors.required'));
      return;
    }
    const current = this.domains();
    const fresh = parsed.domains.filter(domain => !current.includes(domain));
    if (fresh.length === 0) {
      this.toast.info(this.i18n.t('organization.domains.alreadyAdded'));
      this.domainInput.set('');
      return;
    }
    if (current.length + fresh.length > DOMAINS_MAX_COUNT) {
      this.toast.error(this.i18n.t('organization.domains.errors.tooMany'));
      return;
    }
    this.save([...current, ...fresh], () => {
      this.domainInput.set('');
      this.toast.success(
        this.i18n.t(
          fresh.length === 1 ? 'organization.domains.addedOne' : 'organization.domains.addedMany',
          { count: fresh.length },
        ),
      );
    });
  }

  protected removeDomain(domain: string): void {
    if (!this.canWrite() || this.saving()) return;
    this.save(
      this.domains().filter(current => current !== domain),
      () => this.toast.success(this.i18n.t('organization.domains.removed', { domain })),
    );
  }

  private save(domains: readonly string[], done: () => void): void {
    this.saving.set(true);
    this.domainsService.updateCurrentOrganization(domains).subscribe({
      next: () => {
        this.saving.set(false);
        this.organizationDomains.reload();
        done();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        const issues = domainFieldIssues(error).filter(issue =>
          ['domains', 'alloweddomains', 'allowedemaildomains'].includes(issue.field),
        );
        this.toast.error(
          this.i18n.t(
            issues.length > 0
              ? this.validationMessageKey(issues[0].code)
              : 'organization.domains.saveError',
          ),
        );
      },
    });
  }

  private validationMessageKey(code: string): string {
    switch (code) {
      case 'VALIDATION_REQUIRED':
        return 'organization.domains.errors.required';
      case 'VALIDATION_TOO_LONG':
      case 'VALIDATION_INVALID_FORMAT':
      case 'VALIDATION_INVALID':
        return 'organization.domains.errors.invalid';
      default:
        return 'organization.domains.errors.server';
    }
  }
}
