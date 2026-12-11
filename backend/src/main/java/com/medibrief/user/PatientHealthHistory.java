package com.medibrief.user;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medibrief.common.ApiException;
import com.medibrief.user.PatientProfileController.HealthProfile;

@Service
public class PatientHealthHistory {
    public record Version(Long id, String label, Instant createdAt, HealthProfile profile) {
    }

    private final PatientHealthVersionRepository versions;
    private final ObjectMapper mapper;

    PatientHealthHistory(PatientHealthVersionRepository versions, ObjectMapper mapper) {
        this.versions = versions;
        this.mapper = mapper;
    }

    public List<Version> list(Long patientId) {
        return versions.findByPatientIdOrderByIdDesc(patientId).stream().map(this::toVersion).toList();
    }

    public List<Version> select(Long patientId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        Map<Long, PatientHealthVersion> owned = versions.findByPatientIdAndIdIn(patientId, ids).stream()
                .collect(Collectors.toMap(version -> version.id, Function.identity()));
        return ids.stream().distinct().map(id -> {
            PatientHealthVersion version = owned.get(id);
            if (version == null) throw ApiException.notFound("Health history version not found");
            return toVersion(version);
        }).toList();
    }

    Version create(Long patientId, String label, HealthProfile profile) {
        if (!profile.hasDetails()) throw ApiException.badRequest("Enter at least one health history detail");
        try {
            return toVersion(versions.save(new PatientHealthVersion(patientId, label.strip(), mapper.writeValueAsString(profile))));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not save the health history version", e);
        }
    }

    private Version toVersion(PatientHealthVersion version) {
        try {
            return new Version(version.id, version.label, version.createdAt, mapper.readValue(version.profileJson, HealthProfile.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read the health history version", e);
        }
    }
}
