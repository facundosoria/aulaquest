import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ViewEncapsulation,
  computed,
  effect,
  inject,
  model,
  output,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { GenericButton, GenericModal } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../a11y/overlay-focus.directive';
import { AuthService } from '../../auth/auth.service';
import { I18nPort, TPipe } from '../../i18n';
import { ToastService } from '../../services/toast.service';
import { UserCapabilitiesService } from '../../services/user-capabilities.service';
import {
  type AvatarModularConfig,
  sanitizeModularConfig,
} from '../../../features/harbor/data-access/avatar-config';
import { AvatarModularService } from '../../../features/harbor/data-access/avatar-modular.service';
import { HarborAvatarHudComponent } from '../../../features/harbor/ui/harbor-avatar-hud/harbor-avatar-hud.component';
import { MentorPreviewComponent } from '../../../features/roadmap/ui/mentor-preview/mentor-preview.component';
import { ProfessorCharacterService } from '../../../features/roadmap/data-access/professor-character/professor-character.service';
import {
  customProfessorLines,
  defaultProfessorGreeting,
  localizedProfessorLines,
} from '../../../features/roadmap/domain/npc/professor-greeting';

/**
 * Rapid-access character editor modal allowing teachers (and authorized users)
 * to customize their avatar look, class, equipment, pets and wandering dialogue from anywhere.
 */
@Component({
  selector: 'app-character-modal',
  standalone: true,
  imports: [
    GenericButton,
    GenericModal,
    HarborAvatarHudComponent,
    MentorPreviewComponent,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  encapsulation: ViewEncapsulation.None,
  styleUrl: './character-modal.component.css',
  template: `
    <generic-modal
      class="character-modal rm-dark"
      [open]="open()"
      (openChange)="handleOpenChange($event)"
      [title]="'navbar.account.character' | t"
      [closeLabel]="'common.actions.close' | t"
      size="lg"
    >
      <div class="character-modal-body">
        <app-harbor-avatar-hud
          class="character-modal-hud"
          [embedded]="true"
          [config]="draft()"
          [showDialogues]="canEditDialogues()"
          [dialogues]="draftDialogues()"
          (dialoguesChange)="updateDialogues($event)"
          (configChange)="updateDraft($event)"
          (categoryFocus)="onCategoryFocus($event)"
          (subtabFocus)="onSubtabFocus($event)"
          (itemHover)="onItemHover($event)"
        >
          @if (open()) {
            <app-mentor-preview
              avatarPreview
              class="character-modal-preview"
              [avatarConfig]="draft()"
              [framing]="1.45"
              [name]="name()"
              [transparent]="true"
            />
          }
        </app-harbor-avatar-hud>
        <div class="character-modal-footer">
          @if (applied()) {
            <span class="character-modal-applied" role="status" aria-live="polite">
              {{ 'worldMenu.avatarApplied' | t }}
            </span>
          }
          <generic-button
            [variant]="'secondary'"
            (click)="close()"
            [attr.aria-label]="'common.actions.cancel' | t"
          >
            {{ 'common.actions.cancel' | t }}
          </generic-button>
          <generic-button
            [variant]="'primary'"
            [disabled]="!dirty()"
            (click)="save()"
            [attr.aria-label]="'worldMenu.saveAvatar' | t"
          >
            {{ 'worldMenu.saveAvatar' | t }}
          </generic-button>
        </div>
      </div>
    </generic-modal>
  `,
})
export class CharacterModalComponent {
  readonly open = model(false);
  readonly avatarChanged = output<void>();

  protected readonly avatars = inject(AvatarModularService);
  protected readonly professorCharacter = inject(ProfessorCharacterService);
  private readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly capabilities = inject(UserCapabilitiesService, { optional: true });

  protected readonly canEditDialogues = computed(() => {
    if (this.capabilities?.has('roadmap.mentor.write')) return true;
    const role = (this.auth.currentUser()?.role ?? '').replace(/^ROLE_/, '').toUpperCase();
    return ['PROFESSOR', 'GESTOR', 'ADMIN'].includes(role);
  });

  protected readonly name = computed(() => {
    const user = this.auth.currentUser();
    return user ? `${user.firstName ?? ''} ${user.lastName ?? ''}`.trim() : '';
  });

  protected readonly draft = signal<AvatarModularConfig>(
    sanitizeModularConfig(this.avatars.read()),
  );
  protected readonly saved = signal<AvatarModularConfig>(this.draft());
  protected readonly draftDialogues = signal<string[]>([]);
  protected readonly savedDialogues = signal<string[]>([]);
  protected readonly loaded = signal(false);
  protected readonly applied = signal(false);

  readonly dirty = computed(() => {
    const avatarChanged = JSON.stringify(this.saved()) !== JSON.stringify(this.draft());
    const dialoguesChanged =
      this.canEditDialogues() &&
      JSON.stringify(this.savedDialogues()) !== JSON.stringify(this.draftDialogues());
    return avatarChanged || dialoguesChanged;
  });

  constructor() {
    effect(() => {
      if (this.open()) {
        this.applied.set(false);
        this.avatars.preloadEditorAssets?.();
        void this.loadCharacter();
      }
    });
  }

  private async loadCharacter(): Promise<void> {
    try {
      await this.avatars.load();
      if (this.destroyRef.destroyed) return;
      const localConfig = sanitizeModularConfig(this.avatars.read());
      this.saved.set(localConfig);
      if (!this.dirty()) {
        this.draft.set(localConfig);
      }

      if (this.canEditDialogues()) {
        const defaultFirstLine = this.getDefaultGreeting();
        const profData = await firstValueFrom(this.professorCharacter.getMyCharacter()).catch(
          () => null,
        );
        if (this.destroyRef.destroyed) return;

        if (profData) {
          if (profData.avatar) {
            const remoteConfig = sanitizeModularConfig(profData.avatar);
            this.saved.set(remoteConfig);
            if (!this.dirty()) {
              this.draft.set(remoteConfig);
            }
          }
          // A default greeting stored translated by an older version shows in today's language.
          const dialogues = localizedProfessorLines(this.i18n, profData.dialogues, this.name());
          this.savedDialogues.set([...dialogues]);
          if (!this.dirty()) {
            this.draftDialogues.set([...dialogues]);
          }
        } else {
          this.savedDialogues.set([defaultFirstLine]);
          if (!this.dirty()) {
            this.draftDialogues.set([defaultFirstLine]);
          }
        }
      } else {
        this.savedDialogues.set([]);
        this.draftDialogues.set([]);
      }
      this.loaded.set(true);
    } catch {
      if (!this.destroyRef.destroyed) this.loaded.set(true);
    }
  }

  protected updateDraft(config: AvatarModularConfig): void {
    this.draft.set(sanitizeModularConfig(config));
    this.applied.set(false);
  }

  protected onCategoryFocus(category: string): void {
    this.avatars.preloadCategory?.(category);
  }

  protected onSubtabFocus(subtab: string): void {
    this.avatars.preloadSubtab?.(subtab);
  }

  protected onItemHover(event: { subtab: string; value: string }): void {
    this.avatars.preloadSingleItem?.(event.subtab, event.value);
  }

  protected updateDialogues(dialogues: string[]): void {
    this.draftDialogues.set(dialogues);
    this.applied.set(false);
  }

  private getDefaultGreeting(): string {
    return defaultProfessorGreeting(this.i18n, this.name());
  }

  save(): void {
    if (!this.dirty()) return;
    const config = this.avatars.save(this.draft());
    this.draft.set(config);
    this.saved.set(config);
    this.avatars.flush();
    this.avatarChanged.emit();

    if (!this.canEditDialogues()) {
      this.applied.set(true);
      return;
    }

    // The default greeting is never stored: with no lines of their own the professor saves an
    // empty list, and the greeting is translated whenever it is shown (here and on the map).
    const dialoguesToSave = customProfessorLines(
      this.draftDialogues().map(d => d.trim()),
      this.name(),
    );
    const shown = localizedProfessorLines(this.i18n, dialoguesToSave, this.name());
    this.draftDialogues.set(shown);

    this.professorCharacter.saveMyCharacter(config, dialoguesToSave).subscribe({
      next: () => {
        this.savedDialogues.set([...shown]);
        this.applied.set(true);
      },
      error: () => {
        this.toast.error(
          this.i18n.t('courses.harbor.hud.saveFailed') ??
            this.i18n.t('common.errors.generic') ??
            // i18n-exempt: fallback toast error
            'Error al guardar',
        );
      },
    });
  }

  handleOpenChange(isOpen: boolean): void {
    if (!isOpen) {
      this.close();
    } else {
      this.open.set(true);
    }
  }

  close(): void {
    this.open.set(false);
    this.draft.set(this.saved());
    this.draftDialogues.set([...this.savedDialogues()]);
    this.applied.set(false);
  }
}
