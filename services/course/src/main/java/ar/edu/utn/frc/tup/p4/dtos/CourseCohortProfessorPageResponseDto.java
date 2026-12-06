package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorResponseDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseCohortProfessorPageResponseDto
 */

@JsonTypeName("CourseCohortProfessorPageResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseCohortProfessorPageResponseDto {

  @JsonProperty("content")
  @Valid
  private List<CourseCohortProfessorResponseDto> content = null;

  @JsonProperty("page")
  private Integer page;

  @JsonProperty("size")
  private Integer size;

  @JsonProperty("total_elements")
  private Long totalElements;

  @JsonProperty("total_pages")
  private Integer totalPages;

  public CourseCohortProfessorPageResponseDto content(List<CourseCohortProfessorResponseDto> content) {
    this.content = content;
    return this;
  }

  public CourseCohortProfessorPageResponseDto addContentItem(CourseCohortProfessorResponseDto contentItem) {
    if (this.content == null) {
      this.content = new ArrayList<>();
    }
    this.content.add(contentItem);
    return this;
  }

  /**
   * Get content
   * @return content
  */
  @Valid 
  @Schema(name = "content", required = false)
  public List<CourseCohortProfessorResponseDto> getContent() {
    return content;
  }

  public void setContent(List<CourseCohortProfessorResponseDto> content) {
    this.content = content;
  }

  public CourseCohortProfessorPageResponseDto page(Integer page) {
    this.page = page;
    return this;
  }

  /**
   * Get page
   * @return page
  */
  
  @Schema(name = "page", required = false)
  public Integer getPage() {
    return page;
  }

  public void setPage(Integer page) {
    this.page = page;
  }

  public CourseCohortProfessorPageResponseDto size(Integer size) {
    this.size = size;
    return this;
  }

  /**
   * Get size
   * @return size
  */
  
  @Schema(name = "size", required = false)
  public Integer getSize() {
    return size;
  }

  public void setSize(Integer size) {
    this.size = size;
  }

  public CourseCohortProfessorPageResponseDto totalElements(Long totalElements) {
    this.totalElements = totalElements;
    return this;
  }

  /**
   * Get totalElements
   * @return totalElements
  */
  
  @Schema(name = "total_elements", required = false)
  public Long getTotalElements() {
    return totalElements;
  }

  public void setTotalElements(Long totalElements) {
    this.totalElements = totalElements;
  }

  public CourseCohortProfessorPageResponseDto totalPages(Integer totalPages) {
    this.totalPages = totalPages;
    return this;
  }

  /**
   * Get totalPages
   * @return totalPages
  */
  
  @Schema(name = "total_pages", required = false)
  public Integer getTotalPages() {
    return totalPages;
  }

  public void setTotalPages(Integer totalPages) {
    this.totalPages = totalPages;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseCohortProfessorPageResponseDto courseCohortProfessorPageResponse = (CourseCohortProfessorPageResponseDto) o;
    return Objects.equals(this.content, courseCohortProfessorPageResponse.content) &&
        Objects.equals(this.page, courseCohortProfessorPageResponse.page) &&
        Objects.equals(this.size, courseCohortProfessorPageResponse.size) &&
        Objects.equals(this.totalElements, courseCohortProfessorPageResponse.totalElements) &&
        Objects.equals(this.totalPages, courseCohortProfessorPageResponse.totalPages);
  }

  @Override
  public int hashCode() {
    return Objects.hash(content, page, size, totalElements, totalPages);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseCohortProfessorPageResponseDto {\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    page: ").append(toIndentedString(page)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
    sb.append("    totalElements: ").append(toIndentedString(totalElements)).append("\n");
    sb.append("    totalPages: ").append(toIndentedString(totalPages)).append("\n");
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

