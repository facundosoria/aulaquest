package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseCohortProfessorResponseDto
 */

@JsonTypeName("CourseCohortProfessorResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortProfessorResponseDto {

  @JsonProperty("id")
  private UUID id;

  @JsonProperty("course_cohort_id")
  private UUID courseCohortId;

  @JsonProperty("professor_id")
  private UUID professorId;

  @JsonProperty("rol")
  private CohortProfessorRoleDto rol;

  @JsonProperty("activo")
  private Boolean activo;

  @JsonProperty("created_at")
  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
  private OffsetDateTime createdAt;

  public CourseCohortProfessorResponseDto id(UUID id) {
    this.id = id;
    return this;
  }

  /**
   * Get id
   * @return id
  */
  @Valid 
  @Schema(name = "id", required = false)
  public UUID getId() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  public CourseCohortProfessorResponseDto courseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
    return this;
  }

  /**
   * Get courseCohortId
   * @return courseCohortId
  */
  @Valid 
  @Schema(name = "course_cohort_id", required = false)
  public UUID getCourseCohortId() {
    return courseCohortId;
  }

  public void setCourseCohortId(UUID courseCohortId) {
    this.courseCohortId = courseCohortId;
  }

  public CourseCohortProfessorResponseDto professorId(UUID professorId) {
    this.professorId = professorId;
    return this;
  }

  /**
   * Get professorId
   * @return professorId
  */
  @Valid 
  @Schema(name = "professor_id", required = false)
  public UUID getProfessorId() {
    return professorId;
  }

  public void setProfessorId(UUID professorId) {
    this.professorId = professorId;
  }

  public CourseCohortProfessorResponseDto rol(CohortProfessorRoleDto rol) {
    this.rol = rol;
    return this;
  }

  /**
   * Get rol
   * @return rol
  */
  @Valid 
  @Schema(name = "rol", required = false)
  public CohortProfessorRoleDto getRol() {
    return rol;
  }

  public void setRol(CohortProfessorRoleDto rol) {
    this.rol = rol;
  }

  public CourseCohortProfessorResponseDto activo(Boolean activo) {
    this.activo = activo;
    return this;
  }

  /**
   * Get activo
   * @return activo
  */
  
  @Schema(name = "activo", required = false)
  public Boolean getActivo() {
    return activo;
  }

  public void setActivo(Boolean activo) {
    this.activo = activo;
  }

  public CourseCohortProfessorResponseDto createdAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
    return this;
  }

  /**
   * Get createdAt
   * @return createdAt
  */
  @Valid 
  @Schema(name = "created_at", required = false)
  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(OffsetDateTime createdAt) {
    this.createdAt = createdAt;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortProfessorResponseDto courseCohortProfessorResponse = (CourseCohortProfessorResponseDto) o;
    return Objects.equals(this.id, courseCohortProfessorResponse.id) &&
        Objects.equals(this.courseCohortId, courseCohortProfessorResponse.courseCohortId) &&
        Objects.equals(this.professorId, courseCohortProfessorResponse.professorId) &&
        Objects.equals(this.rol, courseCohortProfessorResponse.rol) &&
        Objects.equals(this.activo, courseCohortProfessorResponse.activo) &&
        Objects.equals(this.createdAt, courseCohortProfessorResponse.createdAt);
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, courseCohortId, professorId, rol, activo, createdAt);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortProfessorResponseDto {\n");
    sb.append("    id: ").append(toIndentedString(id)).append("\n");
    sb.append("    courseCohortId: ").append(toIndentedString(courseCohortId)).append("\n");
    sb.append("    professorId: ").append(toIndentedString(professorId)).append("\n");
    sb.append("    rol: ").append(toIndentedString(rol)).append("\n");
    sb.append("    activo: ").append(toIndentedString(activo)).append("\n");
    sb.append("    createdAt: ").append(toIndentedString(createdAt)).append("\n");
    sb.append("}");
    return sb.toString();
  }

  /**
   * Convert the given object to string with each line indented by 4 spaces
   * (except the first line).
   */
  private String toIndentedString(Object o) {
    if (o == null) {
      return "null";
    }
    return o.toString().replace("\n", "\n    ");
  }
}

