import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericModal,
  GenericOptionCards,
  GenericSelect,
  type GenericOptionCard,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { Section } from '../../data-access/roadmap/roadmap.models';

/** What the chooser can start: the same actions as the simple view, plus a whole section. */
export type CreateKind = 'resource' | 'repository' | 'challenge' | 'subsection' | 'section';

export interface CreateChoice {
  readonly kind: CreateKind;
  /** Destination section; empty only for `section`. */
  readonly sectionId: string;
}

const KINDS: readonly {
  kind: CreateKind;
  icon: GenericOptionCard['icon'];
  titleKey: string;
  hintKey: string;
}[] = [
  {
    kind: 'resource',
    icon: 'book',
    titleKey: 'courses.contentActions.resource',
    hintKey: 'graphEditor.create.kind.resource.hint',
  },
  {
    kind: 'repository',
    icon: 'github',
    titleKey: 'courses.contentActions.repository',
    hintKey: 'graphEditor.create.kind.repository.hint',
  },
  {
    kind: 'challenge',
    icon: 'swords',
    titleKey: 'courses.contentActions.challenge',
    hintKey: 'graphEditor.create.kind.challenge.hint',
  },
  {
    kind: 'subsection',
    icon: 'folder',
    titleKey: 'courses.contentActions.subsection',
    hintKey: 'graphEditor.create.kind.subsection.hint',
  },
  {
    kind: 'section',
    icon: 'map',
    titleKey: 'graphEditor.create.kind.section.title',
    hintKey: 'graphEditor.create.kind.section.hint',
  },
];

/**
 * First step of every creation entry point («+ Nuevo», frame «+», node «+», drop on empty space):
 * what to create and, for everything but a section, where. The shared editor drawer opens next.
 */
@Component({
  selector: 'app-create-type-chooser',
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericOptionCards,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './create-type-chooser.component.html',
  styleUrl: './create-type-chooser.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreateTypeChooserComponent {
  private readonly i18n = inject(I18nPort);

  readonly sections = input.required<readonly Section[]>();
  readonly initialSectionId = input('');
  readonly allowSectionCreation = input(true);

  readonly chosen = output<CreateChoice>();
  readonly cancelled = output<void>();

  protected readonly kind = linkedSignal<string | undefined>(() => 'resource');
  protected readonly sectionId = linkedSignal(
    () => this.initialSectionId() || this.places()[0]?.value || '',
  );

  protected readonly options = computed<GenericOptionCard[]>(() => {
    this.i18n.lang();
    return KINDS.filter(item => item.kind !== 'section' || this.allowSectionCreation()).map(
      item => ({
        value: item.kind,
        icon: item.icon,
        title: this.i18n.t(item.titleKey),
        description: this.i18n.t(item.hintKey),
      }),
    );
  });

  /** Every section and subsection, indented by depth. */
  protected readonly places = computed<GenericSelectOption[]>(() => {
    const flatten = (sections: readonly Section[], depth: number): GenericSelectOption[] =>
      sections.flatMap(section => [
        { value: section.id, label: `${'  '.repeat(depth)}${section.name}` },
        ...flatten(section.subsections ?? [], depth + 1),
      ]);
    return flatten(this.sections(), 0);
  });

  protected readonly needsSection = computed(() => this.kind() !== 'section');
  protected readonly canContinue = computed(() => !this.needsSection() || !!this.sectionId());

  protected confirm(): void {
    const kind = this.kind() as CreateKind | undefined;
    if (!kind || !this.canContinue()) return;
    this.chosen.emit({ kind, sectionId: kind === 'section' ? '' : this.sectionId() });
  }
}
