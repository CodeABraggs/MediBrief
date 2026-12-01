package com.medibrief.auth.dto;

import com.medibrief.user.Role;

public record AuthResponse(String token, Long userId, Role role, String fullName) {
}
