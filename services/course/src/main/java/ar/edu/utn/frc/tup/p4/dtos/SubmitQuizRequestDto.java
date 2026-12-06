package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.dtos.QuizAnswerDto;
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
 * Definitive single attempt. The student identity, grading and score are always computed by the backend; unknown properties are rejected with 400. 
 */

@Schema(name = "SubmitQuizRequest", description = "Definitive single attempt. The student identity, grading and score are always computed by the backend; unknown properties are rejected with 400. ")
@JsonTypeName("SubmitQuizRequest")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class SubmitQuizRequestDto {

  @JsonProperty("quiz_version")
  private Integer quizVersion;

  @JsonProperty("answers")
  @Valid
  private List<QuizAnswerDto> answers = new ArrayList<>();

  public SubmitQuizRequestDto quizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
    return this;
  }

  /**
   * Version returned by the student quiz view when the quiz was loaded.
   * minimum: 1
   * @return quizVersion
  */
  @NotNull @Min(1) 
  @Schema(name = "quiz_version", description = "Version returned by the student quiz view when the quiz was loaded.", required = true)
  public Integer getQuizVersion() {
    return quizVersion;
  }

  public void setQuizVersion(Integer quizVersion) {
    this.quizVersion = quizVersion;
  }

  public SubmitQuizRequestDto answers(List<QuizAnswerDto> answers) {
    this.answers = answers;
    return this;
  }

  public SubmitQuizRequestDto addAnswersItem(QuizAnswerDto answersItem) {
    this.answers.add(answersItem);
    return this;
  }

  /**
   * Get answers
   * @return answers
  */
  @NotNull @Valid @Size(max = 100) 
  @Schema(name = "answers", required = true)
  public List<QuizAnswerDto> getAnswers() {
    return answers;
  }

  public void setAnswers(List<QuizAnswerDto> answers) {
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
    SubmitQuizRequestDto submitQuizRequest = (SubmitQuizRequestDto) o;
    return Objects.equals(this.quizVersion, submitQuizRequest.quizVersion) &&
        Objects.equals(this.answers, submitQuizRequest.answers);
  }

  @Override
  public int hashCode() {
    return Objects.hash(quizVersion, answers);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class SubmitQuizRequestDto {\n");
    sb.append("    quizVersion: ").append(toIndentedString(quizVersion)).append("\n");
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

