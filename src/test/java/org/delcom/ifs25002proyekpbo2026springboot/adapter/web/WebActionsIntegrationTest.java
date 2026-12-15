package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import org.delcom.ifs25002proyekpbo2026springboot.domain.port.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WebActionsIntegrationTest {
    private static final String LOGIN_URL = "/login";
    private static final String PROFILE_URL = "/profile";
    private static final String USERS_URL = "/users";
    private static final String PARAM_USERNAME = "username";
    private static final String PARAM_PASSWORD = "password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Test
    void authFlagsRegisterValidationAndSignedInRedirectsWork() throws Exception {
        String loggedOut = mockMvc.perform(get(LOGIN_URL + "?loggedout=1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(loggedOut).contains("Anda sudah keluar");

        String expired = mockMvc.perform(get(LOGIN_URL + "?expired=1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(expired).contains("Sesi berakhir");

        String registered = mockMvc.perform(get(LOGIN_URL + "?registered=1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(registered).contains("berhasil dibuat");

        // Invalid register returns register view with validation error.
        String invalidReg = mockMvc.perform(post("/register")
                        .with(csrf())
                        .param(PARAM_USERNAME, "ab")
                        .param("email", "bad")
                        .param("displayName", "User")
                        .param(PARAM_PASSWORD, "123"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(invalidReg).contains("Daftar");

        MockHttpSession session = signIn("petugas", "petugas1234");
        mockMvc.perform(get(LOGIN_URL).session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
        mockMvc.perform(get("/register").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void dashboardControllerPostEndpointsAndFiltersWork() throws Exception {
        MockHttpSession petugas = signIn("petugas", "petugas1234");
        MockHttpSession pembina = signIn("pembina", "pembina1234");

        String filtered = mockMvc.perform(get("/")
                        .session(petugas)
                        .param("weeks", "4")
                        .param("category", "Luka")
                        .param("refresh", "1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(filtered).contains("Pemakaian 4 Minggu");

        mockMvc.perform(post("/actions/report-issue")
                        .session(petugas)
                        .with(csrf())
                        .param("boxId", "1")
                        .param("itemId", "1")
                        .param("note", "Kemasan terbuka"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(post("/actions/task-resolve")
                        .session(petugas)
                        .with(csrf())
                        .param("action", "ORDER")
                        .param("itemId", "1")
                        .param("boxId", "1")
                        .param("qty", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(post("/actions/task-resolve")
                        .session(petugas)
                        .with(csrf())
                        .param("action", "UNKNOWN")
                        .param("itemId", "1")
                        .param("boxId", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(post("/actions/procurement/1/decide")
                        .session(pembina)
                        .with(csrf())
                        .param("approve", "true")
                        .param("note", "Disetujui uji"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(post("/actions/procurement/99999/decide")
                        .session(pembina)
                        .with(csrf())
                        .param("approve", "false"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(post("/actions/ai-feedback")
                        .session(petugas)
                        .with(csrf())
                        .param("helpful", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        // Blank question: 400 JSON when Accept=application/json, redirect otherwise.
        String errJson = mockMvc.perform(post("/actions/ai-ask")
                        .session(petugas)
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("question", "   "))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(errJson).contains("error");

        mockMvc.perform(post("/actions/ai-ask")
                        .session(petugas)
                        .with(csrf())
                        .param("question", "   "))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void profileAndAdminUserActionsWorkEndToEnd() throws Exception {
        mockMvc.perform(post("/register")
                        .with(csrf())
                        .param(PARAM_USERNAME, "temp.ubah")
                        .param("email", "temp.ubah@asrama.ac.id")
                        .param("displayName", "Penghuni Ubah")
                        .param(PARAM_PASSWORD, "sandikuat123"))
                .andExpect(status().is3xxRedirection());

        MockHttpSession tempSession = signIn("temp.ubah", "sandikuat123");

        // Mismatch confirm password + wrong current password + valid change.
        mockMvc.perform(post(PROFILE_URL + "/password")
                        .session(tempSession)
                        .with(csrf())
                        .param("currentPassword", "sandikuat123")
                        .param("newPassword", "sandibaruku12")
                        .param("confirmPassword", "berbeda12345"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(PROFILE_URL));

        mockMvc.perform(post(PROFILE_URL + "/password")
                        .session(tempSession)
                        .with(csrf())
                        .param("currentPassword", "salah123456")
                        .param("newPassword", "sandibaruku12")
                        .param("confirmPassword", "sandibaruku12"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(PROFILE_URL));

        mockMvc.perform(post(PROFILE_URL + "/password")
                        .session(tempSession)
                        .with(csrf())
                        .param("currentPassword", "sandikuat123")
                        .param("newPassword", "sandibaruku12")
                        .param("confirmPassword", "sandibaruku12"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(PROFILE_URL));

        signIn("temp.ubah", "sandibaruku12");
        mockMvc.perform(get("/akses-ditolak").session(tempSession))
                .andExpect(status().isForbidden());

        // Sample clear -> reset as ADMIN, plus AdminUserController create & toggle status.
        MockHttpSession admin = signIn("admin", "admin");
        mockMvc.perform(post("/actions/sample-data/clear").session(admin).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(PROFILE_URL));
        mockMvc.perform(post("/actions/sample-data/reset").session(admin).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(PROFILE_URL));

        mockMvc.perform(post(USERS_URL)
                        .session(admin)
                        .with(csrf())
                        .param(PARAM_USERNAME, "petugas.uji1")
                        .param("email", "petugas.uji1@asrama.ac.id")
                        .param("displayName", "Petugas Uji")
                        .param(PARAM_PASSWORD, "sandikuat123")
                        .param("role", "PETUGAS"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(USERS_URL));

        mockMvc.perform(post(USERS_URL)
                        .session(admin)
                        .with(csrf())
                        .param(PARAM_USERNAME, "petugas.uji2")
                        .param(PARAM_PASSWORD, "sandikuat123")
                        .param("role", "INVALID_ROLE"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(USERS_URL));

        Long createdId = userRepository.findByUsername("petugas.uji1").orElseThrow().id();
        mockMvc.perform(post(USERS_URL + "/" + createdId + "/status").session(admin).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(USERS_URL));
        mockMvc.perform(post(USERS_URL + "/" + createdId + "/status").session(admin).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(USERS_URL));

        Long adminId = userRepository.findByUsername("admin").orElseThrow().id();
        mockMvc.perform(post(USERS_URL + "/" + adminId + "/status").session(admin).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(USERS_URL));
    }

    private MockHttpSession signIn(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post(LOGIN_URL)
                        .with(csrf())
                        .param(PARAM_USERNAME, username)
                        .param(PARAM_PASSWORD, password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
}
