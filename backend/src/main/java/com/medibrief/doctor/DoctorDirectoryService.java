package com.medibrief.doctor;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.medibrief.user.DoctorProfile;
import com.medibrief.user.DoctorProfileRepository;
import com.medibrief.user.Role;
import com.medibrief.user.User;
import com.medibrief.user.UserRepository;

/** Lists doctors so a patient can pick one for a visit. */
@Service
public class DoctorDirectoryService {

    private final UserRepository userRepository;
    private final DoctorProfileRepository doctorProfileRepository;

    public DoctorDirectoryService(UserRepository userRepository, DoctorProfileRepository doctorProfileRepository) {
        this.userRepository = userRepository;
        this.doctorProfileRepository = doctorProfileRepository;
    }

    @Transactional(readOnly = true)
    public List<DoctorListItem> listDoctors() {
        List<User> doctors = userRepository.findByRoleOrderByFullNameAsc(Role.DOCTOR);
        Map<Long, DoctorProfile> profiles = doctorProfileRepository
                .findAllById(doctors.stream().map(User::getId).toList())
                .stream()
                .collect(Collectors.toMap(DoctorProfile::getUserId, Function.identity()));

        return doctors.stream()
                .map(d -> {
                    DoctorProfile p = profiles.get(d.getId());
                    return new DoctorListItem(d.getId(), d.getFullName(),
                            p == null ? null : p.getSpecialization(),
                            p == null ? null : p.getHospitalName());
                })
                .toList();
    }
}
