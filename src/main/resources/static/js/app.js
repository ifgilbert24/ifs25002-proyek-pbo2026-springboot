(function () {
    var THEME_KEY = "siagap3k-theme";
    var SIDEBAR_KEY = "siagap3k-sidebar-collapsed";

    function resolveTheme(pref) {
        if (pref === "light" || pref === "dark") {
            return pref;
        }
        return window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches
            ? "dark"
            : "light";
    }

    function applyTheme(pref) {
        var normalized = (pref === "light" || pref === "dark" || pref === "system") ? pref : "system";
        var resolved = resolveTheme(normalized);
        document.documentElement.setAttribute("data-theme", resolved);
        document.documentElement.setAttribute("data-theme-pref", normalized);
        try {
            localStorage.setItem(THEME_KEY, normalized);
        } catch (e) {
            // Storage unavailable in strict private mode; session state still updates.
        }
        syncThemeControls(normalized, resolved);
    }

    function syncThemeControls(pref, resolved) {
        document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
            var isDark = resolved === "dark";
            btn.setAttribute("aria-pressed", String(isDark));
            btn.setAttribute("aria-label", isDark ? "Mode Gelap, ganti ke mode terang" : "Mode Terang, ganti ke mode gelap");
            var labelEl = btn.querySelector("[data-theme-label]");
            if (labelEl) {
                labelEl.textContent = isDark ? "Mode Gelap" : "Mode Terang";
            }
        });

        document.querySelectorAll("[data-theme-choice]").forEach(function (btn) {
            var active = btn.getAttribute("data-theme-choice") === pref;
            btn.setAttribute("aria-pressed", String(active));
            btn.classList.toggle("is-active", active);
        });
    }

    function initThemeControls() {
        var currentPref = document.documentElement.getAttribute("data-theme-pref") || "system";
        var currentResolved = document.documentElement.getAttribute("data-theme") || resolveTheme(currentPref);
        syncThemeControls(currentPref, currentResolved);

        document.querySelectorAll("[data-theme-toggle]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                var active = document.documentElement.getAttribute("data-theme");
                applyTheme(active === "dark" ? "light" : "dark");
            });
        });

        document.querySelectorAll("[data-theme-choice]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                applyTheme(btn.getAttribute("data-theme-choice"));
            });
        });

        if (window.matchMedia) {
            var media = window.matchMedia("(prefers-color-scheme: dark)");
            media.addEventListener("change", function () {
                var pref = document.documentElement.getAttribute("data-theme-pref") || "system";
                if (pref === "system") {
                    applyTheme("system");
                }
            });
        }
    }

    function initSidebarToggle() {
        var shell = document.querySelector("[data-app-shell]");
        var toggle = document.querySelector("[data-sidebar-toggle]");
        if (!shell || !toggle) {
            return;
        }
        try {
            if (localStorage.getItem(SIDEBAR_KEY) === "true") {
                shell.classList.add("is-collapsed");
                toggle.setAttribute("aria-expanded", "false");
            }
        } catch (e) {
            // Ignore unavailable storage.
        }
        toggle.addEventListener("click", function () {
            var collapsed = shell.classList.toggle("is-collapsed");
            toggle.setAttribute("aria-expanded", String(!collapsed));
            try {
                localStorage.setItem(SIDEBAR_KEY, String(collapsed));
            } catch (e) {
                // Ignore unavailable storage.
            }
        });
    }

    function initDialogs() {
        var lastTrigger = null;

        document.querySelectorAll("[data-dialog-open]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                var id = btn.getAttribute("data-dialog-open");
                var dialog = document.getElementById(id);
                if (dialog && typeof dialog.showModal === "function") {
                    lastTrigger = btn;
                    dialog.showModal();
                    var firstInput = dialog.querySelector("[data-dialog-focus]")
                            || dialog.querySelector("input:not([type='hidden']), select, button:not([data-dialog-close])");
                    if (firstInput) {
                        firstInput.focus();
                    }
                    var chatLog = dialog.querySelector("#ai-chat-log");
                    if (chatLog) {
                        chatLog.scrollTop = chatLog.scrollHeight;
                    }
                }
            });
        });

        document.querySelectorAll("dialog").forEach(function (dialog) {
            if (dialog.getAttribute("data-auto-open") === "true" && typeof dialog.showModal === "function") {
                dialog.showModal();
            }
            dialog.querySelectorAll("[data-dialog-close]").forEach(function (closeBtn) {
                closeBtn.addEventListener("click", function () {
                    dialog.close();
                });
            });
            dialog.addEventListener("click", function (event) {
                if (event.target === dialog) {
                    dialog.close();
                }
            });
            dialog.addEventListener("close", function () {
                if (lastTrigger && typeof lastTrigger.focus === "function") {
                    lastTrigger.focus();
                }
            });
        });
    }

    function initPasswordFeatures() {
        document.querySelectorAll("[data-password-toggle]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                var targetId = btn.getAttribute("data-password-toggle");
                var input = document.getElementById(targetId);
                if (!input) {
                    return;
                }
                var show = input.type === "password";
                input.type = show ? "text" : "password";
                btn.setAttribute("aria-pressed", String(show));
                btn.setAttribute("aria-label", show ? "Sembunyikan kata sandi" : "Tampilkan kata sandi");
            });
        });

        document.querySelectorAll("[data-capslock-target]").forEach(function (input) {
            var targetId = input.getAttribute("data-capslock-target");
            var warning = document.getElementById(targetId);
            if (!warning) {
                return;
            }
            function checkCaps(event) {
                if (typeof event.getModifierState === "function") {
                    warning.hidden = !event.getModifierState("CapsLock");
                }
            }
            input.addEventListener("keydown", checkCaps);
            input.addEventListener("keyup", checkCaps);
            input.addEventListener("blur", function () {
                warning.hidden = true;
            });
        });
    }

    function initLoginValidation() {
        var form = document.querySelector("[data-login-form]");
        if (!form) {
            return;
        }
        var userInput = document.getElementById("login-username") || document.getElementById("username");
        var passInput = document.getElementById("login-password") || document.getElementById("password");
        var userError = document.getElementById("username-error");
        var passError = document.getElementById("password-error");

        function clearError(input, errorEl) {
            if (input) {
                input.removeAttribute("aria-invalid");
            }
            if (errorEl) {
                errorEl.textContent = "";
                errorEl.hidden = true;
            }
        }

        if (userInput) {
            userInput.addEventListener("input", function () {
                clearError(userInput, userError);
            });
        }
        if (passInput) {
            passInput.addEventListener("input", function () {
                clearError(passInput, passError);
            });
        }

        form.addEventListener("submit", function (event) {
            var firstInvalid = null;
            clearError(userInput, userError);
            clearError(passInput, passError);

            if (userInput && userInput.value.trim() === "") {
                if (userError) {
                    userError.textContent = "Nama pengguna atau email wajib diisi.";
                    userError.hidden = false;
                }
                userInput.setAttribute("aria-invalid", "true");
                firstInvalid = userInput;
            }

            if (passInput && passInput.value === "") {
                if (passError) {
                    passError.textContent = "Kata sandi wajib diisi.";
                    passError.hidden = false;
                }
                passInput.setAttribute("aria-invalid", "true");
                if (!firstInvalid) {
                    firstInvalid = passInput;
                }
            }

            if (firstInvalid) {
                event.preventDefault();
                firstInvalid.focus();
            }
        });
    }

    function initDashboardControls() {
        document.querySelectorAll("[data-auto-submit] select").forEach(function (select) {
            select.addEventListener("change", function () {
                if (select.form) {
                    select.form.submit();
                }
            });
        });

        document.querySelectorAll("[data-refresh-page]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                window.location.reload();
            });
        });

        var searchInput = document.querySelector("[data-dashboard-search]");
        if (searchInput) {
            searchInput.addEventListener("input", function () {
                var query = searchInput.value.trim().toLowerCase();
                document.querySelectorAll("[data-filter-item]").forEach(function (el) {
                    var text = (el.getAttribute("data-filter-text") || "").toLowerCase();
                    el.hidden = query !== "" && text.indexOf(query) === -1;
                });
            });

            document.addEventListener("keydown", function (event) {
                if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
                    event.preventDefault();
                    searchInput.focus();
                }
            });
        }
    }

    function initAiCopilot() {
        var form = document.getElementById("ai-ask-form");
        var input = document.getElementById("ai-question-input");
        var log = document.getElementById("ai-chat-log");
        if (!form || !input || !log) {
            return;
        }
        var submitBtn = form.querySelector("button[type='submit']");

        function appendBubble(kind, text, basis, aiGenerated, blockedMedical) {
            var item = document.createElement("div");
            item.className = "ai-bubble " + (kind === "user" ? "ai-bubble-user" : "ai-bubble-assistant");
            if (blockedMedical) {
                item.classList.add("ai-bubble-warn");
            }

            var p = document.createElement("p");
            p.textContent = text;
            item.appendChild(p);

            if (kind === "assistant" && basis) {
                var meta = document.createElement("div");
                meta.className = "ai-bubble-meta";

                var modeSpan = document.createElement("span");
                modeSpan.className = "ai-meta-tag";
                modeSpan.textContent = blockedMedical ? "Penjagaan Medis" : (aiGenerated ? "AI Aktif" : "Deterministik");
                meta.appendChild(modeSpan);

                var basisSpan = document.createElement("span");
                basisSpan.className = "ai-meta-basis";
                basisSpan.textContent = "Dasar data: " + basis;
                meta.appendChild(basisSpan);

                item.appendChild(meta);
            }

            log.appendChild(item);
            log.scrollTop = log.scrollHeight;
            return item;
        }

        function sendQuestion(questionText) {
            var trimmed = questionText.trim();
            if (!trimmed) {
                input.focus();
                return;
            }
            appendBubble("user", trimmed, null, false, false);
            input.value = "";

            var loadingBubble = appendBubble("assistant", "Memeriksa data stok...", null, false, false);
            loadingBubble.classList.add("ai-bubble-loading");
            if (submitBtn) {
                submitBtn.disabled = true;
                submitBtn.textContent = "Menjawab...";
            }

            var csrfTokenMeta = document.querySelector("meta[name='_csrf']");
            var csrfHeaderMeta = document.querySelector("meta[name='_csrf_header']");
            var headers = {
                "Content-Type": "application/x-www-form-urlencoded;charset=UTF-8",
                "Accept": "application/json",
                "X-Requested-With": "fetch"
            };
            if (csrfTokenMeta && csrfHeaderMeta) {
                headers[csrfHeaderMeta.getAttribute("content")] = csrfTokenMeta.getAttribute("content");
            }

            fetch(form.getAttribute("action"), {
                method: "POST",
                headers: headers,
                body: new URLSearchParams({ question: trimmed }).toString()
            })
                .then(function (res) {
                    var contentType = res.headers.get("content-type") || "";
                    if (contentType.indexOf("application/json") === -1) {
                        throw new Error("Respons bukan JSON");
                    }
                    return res.json().then(function (data) {
                        return { ok: res.ok, data: data };
                    });
                })
                .then(function (result) {
                    loadingBubble.remove();
                    if (!result.ok) {
                        appendBubble("assistant", result.data.error || "Permintaan tidak dapat diproses.", null, false, false);
                        return;
                    }
                    appendBubble(
                        "assistant",
                        result.data.answer,
                        result.data.basis,
                        Boolean(result.data.aiGenerated),
                        Boolean(result.data.blockedMedical)
                    );
                })
                .catch(function () {
                    loadingBubble.remove();
                    appendBubble("assistant", "Terjadi gangguan jaringan saat menghubungi asisten.", null, false, false);
                })
                .finally(function () {
                    if (submitBtn) {
                        submitBtn.disabled = false;
                        submitBtn.textContent = "Tanya";
                    }
                    input.focus();
                });
        }

        form.addEventListener("submit", function (event) {
            event.preventDefault();
            sendQuestion(input.value);
        });

        document.querySelectorAll("[data-ai-chip]").forEach(function (chip) {
            chip.addEventListener("click", function () {
                sendQuestion(chip.getAttribute("data-ai-chip") || "");
            });
        });
    }

    function initSubmitLoading() {
        document.querySelectorAll("form").forEach(function (form) {
            if (form.id === "ai-ask-form") {
                return;
            }
            form.addEventListener("submit", function (event) {
                if (event.defaultPrevented) {
                    return;
                }
                var submitBtn = form.querySelector("button[type='submit']");
                if (!submitBtn || submitBtn.disabled) {
                    return;
                }
                submitBtn.disabled = true;
                submitBtn.setAttribute("aria-busy", "true");
                var busyLabel = submitBtn.getAttribute("data-busy-text");
                if (busyLabel) {
                    submitBtn.textContent = busyLabel;
                }
            });
        });
    }

    function initToasts() {
        document.querySelectorAll("[data-toast]").forEach(function (toast) {
            var closeBtn = toast.querySelector("[data-toast-close]");
            if (closeBtn) {
                closeBtn.addEventListener("click", function () {
                    toast.remove();
                });
            }
            window.setTimeout(function () {
                if (toast.isConnected) {
                    toast.remove();
                }
            }, 6000);
        });
    }

    document.addEventListener("DOMContentLoaded", function () {
        initThemeControls();
        initSidebarToggle();
        initDialogs();
        initPasswordFeatures();
        initLoginValidation();
        initDashboardControls();
        initAiCopilot();
        initSubmitLoading();
        initToasts();
    });
})();
