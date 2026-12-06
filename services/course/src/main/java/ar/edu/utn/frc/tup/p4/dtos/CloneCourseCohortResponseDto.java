package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;

/** Response of a cohort clone with exact source-to-clone content identifiers. */
public class CloneCourseCohortResponseDto {

    /** Newly created DRAFT cohort. */
    @JsonProperty("cohort")
    private CourseCohortResponseDto cohort;

    /** Origin section identifier to cloned section identifier. */
    @JsonProperty("section_id_map")
    private Map<String, String> sectionIdMap = new LinkedHashMap<>();

    /** Origin material identifier to cloned material identifier. */
    @JsonProperty("material_id_map")
    private Map<String, String> materialIdMap = new LinkedHashMap<>();

    public CourseCohortResponseDto getCohort() {
        return cohort;
    }

    public void setCohort(CourseCohortResponseDto cohort) {
        this.cohort = cohort;
    }

    public Map<String, String> getSectionIdMap() {
        return sectionIdMap;
    }

    public void setSectionIdMap(Map<String, String> sectionIdMap) {
        this.sectionIdMap = sectionIdMap;
    }

    public Map<String, String> getMaterialIdMap() {
        return materialIdMap;
    }

    public void setMaterialIdMap(Map<String, String> materialIdMap) {
        this.materialIdMap = materialIdMap;
    }
}
