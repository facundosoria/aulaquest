package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

/**
 * El alumno pertenece a varias comisiones y no eligió ninguna (HU-44, T-44.2).
 * El 400 lleva sus comisiones en {@code available_groups} para que el frontend
 * arme el selector sin otra llamada. Es el único error que expone membresías,
 * y solo las del propio alumno.
 */
public class GroupSelectionRequiredException extends ApiException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea el error con las comisiones entre las que hay que elegir.
     * @param availableGroups comisiones del alumno
     */
    public GroupSelectionRequiredException(List<CourseGroup> availableGroups) {
        super(HttpStatus.BAD_REQUEST, "group.selection-required");
        getBody().setProperty("available_groups", availableGroups.stream()
                .map(group -> Map.of("id", group.id(), "name", group.name()))
                .toList());
    }
}
