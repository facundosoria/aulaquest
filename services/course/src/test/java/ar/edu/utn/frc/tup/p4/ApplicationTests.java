package ar.edu.utn.frc.tup.p4;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class ApplicationTests {

    @Test
    void contextLoads() {
    }

    @Test
    void mainStartsApplication() {
        try (var mocked = org.mockito.Mockito.mockStatic(org.springframework.boot.SpringApplication.class)) {
            mocked.when(() -> org.springframework.boot.SpringApplication.run(Application.class, new String[]{}))
                    .thenReturn(null);
            Application.main(new String[]{});
            mocked.verify(() -> org.springframework.boot.SpringApplication.run(Application.class, new String[]{}));
        }
        org.junit.jupiter.api.Assertions.assertNotNull(new Application());
    }
}
