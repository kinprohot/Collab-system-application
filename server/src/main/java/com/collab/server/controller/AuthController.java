package com.collab.server.controller;

import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.LoginRequest;
import com.collab.common.dto.auth.RegisterRequest;
import com.collab.common.protocol.tcp.MessageType;
import com.collab.common.protocol.tcp.PacketEnvelope;
import com.collab.server.net.ClientSession;
import com.collab.server.net.SessionRegistry;
import com.collab.server.service.AuthService;

import java.util.Objects;

/**
 * TCP controller handling user registration and login authentication requests.
 */
public final class AuthController {

    private final AuthService authService;
    private final SessionRegistry sessionRegistry;

    public AuthController(AuthService authService, SessionRegistry sessionRegistry) {
        this.authService = Objects.requireNonNull(authService, "authService");
        this.sessionRegistry = Objects.requireNonNull(sessionRegistry, "sessionRegistry");
    }

    public void handleRegister(ClientSession session, PacketEnvelope req) {
        RegisterRequest body = req.payloadAs(RegisterRequest.class);
        AuthResponse res = authService.register(body.username(), body.displayName(), body.password(),
                session.getRemoteIp());
        session.authenticate(res.user(), res.sessionToken(), res.expiresAtEpochMs());
        sessionRegistry.bindUser(session);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.REGISTER_RES, res));
    }

    public void handleLogin(ClientSession session, PacketEnvelope req) {
        LoginRequest body = req.payloadAs(LoginRequest.class);
        AuthResponse res = authService.login(body.username(), body.password(), session.getRemoteIp());
        session.authenticate(res.user(), res.sessionToken(), res.expiresAtEpochMs());
        sessionRegistry.bindUser(session);
        session.send(PacketEnvelope.replyTo(req.requestId(), MessageType.LOGIN_RES, res));
    }
}
