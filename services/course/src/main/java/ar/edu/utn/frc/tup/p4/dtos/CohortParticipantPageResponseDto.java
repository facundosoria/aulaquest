package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantFocusDto;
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
 * CohortParticipantPageResponseDto
 */

@JsonTypeName("CohortParticipantPageResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
public class CohortParticipantPageResponseDto {

  @JsonProperty("content")
  @Valid
  private List<CohortParticipantDto> content = null;

  @JsonProperty("page")
  private Integer page;

  @JsonProperty("size")
  private Integer size;

  @JsonProperty("page_size")
  private Integer pageSize;

  @JsonProperty("total")
  private Long total;

  @JsonProperty("total_elements")
  private Long totalElements;

  @JsonProperty("total_pages")
  private Integer totalPages;

  @JsonProperty("focus")
  private CohortParticipantFocusDto focus;

  public CohortParticipantPageResponseDto content(List<CohortParticipantDto> content) {
    this.content = content;
    return this;
  }

  public CohortParticipantPageResponseDto addContentItem(CohortParticipantDto contentItem) {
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
  public List<CohortParticipantDto> getContent() {
    return content;
  }

  public void setContent(List<CohortParticipantDto> content) {
    this.content = content;
  }

  public CohortParticipantPageResponseDto page(Integer page) {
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

  public CohortParticipantPageResponseDto size(Integer size) {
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

  public CohortParticipantPageResponseDto pageSize(Integer pageSize) {
    this.pageSize = pageSize;
    return this;
  }

  /**
   * Get pageSize
   * @return pageSize
  */
  
  @Schema(name = "page_size", required = false)
  public Integer getPageSize() {
    return pageSize;
  }

  public void setPageSize(Integer pageSize) {
    this.pageSize = pageSize;
  }

  public CohortParticipantPageResponseDto total(Long total) {
    this.total = total;
    return this;
  }

  /**
   * Get total
   * @return total
  */
  
  @Schema(name = "total", required = false)
  public Long getTotal() {
    return total;
  }

  public void setTotal(Long total) {
    this.total = total;
  }

  public CohortParticipantPageResponseDto totalElements(Long totalElements) {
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

  public CohortParticipantPageResponseDto totalPages(Integer totalPages) {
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

  public CohortParticipantPageResponseDto focus(CohortParticipantFocusDto focus) {
    this.focus = focus;
    return this;
  }

  /**
   * Get focus
   * @return focus
  */
  @Valid 
  @Schema(name = "focus", required = false)
  public CohortParticipantFocusDto getFocus() {
    return focus;
  }

  public void setFocus(CohortParticipantFocusDto focus) {
    this.focus = focus;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CohortParticipantPageResponseDto cohortParticipantPageResponse = (CohortParticipantPageResponseDto) o;
    return Objects.equals(this.content, cohortParticipantPageResponse.content) &&
        Objects.equals(this.page, cohortParticipantPageResponse.page) &&
        Objects.equals(this.size, cohortParticipantPageResponse.size) &&
        Objects.equals(this.pageSize, cohortParticipantPageResponse.pageSize) &&
        Objects.equals(this.total, cohortParticipantPageResponse.total) &&
        Objects.equals(this.totalElements, cohortParticipantPageResponse.totalElements) &&
        Objects.equals(this.totalPages, cohortParticipantPageResponse.totalPages) &&
        Objects.equals(this.focus, cohortParticipantPageResponse.focus);
  }

  @Override
  public int hashCode() {
    return Objects.hash(content, page, size, pageSize, total, totalElements, totalPages, focus);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CohortParticipantPageResponseDto {\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    page: ").append(toIndentedString(page)).append("\n");
    sb.append("    size: ").append(toIndentedString(size)).append("\n");
    sb.append("    pageSize: ").append(toIndentedString(pageSize)).append("\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    totalElements: ").append(toIndentedString(totalElements)).append("\n");
    sb.append("    totalPages: ").append(toIndentedString(totalPages)).append("\n");
    sb.append("    focus: ").append(toIndentedString(focus)).append("\n");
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

