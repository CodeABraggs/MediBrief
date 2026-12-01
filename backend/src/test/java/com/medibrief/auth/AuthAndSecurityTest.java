package com.medibrief.auth;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void patientCanRegisterAndLogIn() throws Exception {
        String phone = uniquePhone();
        registerPatient(phone)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("PATIENT"));

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + phone + "\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void duplicatePhoneIsRejected() throws Exception {
        String phone = uniquePhone();
        registerPatient(phone).andExpect(status().isCreated());
        registerPatient(phone).andExpect(status().isConflict());
    }

    @Test
    void invalidRegistrationReturnsFieldErrors() throws Exception {
        mockMvc.perform(post("/api/auth/register/patient").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"abc\",\"password\":\"1\",\"fullName\":\"\",\"age\":200,\"gender\":\"F\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.phone").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists())
                .andExpect(jsonPath("$.fieldErrors.age").exists());
    }

    @Test
    void wrongPasswordIsUnauthorized() throws Exception {
        String phone = uniquePhone();
        registerPatient(phone).andExpect(status().isCreated());

        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + phone + "\",\"password\":\"wrong-pass\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void roleRulesAreEnforced() throws Exception {
        String doctorEmail = "doc-" + UUID.randomUUID() + "@test.local";
        String doctorToken = tokenOf(mockMvc.perform(post("/api/auth/register/doctor")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"secret123","fullName":"Dr. Test",
                         "specialization":"General Medicine","hospitalName":"Test Hospital"}
                        """.formatted(doctorEmail))));
        String patientToken = tokenOf(registerPatient(uniquePhone()));

        // No token -> 401
        mockMvc.perform(get("/api/doctors")).andExpect(status().isUnauthorized());

        // Patient can list doctors and sees the new doctor
        mockMvc.perform(get("/api/doctors").header("Authorization", "Bearer " + patientToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].fullName", hasItem("Dr. Test")));

        // Doctor cannot use patient endpoints -> 403
        mockMvc.perform(get("/api/doctors").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isForbidden());

        // Garbage token -> 401
        mockMvc.perform(get("/api/doctors").header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions registerPatient(String phone) throws Exception {
        return mockMvc.perform(post("/api/auth/register/patient").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"phone":"%s","password":"secret123","fullName":"Test Patient",
                         "age":40,"gender":"Female","knownConditions":"none"}
                        """.formatted(phone)));
    }

    private String tokenOf(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        JsonNode body = objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
        return body.get("token").asText();
    }

    private static String uniquePhone() {
        return "9" + String.format("%09d", (long) (Math.random() * 1_000_000_000L));
    }
}
