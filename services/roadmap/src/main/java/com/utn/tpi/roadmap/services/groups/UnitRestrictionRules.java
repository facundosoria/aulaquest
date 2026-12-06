package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Acceso de un alumno a una unidad de Courses por sus condiciones
 * {@code GROUP} y {@code DATE} (acta T-10.1 §4 y §3.6): {@code ALL} exige
 * todas, {@code ANY} alcanza con una. Una unidad sin condiciones es general;
 * un incumplimiento {@code DATE} informa {@code DATE_RESTRICTED}.
 */
public final class UnitRestrictionRules {

    private UnitRestrictionRules() {
    }

    /**
     * Evaluación pura de la restricción de un objetivo.
     * @param restriction restricción de la sección o actividad
     * @param studentGroupIds comisiones del alumno, resueltas solo si se necesitan
     * @param now instante de evaluación en la zona de Courses
     * @return el acceso al objetivo
     */
    public static UnitAccess evaluate(SectionGroupRestriction restriction,
                                      Supplier<Set<UUID>> studentGroupIds, LocalDateTime now) {
        List<Boolean> groups = new ArrayList<>();
        if (restriction.restrictsByGroup()) {
            Set<UUID> ids = studentGroupIds.get();
            groups.add(restriction.groupIds().stream().anyMatch(ids::contains));
        }
        List<Boolean> dates = new ArrayList<>();
        for (DateWindow window : restriction.dateWindows()) {
            dates.add(window.satisfiedAt(now));
        }
        List<Boolean> all = new ArrayList<>(groups.size() + dates.size());
        all.addAll(groups);
        all.addAll(dates);
        if (all.isEmpty()) {
            return UnitAccess.ALLOWED;
        }
        boolean satisfied = restriction.operator() == Operator.ANY
                ? all.stream().anyMatch(Boolean.TRUE::equals)
                : all.stream().allMatch(Boolean.TRUE::equals);
        if (satisfied) {
            return UnitAccess.ALLOWED;
        }
        return dates.contains(Boolean.FALSE) ? UnitAccess.DATE_RESTRICTED : UnitAccess.GROUP_RESTRICTED;
    }

}
