package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentUploadDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * CourseContentCreatedResponseDto
 */

@JsonTypeName("CourseContentCreatedResponse")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class CourseContentCreatedResponseDto {

  @JsonProperty("content")
  private CourseContentResponseDto content;

  @JsonProperty("upload")
  private CourseContentUploadDto upload;

  public CourseContentCreatedResponseDto content(CourseContentResponseDto content) {
    this.content = content;
    return this;
  }

  /**
   * Get content
   * @return content
  */
  @NotNull @Valid 
  @Schema(name = "content", required = true)
  public CourseContentResponseDto getContent() {
    return content;
  }

  public void setContent(CourseContentResponseDto content) {
    this.content = content;
  }

  public CourseContentCreatedResponseDto upload(CourseContentUploadDto upload) {
    this.upload = upload;
    return this;
  }

  /**
   * Get upload
   * @return upload
  */
  @Valid 
  @Schema(name = "upload", required = false)
  public CourseContentUploadDto getUpload() {
    return upload;
  }

  public void setUpload(CourseContentUploadDto upload) {
    this.upload = upload;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    CourseContentCreatedResponseDto courseContentCreatedResponse = (CourseContentCreatedResponseDto) o;
    return Objects.equals(this.content, courseContentCreatedResponse.content) &&
        Objects.equals(this.upload, courseContentCreatedResponse.upload);
  }

  @Override
  public int hashCode() {
    return Objects.hash(content, upload);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class CourseContentCreatedResponseDto {\n");
    sb.append("    content: ").append(toIndentedString(content)).append("\n");
    sb.append("    upload: ").append(toIndentedString(upload)).append("\n");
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

