package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.InvitationReportRowDto;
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
 * InvitationReportDto
 */

@JsonTypeName("InvitationReport")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class InvitationReportDto {

  @JsonProperty("total")
  private Integer total;

  @JsonProperty("content")
  @Valid
  private List<InvitationReportRowDto> content = null;

  public InvitationReportDto total(Integer total) {
    this.total = total;
    return this;
  }

  /**
   * Get total
   * @return total
  */
  
  @Schema(name = "total", required = false)
  public Integer getTotal() {
    return total;
  }

  public void setTotal(Integer total) {
    this.total = total;
  }

  public InvitationReportDto content(List<InvitationReportRowDto> content) {
    this.content = content;
    return this;
  }

  public InvitationReportDto addContentItem(InvitationReportRowDto contentItem) {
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
  public List<InvitationReportRowDto> getContent() {
    return content;
  }

  public void setContent(List<InvitationReportRowDto> content) {
    this.content = content;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    InvitationReportDto invitationReport = (InvitationReportDto) o;
    return Objects.equals(this.total, invitationReport.total) &&
        Objects.equals(this.content, invitationReport.content);
  }

  @Override
  public int hashCode() {
    return Objects.hash(total, content);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class InvitationReportDto {\n");
    sb.append("    total: ").append(toIndentedString(total)).append("\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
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

