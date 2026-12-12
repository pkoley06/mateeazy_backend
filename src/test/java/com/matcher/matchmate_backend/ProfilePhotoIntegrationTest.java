package com.matcher.matchmate_backend;

import com.matcher.matchmate_backend.dto.request.DemographicsRequest;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.enums.auth.Gender;
import com.matcher.matchmate_backend.model.enums.auth.PrimaryAuthProvider;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class ProfilePhotoIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(DockerImageName.parse("postgis/postgis:16-3.4-alpine")
                    .asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void overrideDatasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired UserService userService;
    @Autowired AppUserRepository userRepository;

    private DemographicsRequest request(String avatarUrl) {
        DemographicsRequest r = new DemographicsRequest();
        r.setFullName("Asha Rao");
        r.setGender(Gender.FEMALE);
        r.setDateOfBirth(LocalDate.of(1995, 1, 1));
        r.setAvatarUrl(avatarUrl);
        return r;
    }

    @Test
    void blankPhotoRemovesItAndAbsentKeepsIt() {
        AppUser user = userRepository.save(AppUser.builder()
                .firebaseUid("photo-user").primaryAuthProvider(PrimaryAuthProvider.GOOGLE)
                .fullName("Asha Rao").gender(Gender.FEMALE).dateOfBirth(LocalDate.of(1995, 1, 1))
                .avatarUrl("https://images.example.com/me.jpg").onboardingCompleted(true).build());

        userService.updateDemographics(user.getId(), request(null));
        assertThat(userRepository.findById(user.getId()).orElseThrow().getAvatarUrl())
                .isEqualTo("https://images.example.com/me.jpg");

        userService.updateDemographics(user.getId(), request(""));
        assertThat(userRepository.findById(user.getId()).orElseThrow().getAvatarUrl()).isNull();
    }
}
