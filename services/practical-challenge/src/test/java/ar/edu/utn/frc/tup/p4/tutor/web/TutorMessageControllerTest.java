package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.tutor.application.TutorMessageService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMaterialsResponse;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageRequest;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageResponse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TutorMessageControllerTest {

    @Test
    void mapsTheApplicationMessageToThePublicResponse() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        TutorMessage message = new TutorMessage("Answer", TutorState.COMPLETED, "session-1");
        when(service.sendMessage("attempt-1", "student-1", "Question", "en", null))
                .thenReturn(message);

        TutorMessageResponse response = controller.sendMessage("attempt-1",
                new TutorMessageRequest("Question", null), "en", "student-1");

        assertThat(response.message()).isEqualTo("Answer");
        assertThat(response.state()).isEqualTo(TutorState.COMPLETED);
        assertThat(response.conversationId()).isEqualTo("session-1");
        verify(service).sendMessage("attempt-1", "student-1", "Question", "en", null);
    }

    @Test
    void forwardsNullLanguageWhenHeaderIsOmitted() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        TutorMessage message = new TutorMessage("Answer", TutorState.COMPLETED, "session-1");
        when(service.sendMessage("attempt-1", "student-1", "Question", (String) null, null))
                .thenReturn(message);

        TutorMessageResponse response = controller.sendMessage("attempt-1",
                new TutorMessageRequest("Question", null), null, "student-1");

        assertThat(response.message()).isEqualTo("Answer");
        assertThat(response.state()).isEqualTo(TutorState.COMPLETED);
        assertThat(response.conversationId()).isEqualTo("session-1");
        verify(service).sendMessage("attempt-1", "student-1", "Question", (String) null, null);
    }

    @Test
    void delegatesGetSessionToService() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse expected =
                new ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse("attempt-1", "session-1");
        when(service.getSession("attempt-1", "student-1")).thenReturn(expected);

        ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse response =
                controller.getSession("attempt-1", "student-1");

        assertThat(response).isEqualTo(expected);
        verify(service).getSession("attempt-1", "student-1");
    }

    @Test
    void delegatesCreateSessionToService() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse expected =
                new ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse("attempt-1", "session-1");
        when(service.createOrGetSession("attempt-1", "student-1")).thenReturn(expected);

        ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorSessionResponse response =
                controller.createSession("attempt-1", "student-1");

        assertThat(response).isEqualTo(expected);
        verify(service).createOrGetSession("attempt-1", "student-1");
    }

    @Test
    void forwardsTheSelectedMaterialWithTheMessage() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        List<String> selection = List.of("doc-1", "doc-2");
        when(service.sendMessage("attempt-1", "student-1", "Question", "es", selection))
                .thenReturn(new TutorMessage("Answer", TutorState.COMPLETED, "session-1"));

        controller.sendMessage("attempt-1", new TutorMessageRequest("Question", selection), "es", "student-1");

        verify(service).sendMessage("attempt-1", "student-1", "Question", "es", selection);
    }

    @Test
    void listsTheSelectableMaterialOfTheAttempt() {
        TutorMessageService service = mock(TutorMessageService.class);
        TutorMessageController controller = new TutorMessageController(service);
        when(service.listMaterials("attempt-1", "student-1", "section-1"))
                .thenReturn(List.of(new TutorMaterial("doc-1", "Slides")));

        TutorMaterialsResponse response = controller.listMaterials("attempt-1", "section-1", "student-1");

        assertThat(response.items()).containsExactly(new TutorMaterial("doc-1", "Slides"));
        verify(service).listMaterials("attempt-1", "student-1", "section-1");
    }
}
