package ar.edu.utn.frc.tup.p4.community.forums.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.forums.domain.ForumFields;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.CreateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ReorderForumsRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.UpdateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.repositories.ForumRepository;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ForumServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal TEACHER = GatewayPrincipal.person(USER_ID, Set.of("TEACHER"));

    private ForumRepository repository;
    private CohortPermissionService permissions;
    private CohortCommunityService communities;
    private PlatformTransactionManager transactionManager;
    private ForumService service;

    @BeforeEach
    void setUp() {
        repository = mock(ForumRepository.class);
        permissions = mock(CohortPermissionService.class);
        communities = mock(CohortCommunityService.class);
        transactionManager = mock(PlatformTransactionManager.class);

        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());

        service = new ForumService(repository, permissions, communities, transactionManager);
    }

    private ForumResponse sampleForum(final String title, final int order, final boolean archived) {
        return new ForumResponse(FORUM_ID, COHORT_ID, title, "Descripcion", order, true, archived, USER_ID, Instant.now());
    }

    // --- CREATE ---

    @Test
    @DisplayName("create sin display_order agrega el foro despues del ultimo (siguiente orden de la cohorte)")
    void createWithoutDisplayOrderAppendsAfterTheLastForum() {
        final ForumFields stored = createWith(new CreateForumRequest("Nuevo", "Desc", null), 4);

        assertThat(stored.displayOrder()).isEqualTo(4);
        assertThat(stored.title()).isEqualTo("Nuevo");
        assertThat(stored.archived()).isFalse();
        verify(repository).nextDisplayOrder(COHORT_ID);
    }

    @Test
    @DisplayName("create sin display_order en una cohorte sin foros usa 0")
    void createWithoutDisplayOrderInEmptyCohortUsesZero() {
        final ForumFields stored = createWith(new CreateForumRequest("Primero", null, null), 0);

        assertThat(stored.displayOrder()).isZero();
    }

    @Test
    @DisplayName("create conserva el display_order explicito y no consulta el siguiente orden")
    void createKeepsExplicitDisplayOrder() {
        final ForumFields stored = createWith(new CreateForumRequest("Fijo", null, 2), 9);

        assertThat(stored.displayOrder()).isEqualTo(2);
        verify(repository, never()).nextDisplayOrder(any());
    }

    @Test
    @DisplayName("create conserva el display_order explicito 0")
    void createKeepsExplicitZeroDisplayOrder() {
        final ForumFields stored = createWith(new CreateForumRequest("Cero", null, 0), 9);

        assertThat(stored.displayOrder()).isZero();
        verify(repository, never()).nextDisplayOrder(any());
    }

    @Test
    @DisplayName("create con 49 foros en la cohorte inserta el numero 50")
    void createWithOneSlotLeftInsertsTheFiftiethForum() {
        when(repository.countByCohort(COHORT_ID)).thenReturn(ForumService.MAX_FORUMS_PER_COHORT - 1);

        final ForumFields stored = createWith(new CreateForumRequest("Ultimo", null, null), 49);

        assertThat(stored.title()).isEqualTo("Ultimo");
        verify(repository).lockCommunityExclusively(COHORT_ID);
        verify(repository, never()).lockCommunity(any());
    }

    @Test
    @DisplayName("create con 50 foros responde 409 forum-limit-reached con params.max y no inserta")
    void createAtTheLimitIsRefusedAndNothingIsInserted() {
        arrangeCreatable(ForumService.MAX_FORUMS_PER_COHORT);

        assertThatThrownBy(() -> service.create(COHORT_ID, new CreateForumRequest("Sobra", null, null), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getType()).isEqualTo(ErrorTypes.FORUM_LIMIT_REACHED);
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getCode()).isEqualTo(ErrorCode.COMMUNITY_FORUM_LIMIT_REACHED);
                    assertThat(e.getParams()).containsExactly(Map.entry("max", 50));
                });

        verify(repository, never()).nextDisplayOrder(any());
        verify(repository, never()).insert(any(), any(), any());
    }

    @Test
    @DisplayName("create con display_order explicito tambien respeta el limite")
    void createWithExplicitDisplayOrderAtTheLimitIsRefused() {
        arrangeCreatable(ForumService.MAX_FORUMS_PER_COHORT);

        assertThatThrownBy(() -> service.create(COHORT_ID, new CreateForumRequest("Fijo", null, 3), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.FORUM_LIMIT_REACHED));

        verify(repository, never()).insert(any(), any(), any());
    }

    @Test
    @DisplayName("create usa el conteo total de la cohorte (archivados incluidos, ver ForumRepositoryIT) sin otro filtro")
    void createComparesTheTotalCohortCountWithTheLimit() {
        arrangeCreatable(ForumService.MAX_FORUMS_PER_COHORT + 1);

        assertThatThrownBy(() -> service.create(COHORT_ID, new CreateForumRequest("Otro", null, null), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.FORUM_LIMIT_REACHED));

        verify(repository).countByCohort(COHORT_ID);
        verify(repository, never()).insert(any(), any(), any());
    }

    @Test
    @DisplayName("create en una comunidad READ_ONLY responde 409 de solo lectura antes de contar")
    void createInReadOnlyCommunityIsRefusedBeforeCounting() {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunityExclusively(COHORT_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.create(COHORT_ID, new CreateForumRequest("Nuevo", null, null), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(repository, never()).countByCohort(any());
        verify(repository, never()).insert(any(), any(), any());
    }

    @Test
    @DisplayName("create lanza 404 si la cohorte no tiene comunidad, antes de contar")
    void createThrowsNotFoundWithoutCommunity() {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunityExclusively(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(COHORT_ID, new CreateForumRequest("Nuevo", null, null), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(repository, never()).countByCohort(any());
    }

    // --- REORDER ---

    @Test
    @DisplayName("reorder escribe el orden recibido y devuelve los foros releidos")
    void reorderWritesTheGivenOrderAndReturnsTheReadBackList() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        final UUID third = UUID.randomUUID();
        arrangeReorderable(CommunityRole.PROFESSOR, List.of(first, second, third));
        final List<ForumResponse> reread = List.of(sampleForum("C", 0, false), sampleForum("A", 1, true));
        when(repository.findByCohort(COHORT_ID)).thenReturn(reread);

        final List<ForumResponse> result = service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(third, first, second)), TEACHER);

        assertThat(result).isSameAs(reread);
        verify(repository).updateDisplayOrders(COHORT_ID, List.of(third, first, second));
    }

    @Test
    @DisplayName("reorder rechaza a un rol sin permiso de escritura de foros antes de abrir la transaccion")
    void reorderRejectsRoleWithoutForumWriteAccess() {
        final UUID forum = UUID.randomUUID();
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.reorder(COHORT_ID, new ReorderForumsRequest(List.of(forum)), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED));

        verify(transactionManager, never()).getTransaction(any());
        verify(repository, never()).lockCommunity(any());
        verify(repository, never()).lockForumsOfCohort(any());
        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    @Test
    @DisplayName("reorder responde 422 y no escribe si el orden repite un foro")
    void reorderRejectsDuplicatedForumIds() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        arrangeReorderable(CommunityRole.PROFESSOR, List.of(first, second));

        assertThatThrownBy(() -> service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(first, second, first)), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    @Test
    @DisplayName("reorder responde 422 y no escribe si falta un foro de la cohorte (archivado incluido)")
    void reorderRejectsMissingForumIds() {
        final UUID first = UUID.randomUUID();
        final UUID archived = UUID.randomUUID();
        arrangeReorderable(CommunityRole.PROFESSOR, List.of(first, archived));

        assertThatThrownBy(() -> service.reorder(COHORT_ID, new ReorderForumsRequest(List.of(first)), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    @Test
    @DisplayName("reorder responde 422 y no escribe si incluye un foro de otra cohorte o inexistente")
    void reorderRejectsForeignOrUnknownForumIds() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        arrangeReorderable(CommunityRole.PROFESSOR, List.of(first, second));

        assertThatThrownBy(() -> service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(first, UUID.randomUUID())), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));
        assertThatThrownBy(() -> service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(first, second, UUID.randomUUID())), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED));

        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    @Test
    @DisplayName("reorder responde 409 de solo lectura sin bloquear foros si la comunidad esta en READ_ONLY")
    void reorderRefusesReadOnlyCommunity() {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(UUID.randomUUID())), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(repository, never()).lockForumsOfCohort(any());
        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    @Test
    @DisplayName("reorder lanza 404 si la cohorte no tiene comunidad")
    void reorderThrowsNotFoundWithoutCommunity() {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reorder(COHORT_ID,
                new ReorderForumsRequest(List.of(UUID.randomUUID())), TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(repository, never()).updateDisplayOrders(any(), any());
    }

    // --- UPDATE ---

    @Test
    @DisplayName("update lanza 404 si el foro desaparece durante el bloqueo transaccional")
    void updateThrowsNotFoundWhenForumDisappearsUnderLock() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.empty());

        final UpdateForumRequest request = new UpdateForumRequest("Nuevo Titulo", null, null, null);

        assertThatThrownBy(() -> service.update(FORUM_ID, request, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(repository, never()).update(any(), any());
    }

    @Test
    @DisplayName("update combina campos parciales preservando los valores existentes nulos en el request")
    void updateMergesPartialFieldsCorrectly() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));

        final ForumResponse current = new ForumResponse(
                FORUM_ID, COHORT_ID, "Titulo Original", "Desc Original", 5, true, false, USER_ID, Instant.now());
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(current));

        final UpdateForumRequest request = new UpdateForumRequest(null, "Nueva Desc", null, true);
        final ForumResponse updated = new ForumResponse(
                FORUM_ID, COHORT_ID, "Titulo Original", "Nueva Desc", 5, true, true, USER_ID, Instant.now());
        when(repository.update(eq(FORUM_ID), any(ForumFields.class))).thenReturn(updated);

        final ForumResponse result = service.update(FORUM_ID, request, TEACHER);

        assertThat(result.isArchived()).isTrue();
        assertThat(result.description()).isEqualTo("Nueva Desc");

        final ArgumentCaptor<ForumFields> fieldsCaptor = ArgumentCaptor.forClass(ForumFields.class);
        verify(repository).update(eq(FORUM_ID), fieldsCaptor.capture());
        final ForumFields merged = fieldsCaptor.getValue();
        assertThat(merged.title()).isEqualTo("Titulo Original");
        assertThat(merged.description()).isEqualTo("Nueva Desc");
        assertThat(merged.displayOrder()).isEqualTo(5);
        assertThat(merged.archived()).isTrue();
    }

    @Test
    @DisplayName("update conserva la descripcion actual cuando el request la omite (null)")
    void updateKeepsDescriptionWhenRequestDescriptionIsNull() {
        final ForumFields merged = updateWith(new UpdateForumRequest("Otro Titulo", null, null, null));

        assertThat(merged.description()).isEqualTo("Desc Original");
        assertThat(merged.title()).isEqualTo("Otro Titulo");
    }

    @Test
    @DisplayName("update limpia la descripcion (queda null) cuando el request la envia vacia")
    void updateClearsDescriptionWhenRequestDescriptionIsEmpty() {
        final ForumFields merged = updateWith(new UpdateForumRequest(null, "", null, null));

        assertThat(merged.description()).isNull();
        assertThat(merged.title()).isEqualTo("Titulo Original");
    }

    @Test
    @DisplayName("update limpia la descripcion (queda null) cuando el request la envia en blanco")
    void updateClearsDescriptionWhenRequestDescriptionIsBlank() {
        final ForumFields merged = updateWith(new UpdateForumRequest(null, "   ", null, null));

        assertThat(merged.description()).isNull();
    }

    @Test
    @DisplayName("update conserva el titulo actual cuando el request lo omite (null)")
    void updateKeepsTitleWhenRequestTitleIsNull() {
        final ForumFields merged = updateWith(new UpdateForumRequest(null, "Nueva Desc", 7, null));

        assertThat(merged.title()).isEqualTo("Titulo Original");
        assertThat(merged.displayOrder()).isEqualTo(7);
    }

    @Test
    @DisplayName("update no valida el titulo en blanco: lo persiste tal cual (la validacion vive en el DTO)")
    void updatePersistsBlankTitleAsIs() {
        final ForumFields merged = updateWith(new UpdateForumRequest("  ", null, null, null));

        assertThat(merged.title()).isEqualTo("  ");
    }

    // --- DELETE ---

    @Test
    @DisplayName("delete borra el foro cuando no tiene publicaciones")
    void deleteRemovesForumWithoutPosts() {
        arrangeDeletable(CommunityRole.PROFESSOR);
        when(repository.hasLivePosts(FORUM_ID)).thenReturn(false);

        service.delete(FORUM_ID, TEACHER);

        verify(repository).markDeleted(FORUM_ID);
    }

    @Test
    @DisplayName("delete responde 409 y no borra si el foro tiene publicaciones")
    void deleteRefusesForumWithPosts() {
        arrangeDeletable(CommunityRole.PROFESSOR);
        when(repository.hasLivePosts(FORUM_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.CONFLICT));

        verify(repository, never()).markDeleted(any());
    }

    @Test
    @DisplayName("delete lanza 404 si el foro no existe, sin resolver el rol")
    void deleteThrowsNotFoundForUnknownForum() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(permissions, never()).resolveRole(any(), any());
        verify(repository, never()).markDeleted(any());
    }

    @Test
    @DisplayName("delete lanza 404 si el foro desaparece durante el bloqueo transaccional")
    void deleteThrowsNotFoundWhenForumDisappearsUnderLock() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.NOT_FOUND));

        verify(repository, never()).hasLivePosts(any());
        verify(repository, never()).markDeleted(any());
    }

    @Test
    @DisplayName("delete rechaza a un rol sin permiso de escritura de foros antes de abrir la transaccion")
    void deleteRejectsRoleWithoutForumWriteAccess() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.ACCESS_DENIED));

        verify(repository, never()).lockCommunity(any());
        verify(repository, never()).markDeleted(any());
    }

    @Test
    @DisplayName("delete responde 409 de solo lectura y no toca el foro si la comunidad esta en READ_ONLY")
    void deleteRefusesReadOnlyCommunity() {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> service.delete(FORUM_ID, TEACHER))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getType()).isEqualTo(ErrorTypes.COMMUNITY_READ_ONLY));

        verify(repository, never()).markDeleted(any());
    }

    private void arrangeDeletable(final CommunityRole role) {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(role);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(sampleForum("General", 0, false)));
    }

    private void arrangeReorderable(final CommunityRole role, final List<UUID> cohortForumIds) {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(role);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForumsOfCohort(COHORT_ID)).thenReturn(cohortForumIds);
    }

    private void arrangeCreatable(final int forumsInCohort) {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunityExclusively(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.countByCohort(COHORT_ID)).thenReturn(forumsInCohort);
    }

    private ForumFields createWith(final CreateForumRequest request, final int nextDisplayOrder) {
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunityExclusively(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.nextDisplayOrder(COHORT_ID)).thenReturn(nextDisplayOrder);
        when(repository.insert(eq(COHORT_ID), any(ForumFields.class), eq(USER_ID)))
                .thenReturn(sampleForum(request.title(), nextDisplayOrder, false));

        service.create(COHORT_ID, request, TEACHER);

        final ArgumentCaptor<ForumFields> fieldsCaptor = ArgumentCaptor.forClass(ForumFields.class);
        verify(repository).insert(eq(COHORT_ID), fieldsCaptor.capture(), eq(USER_ID));
        return fieldsCaptor.getValue();
    }

    private ForumFields updateWith(final UpdateForumRequest request) {
        when(repository.findCohortId(FORUM_ID)).thenReturn(Optional.of(COHORT_ID));
        when(permissions.resolveRole(eq(COHORT_ID), any())).thenReturn(CommunityRole.PROFESSOR);
        when(repository.lockCommunity(COHORT_ID)).thenReturn(Optional.of(false));
        when(repository.lockForum(FORUM_ID)).thenReturn(Optional.of(new ForumResponse(
                FORUM_ID, COHORT_ID, "Titulo Original", "Desc Original", 5, true, false, USER_ID, Instant.now())));
        when(repository.update(eq(FORUM_ID), any(ForumFields.class)))
                .thenReturn(sampleForum("Titulo Original", 5, false));

        service.update(FORUM_ID, request, TEACHER);

        final ArgumentCaptor<ForumFields> fieldsCaptor = ArgumentCaptor.forClass(ForumFields.class);
        verify(repository).update(eq(FORUM_ID), fieldsCaptor.capture());
        return fieldsCaptor.getValue();
    }
}
