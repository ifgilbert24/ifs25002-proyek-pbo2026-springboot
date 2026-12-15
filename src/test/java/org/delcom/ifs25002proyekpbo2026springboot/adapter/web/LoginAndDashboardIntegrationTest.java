package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LoginAndDashboardIntegrationTest {
    private static final Pattern HREF_PATTERN = Pattern.compile("href=\"([^\"]+)\"");

    @Autowired
    private MockMvc mockMvc;

    @Test
    void publicPathsMatchTargetAndReturnToWorksAfterLogin() throws Exception {
        MvcResult unauthProfile = mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"))
                .andReturn();
        MockHttpSession preSession = (MockHttpSession) unauthProfile.getRequest().getSession(false);

        MvcResult loginPage = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andReturn();
        String loginHtml = loginPage.getResponse().getContentAsString();
        assertThat(loginHtml).contains("<html lang=\"id\"");
        assertThat(loginHtml).contains("<meta name=\"description\"");
        assertThat(loginHtml).contains("id=\"login-username\"", "id=\"login-password\"", "id=\"login-submit\"");
        assertThat(loginHtml).doesNotContain("\u2014");
        assertThat(loginHtml).doesNotContain("fonts.googleapis.com");
        assertThat(loginHtml).doesNotContain("petugas1234");
        assertLinksInScope(loginHtml, false);

        MvcResult regPage = mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andReturn();
        assertLinksInScope(regPage.getResponse().getContentAsString(), false);

        // Login with email + rememberMe=true redirects back to saved /profile (LG-1, LG-7, LG-9)
        MvcResult loginPost = mockMvc.perform(post("/login")
                        .session(preSession)
                        .with(csrf())
                        .param("username", "petugas@siagap3k.local")
                        .param("password", "petugas1234")
                        .param("rememberMe", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/profile"))
                .andReturn();

        Cookie rememberCookie = loginPost.getResponse().getCookie("remember-me");
        assertThat(rememberCookie).isNotNull();
    }

    @Test
    void genericErrorAndFiveAttemptLockoutWork() throws Exception {
        MvcResult missingUserAttempt = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "tidak.ada.akun")
                        .param("password", "salah12345"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=1"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) missingUserAttempt.getRequest().getSession(false);
        String htmlMissing = mockMvc.perform(get("/login").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(htmlMissing).contains("Nama pengguna atau kata sandi tidak cocok.");

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/login")
                            .with(csrf())
                            .param("username", "kunci.uji")
                            .param("password", "salah12345"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login?error=1"));
        }

        MvcResult locked = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "kunci.uji")
                        .param("password", "salah12345"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=1"))
                .andReturn();
        MockHttpSession lockedSession = (MockHttpSession) locked.getRequest().getSession(false);
        String htmlLocked = mockMvc.perform(get("/login").session(lockedSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(htmlLocked).contains("Terlalu banyak percobaan masuk gagal");
    }

    @Test
    void demoLoginAndDashboardRoleViewsAndActionsWork() throws Exception {
        // LG-11 + DB-13 demo login enters as PETUGAS
        MvcResult demoResult = mockMvc.perform(post("/login/demo").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        MockHttpSession petugasSession = (MockHttpSession) demoResult.getRequest().getSession(false);

        String petugasDash = mockMvc.perform(get("/").session(petugasSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(petugasDash).contains("Kesehatan Stok");
        assertThat(petugasDash).contains("Perlu Dicek Hari Ini");
        assertThat(petugasDash).contains("data contoh");
        assertLinksInScope(petugasDash, true);

        // PETUGAS cannot access /users or approve procurement
        mockMvc.perform(get("/users").session(petugasSession)).andExpect(status().isForbidden());
        mockMvc.perform(post("/actions/procurement/1/decide").session(petugasSession).with(csrf()).param("approve", "true"))
                .andExpect(status().isForbidden());

        // PENGHUNI simplified view has zero prices and cannot resolve tasks
        MockHttpSession residentSession = signIn("penghuni", "penghuni1234");
        String residentDash = mockMvc.perform(get("/").session(residentSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(residentDash).contains("Catat Pemakaian");
        assertThat(residentDash).doesNotContain("Rekomendasi pengadaan");
        assertThat(residentDash).doesNotContain("Rp ");
        assertLinksInScope(residentDash, true);

        mockMvc.perform(post("/actions/task-resolve")
                        .session(residentSession)
                        .with(csrf())
                        .param("action", "ORDER")
                        .param("itemId", "1")
                        .param("boxId", "1")
                        .param("qty", "10"))
                .andExpect(status().isForbidden());

        // PEMBINA sees pending approvals and can approve
        MockHttpSession pembinaSession = signIn("pembina", "pembina1234");
        String pembinaDash = mockMvc.perform(get("/").session(pembinaSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(pembinaDash).contains("Menunggu Persetujuan");
        assertThat(pembinaDash).doesNotContain("Perlu Dicek Hari Ini");

        // ADMIN sees System Status, /users, and /profile
        MockHttpSession adminSession = signIn("admin", "admin");
        String adminDash = mockMvc.perform(get("/").session(adminSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(adminDash).contains("Status Sistem");
        assertLinksInScope(adminDash, true);

        String usersHtml = mockMvc.perform(get("/users").session(adminSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(usersHtml).contains("<span>Aktif</span>").doesNotContain("<span>Nonaktif</span>");
        assertLinksInScope(usersHtml, true);

        String profileHtml = mockMvc.perform(get("/profile").session(adminSession))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(profileHtml.split("Peran Anda saat ini", -1)).hasSize(2);
        assertLinksInScope(profileHtml, true);
    }

    @Test
    void registerResidentAndQuickUsageFefoWorks() throws Exception {
        mockMvc.perform(post("/register")
                        .with(csrf())
                        .param("username", "penghuni.baru")
                        .param("email", "baru@asrama.ac.id")
                        .param("displayName", "Penghuni Gedung A")
                        .param("password", "sandikuat123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?registered=1"));

        MockHttpSession residentSession = signIn("penghuni.baru", "sandikuat123");
        mockMvc.perform(post("/actions/usage")
                        .session(residentSession)
                        .with(csrf())
                        .param("boxId", "1")
                        .param("itemId", "1")
                        .param("qty", "1")
                        .param("reasonCategory", "Luka ringan"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        // AI-3 Assistant endpoint: JSON for AJAX calls, redirect fallback for non-JS form POST
        String medicalJson = mockMvc.perform(post("/actions/ai-ask")
                        .session(residentSession)
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("question", "Berapa dosis paracetamol untuk demam?"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(medicalJson).contains("\"blockedMedical\":true");

        String stockJson = mockMvc.perform(post("/actions/ai-ask")
                        .session(residentSession)
                        .with(csrf())
                        .header("Accept", "application/json")
                        .param("question", "Kotak mana yang stoknya aman?"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(stockJson).contains("\"blockedMedical\":false").doesNotContain("Rp ");

        mockMvc.perform(post("/actions/ai-ask")
                        .session(residentSession)
                        .with(csrf())
                        .param("question", "Kotak mana yang stoknya aman?"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }

    private MockHttpSession signIn(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", username)
                        .param("password", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private void assertLinksInScope(String html, boolean authenticated) {
        Matcher m = HREF_PATTERN.matcher(html);
        while (m.find()) {
            String href = m.group(1);
            if (href.startsWith("/css/") || href.startsWith("/js/") || href.equals("/favicon.svg") || href.startsWith("#")) {
                continue;
            }
            if (authenticated) {
                boolean allowed = href.equals("/")
                        || href.startsWith("/#")
                        || href.equals("/profile")
                        || href.startsWith("/profile#")
                        || href.equals("/users");
                assertThat(allowed)
                        .as("Authenticated href '%s' must stay within /, /profile, /users", href)
                        .isTrue();
            } else {
                boolean allowed = href.equals("/login") || href.equals("/register");
                assertThat(allowed)
                        .as("Public href '%s' must stay within /login, /register", href)
                        .isTrue();
            }
        }
    }
}
