package com.medibrief.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.medibrief.auth.dto.AuthResponse;
import com.medibrief.auth.dto.LoginRequest;
import com.medibrief.auth.dto.RegisterDoctorRequest;
import com.medibrief.auth.dto.RegisterPatientRequest;
import com.medibrief.common.ApiException;
import com.medibrief.doctor.TemplateCatalog;
import com.medibrief.question.DoctorQuestionService;
import com.medibrief.security.JwtService;
import com.medibrief.user.DoctorProfile;
import com.medibrief.user.DoctorProfileRepository;
import com.medibrief.user.PatientProfile;
import com.medibrief.user.PatientProfileRepository;
import com.medibrief.user.Role;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PatientProfileRepository patientProfileRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TemplateCatalog templateCatalog;
    private final DoctorQuestionService doctorQuestions;

    public AuthService(UserRepository userRepository,
                       PatientProfileRepository patientProfileRepository,
                       DoctorProfileRepository doctorProfileRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       TemplateCatalog templateCatalog,
                       DoctorQuestionService doctorQuestions) {
        this.userRepository = userRepository;
        this.patientProfileRepository = patientProfileRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.templateCatalog = templateCatalog;
        this.doctorQuestions = doctorQuestions;
    }

    @Transactional
    public AuthResponse registerPatient(RegisterPatientRequest request) {
        String phone = request.phone().trim();
        if (userRepository.existsByPhone(phone)) {
            throw ApiException.conflict("A patient with this phone number already exists");
        }
        User user = userRepository.save(new User(null, phone,
                passwordEncoder.encode(request.password()), Role.PATIENT, request.fullName().trim()));
        patientProfileRepository.save(new PatientProfile(user.getId(), request.age(),
                request.gender().trim(), blankToNull(request.knownConditions())));
        return toResponse(user);
    }

    @Transactional
    public AuthResponse registerDoctor(RegisterDoctorRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw ApiException.conflict("A doctor with this email already exists");
        }
        User user = userRepository.save(new User(email, null,
                passwordEncoder.encode(request.password()), Role.DOCTOR, request.fullName().trim()));
        // Every new doctor starts with the default template; they can choose another one later.
        TemplateCatalog.SummaryTemplate template = templateCatalog.defaultTemplate();
        doctorProfileRepository.save(new DoctorProfile(user.getId(), request.specialization().trim(),
                request.hospitalName().trim(), template.id(), template.content()));
        // ...and five starter follow-up questions, which they can change or add to.
        doctorQuestions.addStarterQuestions(user.getId());
        return toResponse(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String username = request.username().trim();
        // An "@" means it's a doctor's email; otherwise treat it as a patient's phone number.
        var user = username.contains("@")
                ? userRepository.findByEmail(username.toLowerCase())
                : userRepository.findByPhone(username);
        return user
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .map(this::toResponse)
                .orElseThrow(() -> ApiException.unauthorized("Wrong username or password"));
    }

    private AuthResponse toResponse(User user) {
        return new AuthResponse(jwtService.createToken(user), user.getId(), user.getRole(), user.getFullName());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
