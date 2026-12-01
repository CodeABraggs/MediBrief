package com.medibrief.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Helpers to create users through the real API in tests. */
public final class TestAuth {

    public record LoggedIn(Long userId, String token) {
        public String bearer() {
            return "Bearer " + token;
        }
    }

    private TestAuth() {
    }

    public static LoggedIn newPatient(MockMvc mockMvc, ObjectMapper objectMapper) throws Exception {
        String phone = "9" + String.format("%09d", ThreadLocalRandom.current().nextLong(1_000_000_000L));
        String body = """
                {"phone":"%s","password":"secret123","fullName":"Test Patient",
                 "age":40,"gender":"Female","knownConditions":"Asthma"}
                """.formatted(phone);
        return register(mockMvc, objectMapper, "/api/auth/register/patient", body);
    }

    public static LoggedIn newDoctor(MockMvc mockMvc, ObjectMapper objectMapper) throws Exception {
        String body = """
                {"email":"doc-%s@test.local","password":"secret123","fullName":"Dr. Test",
                 "specialization":"General Medicine","hospitalName":"Test Hospital"}
                """.formatted(UUID.randomUUID());
        return register(mockMvc, objectMapper, "/api/auth/register/doctor", body);
    }

    private static LoggedIn register(MockMvc mockMvc, ObjectMapper objectMapper, String url, String body)
            throws Exception {
        String json = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        JsonNode node = objectMapper.readTree(json);
        return new LoggedIn(node.get("userId").asLong(), node.get("token").asText());
    }
}
