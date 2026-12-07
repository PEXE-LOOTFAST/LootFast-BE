package com.lootfast.backend.security;

import com.lootfast.backend.user.entity.UserRole;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Nguồn chân lý duy nhất: role nào được làm thao tác nào. */
public final class RolePermissions {

    private static final Map<UserRole, Set<Permission>> GRANTS = Map.of(
            UserRole.ADMIN, EnumSet.allOf(Permission.class),
            UserRole.STAFF, EnumSet.of(
                    Permission.SUPPORT_TICKET_HANDLE,
                    Permission.MERCHANT_APPLICATION_REVIEW,
                    Permission.DEAL_IMAGE_MODERATE,
                    Permission.REVIEW_MODERATE
            ),
            UserRole.MERCHANT, EnumSet.noneOf(Permission.class),
            UserRole.BUYER, EnumSet.noneOf(Permission.class)
    );

    private RolePermissions() {
    }

    public static Set<Permission> of(Collection<UserRole> roles) {
        EnumSet<Permission> result = EnumSet.noneOf(Permission.class);
        for (UserRole role : roles) {
            result.addAll(GRANTS.getOrDefault(role, Set.of()));
        }
        return result;
    }

    public static boolean grants(Collection<UserRole> roles, Permission permission) {
        return of(roles).contains(permission);
    }
}
