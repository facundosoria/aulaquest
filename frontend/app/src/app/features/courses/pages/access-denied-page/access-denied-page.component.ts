import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Shown instead of a Course Cohort page when the authenticated user does not
 * belong to that cohort. Never renders any information about the cohort
 * itself, since a missing cohort and a lack of access are indistinguishable
 * by design (see the backend's membership contract).
 */
@Component({
  selector: 'app-access-denied-page',
  standalone: true,
  imports: [GenericButtonStyle, GenericIcon, RouterLink, TPipe],
  templateUrl: './access-denied-page.component.html',
  styleUrl: './access-denied-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AccessDeniedPageComponent implements AfterViewInit {
  readonly heading = viewChild.required<ElementRef<HTMLHeadingElement>>('heading');

  /**
   * Moves focus to the page heading once rendered, so screen reader and
   * keyboard users are placed on the new content right after the redirect
   * instead of losing their focus position.
   */
  ngAfterViewInit(): void {
    this.heading().nativeElement.focus();
  }
}
