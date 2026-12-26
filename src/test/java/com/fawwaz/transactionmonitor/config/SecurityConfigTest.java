package com.fawwaz.transactionmonitor.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class SecurityConfigTest {
    @Test
    void blankCredentialsCannotCreateLocalIdentities() {
        var config = new SecurityConfig();
        var encoder = config.passwordEncoder();
        assertThrows(IllegalArgumentException.class,
                () -> config.userDetailsService("analyst", " ", "ingest", "test", encoder));
        assertThrows(IllegalArgumentException.class,
                () -> config.userDetailsService("analyst", "test", "ingest", "", encoder));
    }
}
