package com.medibrief.user;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.medibrief.common.ApiException;
import com.medibrief.security.AuthUser;
import jakarta.validation.Valid;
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
    }

    private final PatientProfileRepository profiles;

    public PatientProfileController(PatientProfileRepository profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public HealthProfile get(@AuthenticationPrincipal AuthUser user) {
        return HealthProfile.from(load(user));
    }

    @PutMapping
    @Transactional
    public HealthProfile update(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody HealthProfile input) {
        PatientProfile profile = load(user);
        profile.updateHealthProfile(clean(input.place()), clean(input.knownConditions()), clean(input.medicalHistory()),
                clean(input.familyHistory()), clean(input.otherHealthInfo()));
        return HealthProfile.from(profile);
    }

    private PatientProfile load(AuthUser user) {
        return profiles.findById(user.id()).orElseThrow(() -> ApiException.notFound("Patient profile not found"));
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
