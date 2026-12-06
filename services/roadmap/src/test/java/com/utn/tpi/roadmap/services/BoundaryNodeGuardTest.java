package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.BoundaryNodeFixtures.group;
import static com.utn.tpi.roadmap.support.BoundaryNodeFixtures.leaf;
import static com.utn.tpi.roadmap.support.BoundaryNodeFixtures.node;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Lo que el inicio y el fin admiten y lo que no (HU-64, T-64.1): alta a mano,
 * cambio de tipo, posición, obligatorio, baja y prerrequisitos.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("BoundaryNodeGuard")
class BoundaryNodeGuardTest {

    @Mock
    private NodeRepository nodes;

    @InjectMocks
    private BoundaryNodeGuard guard;

    @Nested
    @DisplayName("requireCreatable")
    class RequireCreatable {

        @ParameterizedTest(name = "rechaza crear a mano un {0}")
        @EnumSource(value = NodeType.class, names = {"START", "END"})
        void rejectsCreatingAStartOrEndByHand(NodeType type) {
            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved", () -> guard.requireCreatable(type));
        }

        @ParameterizedTest(name = "deja crear un {0}")
        @EnumSource(value = NodeType.class, names = {"START", "END"}, mode = EnumSource.Mode.EXCLUDE)
        void letsTheOtherTypesThrough(NodeType type) {
            assertDoesNotThrow(() -> guard.requireCreatable(type));
        }

        @Test
        void leavesAMissingTypeToTheRequestValidation() {
            assertDoesNotThrow(() -> guard.requireCreatable(null));
        }
    }

    @Nested
    @DisplayName("requireEditable")
    class RequireEditable {

        @Test
        void rejectsTurningAStartIntoAnotherType() {
            NodeEntity start = node(NodeType.START, 0);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved",
                    () -> guard.requireEditable(start, NodeType.CONTENT, null, null));
        }

        @Test
        void rejectsTurningANodeIntoAnEnd() {
            NodeEntity content = node(NodeType.CONTENT, 1);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved",
                    () -> guard.requireEditable(content, NodeType.END, null, null));
        }

        @Test
        void rejectsSwappingTheStartForTheEnd() {
            NodeEntity start = node(NodeType.START, 0);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-reserved",
                    () -> guard.requireEditable(start, NodeType.END, null, null));
        }

        @Test
        void rejectsMarkingAnEndMandatory() {
            NodeEntity end = node(NodeType.END, 0);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-fixed",
                    () -> guard.requireEditable(end, null, true, null));
        }

        @Test
        void rejectsMovingAStartByPatch() {
            NodeEntity start = node(NodeType.START, 0);

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-fixed",
                    () -> guard.requireEditable(start, null, null, 2));
        }

        @Test
        void letsTheStartKeepItsTypeAndStayOptional() {
            NodeEntity start = node(NodeType.START, 0);

            assertDoesNotThrow(() -> guard.requireEditable(start, NodeType.START, false, null));
        }

        @Test
        void letsACommonNodeChangeTypeMoveAndBecomeMandatory() {
            NodeEntity content = node(NodeType.CONTENT, 1);

            assertDoesNotThrow(() -> guard.requireEditable(content, NodeType.EXAM, true, 3));
        }
    }

    @Nested
    @DisplayName("positionFor")
    class PositionFor {

        @Test
        void keepsTheStartWhereItIsWhateverThePutSays() {
            assertThat(guard.positionFor(node(NodeType.START, 0), 5)).isZero();
        }

        @Test
        void movesACommonNodeToThePositionOfThePut() {
            assertThat(guard.positionFor(node(NodeType.CONTENT, 1), 5)).isEqualTo(5);
        }
    }

    @Nested
    @DisplayName("requireNoBoundary")
    class RequireNoBoundary {

        @Test
        void rejectsAStartAsAPrerequisite() {
            when(nodes.findAllById(any())).thenReturn(List.of(node(NodeType.CONTENT, 1), node(NodeType.START, 0)));

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites",
                    () -> guard.requireNoBoundary(UUID.randomUUID(), List.of(UUID.randomUUID())));
        }

        @Test
        void rejectsPrerequisitesOnAnEnd() {
            when(nodes.findAllById(any())).thenReturn(List.of(node(NodeType.END, 0)));

            assertApiError(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites",
                    () -> guard.requireNoBoundary(UUID.randomUUID(), List.of()));
        }

        @Test
        void letsPrerequisitesBetweenCommonNodesThrough() {
            when(nodes.findAllById(any())).thenReturn(List.of(node(NodeType.CONTENT, 1), node(NodeType.EXAM, 2)));

            assertDoesNotThrow(() -> guard.requireNoBoundary(UUID.randomUUID(), List.of(UUID.randomUUID())));
        }
    }

    @Nested
    @DisplayName("elementsOf")
    class ElementsOf {

        @Test
        void readsTheFlatList() {
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();

            assertThat(BoundaryNodeGuard.elementsOf(new RulesRequest(PrerequisiteMode.AND, List.of(first, second))))
                    .containsExactly(first, second);
        }

        @Test
        void readsEveryLeafOfANestedTree() {
            UUID a = UUID.randomUUID();
            UUID b = UUID.randomUUID();
            UUID c = UUID.randomUUID();
            RulesRequest request = new RulesRequest(null, null,
                    group(PrerequisiteMode.AND, leaf(a), group(PrerequisiteMode.OR, leaf(b), leaf(c))));

            assertThat(BoundaryNodeGuard.elementsOf(request)).containsExactlyInAnyOrder(a, b, c);
        }

        @Test
        void isEmptyWithoutListOrTree() {
            assertThat(BoundaryNodeGuard.elementsOf(new RulesRequest(PrerequisiteMode.AND, null, null))).isEmpty();
        }
    }

    private static void assertApiError(HttpStatus status, String messageKey, Executable call) {
        ApiException error = assertThrows(ApiException.class, call);
        assertThat(error.getStatusCode()).isEqualTo(status);
        assertThat(error.getMessageKey()).isEqualTo(messageKey);
    }
}
