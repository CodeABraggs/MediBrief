package com.medibrief.doctor;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/doctors (role PATIENT): doctors the patient can choose from. */
@RestController
public class DoctorDirectoryController {

    private final DoctorDirectoryService doctorDirectoryService;

    public DoctorDirectoryController(DoctorDirectoryService doctorDirectoryService) {
        this.doctorDirectoryService = doctorDirectoryService;
    }

    @GetMapping("/api/doctors")
    public List<DoctorListItem> listDoctors() {
        return doctorDirectoryService.listDoctors();
    }
}
