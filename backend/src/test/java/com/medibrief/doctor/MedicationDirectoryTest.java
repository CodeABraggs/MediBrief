package com.medibrief.doctor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.medibrief.common.ApiException;

class MedicationDirectoryTest {
    @Test
    void returnsDistinctNamesAndNeverReadsStrengthsAsDoses() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://clinicaltables.nlm.nih.gov");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var directory = new MedicationDirectory(builder.build());
        server.expect(requestTo("https://clinicaltables.nlm.nih.gov/api/rxterms/v3/search?maxList=12&terms=sample"))
                .andRespond(withSuccess("""
                        [3, ["id1", "id2", "id3"], null,
                        [["Sample (Oral Pill)"], ["Sample (Oral Liquid)"], ["Sample XR (Oral Pill)"]]]
                        """, MediaType.APPLICATION_JSON));

        assertThat(directory.suggest("sample")).containsExactly("Sample", "Sample XR");
        assertThat(directory.suggest("x")).isEmpty();
        server.verify();
    }

    @Test
    void lookupFailureIsRecoverableByTheForm() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://clinicaltables.nlm.nih.gov");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var directory = new MedicationDirectory(builder.build());
        server.expect(requestTo("https://clinicaltables.nlm.nih.gov/api/rxterms/v3/search?maxList=12&terms=sample"))
                .andRespond(withServiceUnavailable());
        assertThatThrownBy(() -> directory.suggest("sample")).isInstanceOf(ApiException.class);
        server.verify();
    }
}
