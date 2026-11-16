package com.finpilot.security;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Spring Security {@code Authentication} for a valid demo session. Authorities are {@code ROLE_<DemoRole>}. */
public class DemoAuthentication extends AbstractAuthenticationToken {

    private final DemoPrincipal principal;

    public DemoAuthentication(DemoPrincipal principal) {
        super(principal.roles().stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role.name())).toList());
        this.principal = principal;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return ""; // the token is never kept in memory beyond the filter
    }

    @Override
    public DemoPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return principal.actorId().toString();
    }
}
