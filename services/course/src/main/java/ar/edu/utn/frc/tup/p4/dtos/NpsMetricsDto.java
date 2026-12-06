package ar.edu.utn.frc.tup.p4.dtos;

import java.net.URI;
import java.util.Objects;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.HashMap;
import java.util.Map;
import org.openapitools.jackson.nullable.JsonNullable;
import java.time.OffsetDateTime;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;


import java.util.*;
import jakarta.annotation.Generated;

/**
 * NpsMetricsDto
 */

@JsonTypeName("NpsMetrics")
@Generated(value = "org.openapitools.codegen.languages.SpringCodegen")
public class NpsMetricsDto {

  @JsonProperty("score")
  private Double score;

  @JsonProperty("promoters_count")
  private Long promotersCount;

  @JsonProperty("promoters_percentage")
  private Double promotersPercentage;

  @JsonProperty("passives_count")
  private Long passivesCount;

  @JsonProperty("passives_percentage")
  private Double passivesPercentage;

  @JsonProperty("detractors_count")
  private Long detractorsCount;

  @JsonProperty("detractors_percentage")
  private Double detractorsPercentage;

  @JsonProperty("total_responses")
  private Long totalResponses;

  @JsonProperty("score_distribution")
  @Valid
  private Map<String, Long> scoreDistribution = null;

  public NpsMetricsDto score(Double score) {
    this.score = score;
    return this;
  }

  /**
   * Get score
   * @return score
  */
  
  @Schema(name = "score", required = false)
  public Double getScore() {
    return score;
  }

  public void setScore(Double score) {
    this.score = score;
  }

  public NpsMetricsDto promotersCount(Long promotersCount) {
    this.promotersCount = promotersCount;
    return this;
  }

  /**
   * Get promotersCount
   * @return promotersCount
  */
  
  @Schema(name = "promoters_count", required = false)
  public Long getPromotersCount() {
    return promotersCount;
  }

  public void setPromotersCount(Long promotersCount) {
    this.promotersCount = promotersCount;
  }

  public NpsMetricsDto promotersPercentage(Double promotersPercentage) {
    this.promotersPercentage = promotersPercentage;
    return this;
  }

  /**
   * Get promotersPercentage
   * @return promotersPercentage
  */
  
  @Schema(name = "promoters_percentage", required = false)
  public Double getPromotersPercentage() {
    return promotersPercentage;
  }

  public void setPromotersPercentage(Double promotersPercentage) {
    this.promotersPercentage = promotersPercentage;
  }

  public NpsMetricsDto passivesCount(Long passivesCount) {
    this.passivesCount = passivesCount;
    return this;
  }

  /**
   * Get passivesCount
   * @return passivesCount
  */
  
  @Schema(name = "passives_count", required = false)
  public Long getPassivesCount() {
    return passivesCount;
  }

  public void setPassivesCount(Long passivesCount) {
    this.passivesCount = passivesCount;
  }

  public NpsMetricsDto passivesPercentage(Double passivesPercentage) {
    this.passivesPercentage = passivesPercentage;
    return this;
  }

  /**
   * Get passivesPercentage
   * @return passivesPercentage
  */
  
  @Schema(name = "passives_percentage", required = false)
  public Double getPassivesPercentage() {
    return passivesPercentage;
  }

  public void setPassivesPercentage(Double passivesPercentage) {
    this.passivesPercentage = passivesPercentage;
  }

  public NpsMetricsDto detractorsCount(Long detractorsCount) {
    this.detractorsCount = detractorsCount;
    return this;
  }

  /**
   * Get detractorsCount
   * @return detractorsCount
  */
  
  @Schema(name = "detractors_count", required = false)
  public Long getDetractorsCount() {
    return detractorsCount;
  }

  public void setDetractorsCount(Long detractorsCount) {
    this.detractorsCount = detractorsCount;
  }

  public NpsMetricsDto detractorsPercentage(Double detractorsPercentage) {
    this.detractorsPercentage = detractorsPercentage;
    return this;
  }

  /**
   * Get detractorsPercentage
   * @return detractorsPercentage
  */
  
  @Schema(name = "detractors_percentage", required = false)
  public Double getDetractorsPercentage() {
    return detractorsPercentage;
  }

  public void setDetractorsPercentage(Double detractorsPercentage) {
    this.detractorsPercentage = detractorsPercentage;
  }

  public NpsMetricsDto totalResponses(Long totalResponses) {
    this.totalResponses = totalResponses;
    return this;
  }

  /**
   * Get totalResponses
   * @return totalResponses
  */
  
  @Schema(name = "total_responses", required = false)
  public Long getTotalResponses() {
    return totalResponses;
  }

  public void setTotalResponses(Long totalResponses) {
    this.totalResponses = totalResponses;
  }

  public NpsMetricsDto scoreDistribution(Map<String, Long> scoreDistribution) {
    this.scoreDistribution = scoreDistribution;
    return this;
  }

  public NpsMetricsDto putScoreDistributionItem(String key, Long scoreDistributionItem) {
    if (this.scoreDistribution == null) {
      this.scoreDistribution = new HashMap<>();
    }
    this.scoreDistribution.put(key, scoreDistributionItem);
    return this;
  }

  /**
   * Get scoreDistribution
   * @return scoreDistribution
  */
  
  @Schema(name = "score_distribution", required = false)
  public Map<String, Long> getScoreDistribution() {
    return scoreDistribution;
  }

  public void setScoreDistribution(Map<String, Long> scoreDistribution) {
    this.scoreDistribution = scoreDistribution;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    NpsMetricsDto npsMetrics = (NpsMetricsDto) o;
    return Objects.equals(this.score, npsMetrics.score) &&
        Objects.equals(this.promotersCount, npsMetrics.promotersCount) &&
        Objects.equals(this.promotersPercentage, npsMetrics.promotersPercentage) &&
        Objects.equals(this.passivesCount, npsMetrics.passivesCount) &&
        Objects.equals(this.passivesPercentage, npsMetrics.passivesPercentage) &&
        Objects.equals(this.detractorsCount, npsMetrics.detractorsCount) &&
        Objects.equals(this.detractorsPercentage, npsMetrics.detractorsPercentage) &&
        Objects.equals(this.totalResponses, npsMetrics.totalResponses) &&
        Objects.equals(this.scoreDistribution, npsMetrics.scoreDistribution);
  }

  @Override
  public int hashCode() {
    return Objects.hash(score, promotersCount, promotersPercentage, passivesCount, passivesPercentage, detractorsCount, detractorsPercentage, totalResponses, scoreDistribution);
  }

  @Override
  public String toString() {
    StringBuilder sb = new StringBuilder();
    sb.append("class NpsMetricsDto {\n");
    sb.append("    score: ").append(toIndentedString(score)).append("\n");
    sb.append("    promotersCount: ").append(toIndentedString(promotersCount)).append("\n");
    sb.append("    promotersPercentage: ").append(toIndentedString(promotersPercentage)).append("\n");
    sb.append("    passivesCount: ").append(toIndentedString(passivesCount)).append("\n");
    sb.append("    passivesPercentage: ").append(toIndentedString(passivesPercentage)).append("\n");
    sb.append("    detractorsCount: ").append(toIndentedString(detractorsCount)).append("\n");
    sb.append("    detractorsPercentage: ").append(toIndentedString(detractorsPercentage)).append("\n");
    sb.append("    totalResponses: ").append(toIndentedString(totalResponses)).append("\n");
    sb.append("    scoreDistribution: ").append(toIndentedString(scoreDistribution)).append("\n");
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

