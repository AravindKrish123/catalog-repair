package com.codewalnut.auth;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(LoginController.class)
@AutoConfigureMockMvc(addFilters = false)
class LoginApiTest {
    @Autowired private MockMvc mvc;
    @MockBean private UserRepository users;
    @MockBean private PasswordEncoder passwords;
    @MockBean private TokenService tokens;

    @Test
    void wrongPasswordReturnsUnauthorizedAndValidLoginUsesStoredRole() throws Exception {
        UserAccount viewer = new UserAccount("viewer", "bcrypt-hash", "VIEWER");
        when(users.findById("viewer")).thenReturn(Optional.of(viewer));
        when(passwords.matches("wrong", "bcrypt-hash")).thenReturn(false);
        when(passwords.matches("ViewerDemo123!", "bcrypt-hash")).thenReturn(true);
        when(tokens.issue(viewer)).thenReturn("signed-jwt");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"viewer\",\"password\":\"wrong\"}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"viewer\",\"password\":\"ViewerDemo123!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accessToken").value("signed-jwt"))
            .andExpect(jsonPath("$.role").value("VIEWER"));
    }

    @Test
    void loginRequiresNonblankUsernameAndPassword() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\" \",\"password\":\"\"}"))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(users, passwords, tokens);
    }
}
