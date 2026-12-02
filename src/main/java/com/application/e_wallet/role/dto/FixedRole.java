package com.application.e_wallet.role.dto;

import java.util.List;

/** The agent or customer role as the Roles screen shows it: read only, set by the system. */
public record FixedRole(String name, String description, long userCount, List<PermissionItem> permissions) {
}
