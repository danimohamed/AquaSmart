package com.aquasmart.common.config;

/**
 * Helpers for optional, environment-provided credentials.
 */
final class BlankPassword {

    /**
     * BCrypt hash of a value that is not a usable password: when no credential
     * is configured the account stays locked instead of the API being open.
     */
    static final String DISABLED = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private BlankPassword() {
    }

    static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
