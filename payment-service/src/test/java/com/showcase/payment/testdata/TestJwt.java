package com.showcase.payment.testdata;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * Test JWT tokens with the same authorities the JwtAuthoritiesConverter produces.
 */
public final class TestJwt {

    private TestJwt() {
    }

    /** ADMIN with read and write access to payments. */
    public static JwtRequestPostProcessor admin() {
        return jwt().jwt(token -> token.subject("admin")).authorities(
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("payment:read"),
                new SimpleGrantedAuthority("payment:write"));
    }

    /** Customer who can view and pay. */
    public static JwtRequestPostProcessor customer() {
        return jwt().jwt(token -> token.subject("customer")).authorities(
                new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("payment:read"),
                new SimpleGrantedAuthority("payment:write"));
    }

    /** User who can only view payments. */
    public static JwtRequestPostProcessor reader() {
        return jwt().jwt(token -> token.subject("reader")).authorities(
                new SimpleGrantedAuthority("ROLE_USER"),
                new SimpleGrantedAuthority("payment:read"));
    }
}
