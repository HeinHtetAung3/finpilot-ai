package com.finpilot.demo.api;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.finpilot.common.web.ClientAddresses;
import com.finpilot.demo.application.DemoSessionService;
import com.finpilot.demo.application.DemoSessionService.StartedSession;
import com.finpilot.security.DemoPrincipal;
import com.finpilot.security.SessionCookieService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/**
 * Demo session endpoints (docs/api-design.md §3.1). The session token travels only in the HttpOnly cookie;
 * the JSON body carries the identity and the CSRF token.
 */
@RestController
@RequestMapping("/api/v1/demo")
public class DemoSessionController {

    private final DemoSessionService sessions;
    private final SessionCookieService cookies;
    private final ClientAddresses clients;

    public DemoSessionController(DemoSessionService sessions, SessionCookieService cookies,
            ClientAddresses clients) {
        this.sessions = sessions;
        this.cookies = cookies;
        this.clients = clients;
    }

    /** Public: starts a demo. A caller with a valid session gets it replaced. */
    @PostMapping("/sessions")
    public ResponseEntity<SessionResponse> start(@AuthenticationPrincipal DemoPrincipal current,
            HttpServletRequest request) {
        StartedSession started = sessions.start(clients.of(request), current);
        return withCookie(ResponseEntity.status(HttpStatus.CREATED), started);
    }

    @GetMapping("/session")
    public SessionResponse current(@AuthenticationPrincipal DemoPrincipal principal) {
        return SessionResponse.from(sessions.current(principal));
    }

    @PutMapping("/session/actor")
    public ResponseEntity<SessionResponse> switchActor(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody SwitchActorRequest request) {
        return withCookie(ResponseEntity.ok(), sessions.switchActor(principal, request.actorId()));
    }

    /** Replaces the caller's workspace with fresh demo data; body must be {@code {"confirmation":"RESET"}}. */
    @PostMapping("/workspace/reset")
    public ResponseEntity<SessionResponse> resetWorkspace(@AuthenticationPrincipal DemoPrincipal principal,
            @Valid @RequestBody ResetWorkspaceRequest request) {
        return withCookie(ResponseEntity.ok(), sessions.resetWorkspace(principal));
    }

    @DeleteMapping("/session")
    public ResponseEntity<Void> end(@AuthenticationPrincipal DemoPrincipal principal) {
        sessions.end(principal);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.clearedCookie().toString())
                .build();
    }

    private ResponseEntity<SessionResponse> withCookie(ResponseEntity.BodyBuilder builder, StartedSession started) {
        return builder
                .header(HttpHeaders.SET_COOKIE, cookies.sessionCookie(started.token(), started.expiresAt()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(SessionResponse.from(started.snapshot()));
    }
}
