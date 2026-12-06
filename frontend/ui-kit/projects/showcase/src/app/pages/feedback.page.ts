import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericFormSkeleton,
  GenericFormSkeletonLayout,
  GenericPageLoading,
  GenericProgress,
  GenericSegmented,
  GenericSkeleton,
  GenericSpinner,
  GenericStatusIcon,
  GenericStepsSkeleton,
  ToastService,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Avisos y carga. */
import { KitUses } from '../kit-uses';

@Component({
  selector: 'tpi-showcase-feedback',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    KitUses,
    GenericButton,
    GenericCallout,
    GenericFormSkeleton,
    GenericPageLoading,
    GenericProgress,
    GenericSegmented,
    GenericSkeleton,
    GenericSpinner,
    GenericStatusIcon,
    GenericStepsSkeleton,
  ],
  templateUrl: './feedback.page.html',
})
export class FeedbackPage {
  private readonly toast = inject(ToastService);
  readonly formSkeletonLayout = signal<GenericFormSkeletonLayout>('split');
  readonly formLayouts: { value: GenericFormSkeletonLayout; label: string }[] = [
    { value: 'split', label: 'Split' },
    { value: 'form', label: 'Form' },
    { value: 'editor', label: 'Editor' },
    { value: 'source', label: 'Source' },
  ];

  notify(tone: 'danger' | 'info' | 'success' | 'warning'): void {
    const text = {
      danger: 'Estás en zona de riesgo en MSI.',
      info: 'Los cambios se publican al guardar.',
      success: 'La oferta ya está en la vitrina.',
      warning: 'La cursada termina en 7 días.',
    };
    this.toast.show(text[tone], { tone });
  }
}
