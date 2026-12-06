package ar.edu.utn.frc.tup.p4.refactoring.web.dto;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RefactoringPreviewRequestTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void absentTestSourceDefaultsToSaved() throws Exception {
        RefactoringPreviewRequest request = mapper.readValue("{\"files\":[]}", RefactoringPreviewRequest.class);
        assertEquals(PreviewTestSource.SAVED, request.effectiveTestSource());
    }

    @Test
    void theLowerCaseWireValueTheFrontendSendsIsRead() throws Exception {
        RefactoringPreviewRequest request = mapper.readValue(
                "{\"files\":[],\"test_source\":\"draft\"}", RefactoringPreviewRequest.class);
        assertEquals(PreviewTestSource.DRAFT, request.effectiveTestSource());
    }

    @Test
    void draftTestSourceIsRead() throws Exception {
        RefactoringPreviewRequest request = mapper.readValue(
                "{\"files\":[],\"test_source\":\"DRAFT\"}", RefactoringPreviewRequest.class);
        assertEquals(PreviewTestSource.DRAFT, request.effectiveTestSource());
    }
}
