package com.emailmessenger.api;

import com.emailmessenger.auth.ClientIp;
import com.emailmessenger.auth.PasswordResetService;
import com.emailmessenger.auth.SignedInDeviceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ApiAuthController {

    private final ApiAuthService auth;
    private final SignedInDeviceService devices;
    private final PasswordResetService passwordReset;

    ApiAuthController(ApiAuthService auth, SignedInDeviceService devices,
                      PasswordResetService passwordReset) {
        this.passwordReset = passwordReset;
        this.auth = auth;
        this.devices = devices;
    }

    @PostMapping("/auth/login")
    ApiDtos.LoginResponse login(@Valid @RequestBody ApiDtos.LoginRequest request, HttpServletRequest http) {
        return auth.login(request, ClientIp.from(http));
    }

    // Same answer whatever the outcome, so the endpoint cannot enumerate accounts.
    @PostMapping("/auth/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgotPassword(@Valid @RequestBody ApiDtos.ForgotPasswordRequest request) {
        passwordReset.requestReset(request.email());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@AuthenticationPrincipal ApiPrincipal principal) {
        devices.revoke(principal.userId(), principal.tokenId());
    }

    @GetMapping("/me")
    ApiDtos.MeResponse me(@AuthenticationPrincipal ApiPrincipal principal) {
        return auth.me(principal);
    }
}
