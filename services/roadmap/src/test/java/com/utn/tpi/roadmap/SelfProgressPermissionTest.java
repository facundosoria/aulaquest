package com.utn.tpi.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.controllers.BoundaryNodeAdminController;
import com.utn.tpi.roadmap.controllers.GateController;
import com.utn.tpi.roadmap.controllers.GraphAdminController;
import com.utn.tpi.roadmap.controllers.HealthController;
import com.utn.tpi.roadmap.controllers.InventoryController;
import com.utn.tpi.roadmap.controllers.LevelController;
import com.utn.tpi.roadmap.controllers.NodeController;
import com.utn.tpi.roadmap.controllers.ProgressController;
import com.utn.tpi.roadmap.controllers.StudentAvatarController;
import com.utn.tpi.roadmap.controllers.XpHistoryController;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The student self-service and the graph administration endpoints are opened by their permission codes. */
class SelfProgressPermissionTest {

    private static final String SELF = "roadmap.student-progress.read";
    private static final String MAINTENANCE = "roadmap.maintenance.write";

    @Test
    void studentSelfEndpointsRequireTheSelfCode() {
        assertCode(XpHistoryController.class, SELF, "myHistory");
        assertCode(GateController.class, SELF, "myEligibility");
        assertCode(HealthController.class, SELF, "myHealth");
        assertCode(InventoryController.class, SELF, "inventory");
        assertCode(LevelController.class, SELF, "myLevel", "myLevelInRoadmap");
        assertCode(NodeController.class, SELF, "materials", "materialsOfRoadmap");
        assertCode(ProgressController.class, SELF, "readingProgress", "readingProgressInRoadmap");
        assertCode(ProgressController.class, "roadmap.student-progress.write", "markAsRead");
        assertCode(StudentAvatarController.class, "roadmap.avatar.read", "globalAvatar", "avatar", "pet",
                "petGlobal");
        assertCode(StudentAvatarController.class, "roadmap.avatar.write", "saveGlobal", "save");
    }

    @Test
    void graphAdministrationRequiresTheRebuildCode() {
        assertCode(GraphAdminController.class, MAINTENANCE, "rebuild", "reconcile");
        assertCode(BoundaryNodeAdminController.class, MAINTENANCE, "backfill");
    }

    private static void assertCode(Class<?> type, String code, String... methods) {
        for (String name : methods) {
            List<Method> found = Arrays.stream(type.getDeclaredMethods())
                    .filter(method -> method.getName().equals(name)).toList();
            assertThat(found).as(type.getSimpleName() + "." + name).hasSize(1);
            RequirePermission permission = found.get(0).getAnnotation(RequirePermission.class);
            assertThat(permission).as(type.getSimpleName() + "." + name).isNotNull();
            assertThat(permission.value()).isEqualTo(code);
        }
    }
}
