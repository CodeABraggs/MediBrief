package com.medibrief.security;

import com.medibrief.user.Role;

/**
 * The logged-in user, taken from the JWT. Controllers receive it with
 * {@code @AuthenticationPrincipal AuthUser user}.
 */
public record AuthUser(Long id, Role role) {
}
