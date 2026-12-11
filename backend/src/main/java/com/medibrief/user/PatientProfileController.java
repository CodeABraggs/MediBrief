package com.medibrief.user;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.medibrief.common.ApiException;
import com.medibrief.security.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/patient/profile")
public class PatientProfileController {
    public record HealthProfile(@Size(max = 160) String place, @Size(max = 2000) String knownConditions,
                                @Size(max = 2000) String medicalHistory, @Size(max = 2000) String familyHistory,
                                @Size(max = 2000) String otherHealthInfo) {
        static HealthProfile from(PatientProfile profile) {
            return new HealthProfile(profile.getPlace(), profile.getKnownConditions(), profile.getMedicalHistory(),
                    profile.getFamilyHistory(), profile.getOtherHealthInfo());
        }

        HealthProfile cleaned() {
            return new HealthProfile(clean(place), clean(knownConditions), clean(medicalHistory), clean(familyHistory), clean(otherHealthInfo));
        }

        boolean hasDetails() {
            return place != null || knownConditions != null || medicalHistory != null || familyHistory != null || otherHealthInfo != null;
        }
    }

    public record NewVersion(@NotBlank @Size(max = 100) String label, @Valid @NotNull HealthProfile profile) {
    }

    private final PatientProfileRepository profiles;
    private final PatientHealthHistory history;

    public PatientProfileController(PatientProfileRepository profiles, PatientHealthHistory history) {
        this.profiles = profiles;
        this.history = history;
    }

    @GetMapping
    public HealthProfile get(@AuthenticationPrincipal AuthUser user) {
        return HealthProfile.from(load(user));
    }

    @PutMapping
    @Transactional
    public HealthProfile update(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody HealthProfile input) {
        PatientProfile profile = load(user);
        HealthProfile cleaned = input.cleaned();
        profile.updateHealthProfile(cleaned.place(), cleaned.knownConditions(), cleaned.medicalHistory(),
                cleaned.familyHistory(), cleaned.otherHealthInfo());
        return HealthProfile.from(profile);
    }

    @GetMapping("/history")
    public List<PatientHealthHistory.Version> history(@AuthenticationPrincipal AuthUser user) {
        return history.list(user.id());
    }

    @PostMapping("/history")
    public PatientHealthHistory.Version createVersion(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody NewVersion input) {
        return history.create(user.id(), input.label(), input.profile().cleaned());
    }

    private PatientProfile load(AuthUser user) {
        return profiles.findById(user.id()).orElseThrow(() -> ApiException.notFound("Patient profile not found"));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
