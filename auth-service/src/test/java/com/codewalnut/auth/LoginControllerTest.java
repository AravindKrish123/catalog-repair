package com.codewalnut.auth;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class LoginControllerTest {
    private UserRepository users;
    private PasswordEncoder passwords;
    private TokenService tokens;
    private LoginController controller;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        passwords = mock(PasswordEncoder.class);
        tokens = mock(TokenService.class);
        controller = new LoginController(users, passwords, tokens);
    }

    @Test
    void rejectsWrongPasswordWithoutIssuingToken() {
        UserAccount account = new UserAccount("viewer", "stored-hash", "VIEWER");
        when(users.findById("viewer")).thenReturn(Optional.of(account));
        when(passwords.matches("wrong", "stored-hash")).thenReturn(false);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.login(new LoginController.LoginRequest("viewer", "wrong")));

        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatusCode());
        assertEquals("Invalid credentials", error.getReason());
        verifyNoInteractions(tokens);
    }

    @Test
    void rejectsUnknownUserWithSameCredentialError() {
        when(users.findById("unknown")).thenReturn(Optional.empty());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
            () -> controller.login(new LoginController.LoginRequest("unknown", "password")));

        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatusCode());
        assertEquals("Invalid credentials", error.getReason());
        verifyNoInteractions(passwords, tokens);
    }

    @Test
    void validPasswordIssuesTokenUsingStoredRole() {
        UserAccount account = new UserAccount("admin", "stored-hash", "ADMIN");
        when(users.findById("admin")).thenReturn(Optional.of(account));
        when(passwords.matches("correct", "stored-hash")).thenReturn(true);
        when(tokens.issue(account)).thenReturn("signed-token");

        LoginController.LoginResponse response =
            controller.login(new LoginController.LoginRequest("admin", "correct"));

        assertEquals("signed-token", response.accessToken());
        assertEquals("ADMIN", response.role());
        verify(tokens).issue(account);
    }
}
