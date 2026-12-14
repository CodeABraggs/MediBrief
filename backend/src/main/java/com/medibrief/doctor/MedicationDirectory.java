package com.medibrief.doctor;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.databind.JsonNode;
import com.medibrief.common.ApiException;

/** Name lookup only. No visit, patient or prescription data is sent to RxTerms. */
@Service
class MedicationDirectory {
    private static final Pattern SEARCH_TERM = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} /+.'-]{1,79}");
    private final RestClient client;

    MedicationDirectory() {
        this(directoryClient());
    }

    MedicationDirectory(RestClient client) {
        this.client = client;
    }

    private static RestClient directoryClient() {
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(3));
        return RestClient.builder().requestFactory(requestFactory)
                .baseUrl("https://clinicaltables.nlm.nih.gov").build();
    }

    List<String> suggest(String query) {
        String term = query.strip();
        if (!SEARCH_TERM.matcher(term).matches()) return List.of();
        try {
            JsonNode result = client.get().uri(builder -> builder.path("/api/rxterms/v3/search")
                    .queryParam("maxList", 12).queryParam("terms", "{term}").build(term))
                    .retrieve().body(JsonNode.class);
            if (result == null || !result.path(3).isArray()) throw unavailable();
            return StreamSupport.stream(result.path(3).spliterator(), false)
                    .map(row -> row.path(0).asText(""))
                    .map(name -> name.replaceFirst(" \\([^()]+\\)$", "").strip())
                    .filter(name -> !name.isEmpty() && name.length() <= 180)
                    .distinct().limit(8).toList();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Medication name lookup is temporarily unavailable.");
    }
}
