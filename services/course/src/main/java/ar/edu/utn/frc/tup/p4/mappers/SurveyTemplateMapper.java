package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.FormQuestionDto;
import ar.edu.utn.frc.tup.p4.dtos.FormSectionDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyQuestionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveySectionTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.SurveyTemplateResponseDto;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplate;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateQuestion;
import ar.edu.utn.frc.tup.p4.entities.SurveyTemplateSection;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Maps survey templates into their administrative DTOs. Inactive sections
 * and questions are left out of the response.
 */
@Component
@NoArgsConstructor
public class SurveyTemplateMapper {

    /**
     * Maps a template with its active sections and questions.
     *
     * @param entity the survey template
     * @return the template response
     */
    public SurveyTemplateResponseDto mapToDto(SurveyTemplate entity) {
        List<FormSectionDto> sections = new ArrayList<>();
        if (entity.getSections() != null) {
            for (SurveyTemplateSection sec : entity.getSections()) {
                if (sec.isActive()) {
                    sections.add(mapSectionToDto(sec));
                }
            }
        }
        return new SurveyTemplateResponseDto()
                .id(entity.getId())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .systemDefault(entity.isSystemDefault())
                .active(entity.isActive())
                .sections(sections);
    }

    /**
     * Maps a template section with its active questions.
     *
     * @param section the template section
     * @return the section response
     */
    public FormSectionDto mapSectionToDto(SurveyTemplateSection section) {
        List<FormQuestionDto> questions = new ArrayList<>();
        if (section.getQuestions() != null) {
            for (SurveyTemplateQuestion q : section.getQuestions()) {
                if (q.isActive()) {
                    questions.add(mapQuestionToDto(q));
                }
            }
        }

        SurveySectionTypeDto secType = null;
        if (section.getSectionType() != null) {
            secType = SurveySectionTypeDto.fromValue(section.getSectionType().name());
        }

        return new FormSectionDto()
                .sectionId(section.getId())
                .title(section.getTitle())
                .description(section.getDescription())
                .sectionType(secType)
                .orderIndex(section.getOrderIndex())
                .questions(questions);
    }

    /**
     * Maps a template question; templates expose no answer options.
     *
     * @param question the template question
     * @return the question response
     */
    public FormQuestionDto mapQuestionToDto(SurveyTemplateQuestion question) {
        SurveyQuestionTypeDto qType = null;
        if (question.getQuestionType() != null) {
            qType = SurveyQuestionTypeDto.fromValue(question.getQuestionType().name());
        }

        return new FormQuestionDto()
                .questionId(question.getId())
                .questionText(question.getQuestionText())
                .questionType(qType)
                .required(question.isRequired())
                .orderIndex(question.getOrderIndex())
                .availableOptions(Collections.emptyList());
    }
}
