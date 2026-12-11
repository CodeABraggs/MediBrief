package com.medibrief.seed;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import com.medibrief.report.ExtractionStatus;
import com.medibrief.report.ReportRepository;
import com.medibrief.user.UserRepository;

/** Starts the app with the dev seeder (on a separate in-memory database). */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:seedtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@ActiveProfiles({"test", "dev"})
class DevDataSeederTest {

    @Autowired UserRepository userRepository;
    @Autowired ReportRepository reportRepository;
    @Autowired PasswordEncoder passwords;

    @Test
    void seedsDemoUsersAndExtractedReports() {
        assertThat(userRepository.count()).isEqualTo(4);
        assertThat(userRepository.findAll()).allMatch(user -> passwords.matches("qwerty123", user.getPasswordHash()));
        assertThat(reportRepository.findAll()).hasSize(3)
                .allSatisfy(r -> {
                    assertThat(r.getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);
                    assertThat(r.getExtractedText()).isNotBlank();
                });
    }
}
