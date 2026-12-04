package com.ticketbooking.auth.dto;

import com.ticketbooking.auth.entity.Role;
import com.ticketbooking.auth.entity.User;

public record UserProfileDto(
        Long id,
        String name,
        String email,
        Role role
) {
    public static UserProfileDto from(User user) {
        return new UserProfileDto(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole()
        );
    }
}
