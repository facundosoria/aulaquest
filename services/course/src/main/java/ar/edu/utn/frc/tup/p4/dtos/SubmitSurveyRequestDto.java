package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.AnswerSubmissionDto;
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
 * SubmitSurveyRequestDto
 */

@JsonTypeName("SubmitSurveyRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SubmitSurveyRequestDto {

  @JsonProperty("answers")
  @Valid
  private List<AnswerSubmissionDto> answers = new ArrayList<>();

  public SubmitSurveyRequestDto answers(List<AnswerSubmissionDto> answers) {
    this.answers = answers;
    return this;
  }

  public SubmitSurveyRequestDto addAnswersItem(AnswerSubmissionDto answersItem) {
    this.answers.add(answersItem);
    return this;
  }

  /**
   * Get answers
   * @return answers
  */
  @NotNull @Valid 
  @Schema(name = "answers", required = true)
  public List<AnswerSubmissionDto> getAnswers() {
    return answers;
  }

  public void setAnswers(List<AnswerSubmissionDto> answers) {
    this.answers = answers;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    SubmitSurveyRequestDto submitSurveyRequest = (SubmitSurveyRequestDto) o;
    return Objects.equals(this.answers, submitSurveyRequest.answers);
  }

  @Override
  public int hashCode() {
    return Objects.hash(answers);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SubmitSurveyRequestDto {\n");
    sb.append("    answers: ").append(toIndentedString(answers)).append("\n");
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

