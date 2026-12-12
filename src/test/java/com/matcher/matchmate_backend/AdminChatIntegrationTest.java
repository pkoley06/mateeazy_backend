package com.matcher.matchmate_backend;

import com.matcher.matchmate_backend.dto.response.MessageResponse;
import com.matcher.matchmate_backend.model.entity.AdminUser;
import com.matcher.matchmate_backend.model.entity.AppUser;
import com.matcher.matchmate_backend.model.entity.Conversation;
import com.matcher.matchmate_backend.model.enums.auth.Gender;
import com.matcher.matchmate_backend.model.enums.auth.PrimaryAuthProvider;
import com.matcher.matchmate_backend.repository.AdminUserRepository;
import com.matcher.matchmate_backend.repository.AppUserRepository;
import com.matcher.matchmate_backend.repository.ConversationRepository;
import com.matcher.matchmate_backend.repository.MessageRepository;
import com.matcher.matchmate_backend.security.JwtTokenProvider;
import com.matcher.matchmate_backend.service.ChatService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AdminChatIntegrationTest {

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

    @Autowired MockMvc mockMvc;
    @Autowired AdminUserRepository adminUserRepository;
    @Autowired AppUserRepository userRepository;
    @Autowired ConversationRepository conversationRepository;
    @Autowired MessageRepository messageRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ChatService chatService;

    private String auth;
    private AppUser asha;
    private AppUser ravi;

    @BeforeEach
    void setUp() {
        messageRepository.deleteAll();
        conversationRepository.deleteAll();
        // The migration seeds the Team account; keep it, drop everyone else.
        userRepository.findAll().stream().filter(u -> !Boolean.TRUE.equals(u.getIsTeam()))
                .forEach(userRepository::delete);
        adminUserRepository.deleteAll();
        AdminUser admin = adminUserRepository.save(AdminUser.builder()
                .username("chatadmin")
                .passwordHash(passwordEncoder.encode("SecretPass123!"))
                .displayName("Chat Admin")
                .build());
        auth = "Bearer " + jwtTokenProvider.generateAdminToken(admin.getId(), admin.getUsername());
        asha = person("asha", "Asha Rao");
        ravi = person("ravi", "Ravi Das");
    }

    private AppUser person(String uid, String name) {
        return userRepository.save(AppUser.builder()
                .firebaseUid(uid).primaryAuthProvider(PrimaryAuthProvider.GOOGLE)
                .fullName(name).gender(Gender.FEMALE).dateOfBirth(LocalDate.of(1995, 1, 1))
                .onboardingCompleted(true).build());
    }

    private Conversation acceptedChat(AppUser a, AppUser b) {
        AppUser one = a.getId().toString().compareTo(b.getId().toString()) < 0 ? a : b;
        AppUser two = one == a ? b : a;
        return conversationRepository.save(Conversation.builder().userOne(one).userTwo(two).build());
    }

    @Test
    void adminSeesEveryMessageIncludingEditedAndDeletedText() throws Exception {
        Conversation chat = acceptedChat(asha, ravi);
        MessageResponse first = chatService.sendMessage(chat.getId(), asha.getId(), "call me on 9999");
        chatService.editMessage(first.getId(), asha.getId(), "see you at 5");
        MessageResponse second = chatService.sendMessage(chat.getId(), ravi.getId(), "ok");
        chatService.deleteMessage(second.getId(), ravi.getId());

        mockMvc.perform(get("/api/v1/admin/chats").header("Authorization", auth).param("search", "asha"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/admin/chats/" + chat.getId() + "/messages").header("Authorization", auth))
                .andExpect(status().isOk())
                // newest first: Ravi's deleted "ok", then Asha's edited message
                .andExpect(jsonPath("$.content[0].isDeleted").value(true))
                .andExpect(jsonPath("$.content[0].revisions[0].kind").value("DELETE"))
                .andExpect(jsonPath("$.content[0].revisions[0].content").value("ok"))
                .andExpect(jsonPath("$.content[1].content").value("see you at 5"))
                .andExpect(jsonPath("$.content[1].revisions[0].kind").value("EDIT"))
                .andExpect(jsonPath("$.content[1].revisions[0].content").value("call me on 9999"));
    }

    @Test
    void chatLogNeedsAdminToken() throws Exception {
        mockMvc.perform(get("/api/v1/admin/chats")).andExpect(status().is4xxClientError());
    }

    @Test
    void teamMessageReachesTheUserAndTheirReplyWaitsInTheInbox() throws Exception {
        mockMvc.perform(post("/api/v1/admin/chats/team").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Welcome to MateEazy!\",\"userIds\":[\"" + asha.getId() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipients").value(1));

        var mine = chatService.listConversations(asha.getId());
        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).getParticipant().getIsTeam()).isTrue();
        assertThat(mine.get(0).getParticipant().getFullName()).isEqualTo("MateEazy Team");
        assertThat(mine.get(0).getUnreadCount()).isEqualTo(1);

        // Not in the person-to-person log, but in the Team inbox, not waiting for a reply yet.
        mockMvc.perform(get("/api/v1/admin/chats").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/v1/admin/chats").header("Authorization", auth).param("team", "true"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].needsReply").value(false));

        // The user answers; the conversation now waits for staff.
        UUID chatId = mine.get(0).getId();
        chatService.sendMessage(chatId, asha.getId(), "Thanks!");
        mockMvc.perform(get("/api/v1/admin/chats").header("Authorization", auth).param("team", "true"))
                .andExpect(jsonPath("$.content[0].needsReply").value(true))
                .andExpect(jsonPath("$.content[0].unreadForTeam").value(1));
        // Opening it clears the unread count.
        mockMvc.perform(get("/api/v1/admin/chats/" + chatId + "/messages").header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/chats").header("Authorization", auth).param("team", "true"))
                .andExpect(jsonPath("$.content[0].unreadForTeam").value(0));
    }

    @Test
    void teamAccountIsNotListedAsAPersonOrBlockable() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(2));
        AppUser team = userRepository.findByIsTeamTrue().orElseThrow();
        assertThat(team.getIsActive()).isFalse();
    }
}
