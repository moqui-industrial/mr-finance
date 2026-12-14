// Keep the framework's native sign-in, second factor, account storage and app navigation.
// A connection check is optional. It never receives credentials and cannot gate sign-in.
(function (moqui) {
    "use strict";
    const savedKey = "finance.httpsServer";
    const entry = moqui.qvtBundled["Shell/SignIn"];
    const make = entry.make.bind(entry);

    function address(text) {
        const input = text.trim();
        if (!input || /[\\\s@?#]/.test(input)) return "";
        try {
            const url = new URL(input.includes("://") ? input : "https://" + input);
            if (url.protocol !== "https:" || !url.hostname || url.username || url.password) return "";
            const path = url.pathname.replace(/\/+$/, "").replace(/\/(?:q?apps)\/Finance(?:\/Overview)?$/, "");
            return url.host + path;
        } catch (_) { return ""; }
    }

    function explain(detail) {
        const error = String(detail && detail.message || detail || "");
        const code = /os error (\d+)\b/i.exec(error);
        const suffix = code ? " (Android " + code[1] + ")" : "";
        if (/certificate|not trusted|secure connection|invalid peer|tls handshake/i.test(error))
            return "Secure connection failed. Verify the server name, phone clock and certificate.";
        if (/os error (1|13)\b|permission denied|operation not permitted/i.test(error))
            return "Network access was denied. Check Android’s network permissions for Mr. Finance." + suffix;
        if (/no route|network is unreachable|host is unreachable|os error (101|113)\b/i.test(error))
            return "No network route to the server. Check your VPN’s app list for Mr. Finance." + suffix;
        if (/lookup|resolve|dns error|name or service not known/i.test(error))
            return "Check Android Settings → Apps → Mr. Finance → Permissions → Network. If access is allowed, check the server name and DNS." + suffix;
        if (/refused|os error 111\b/i.test(error))
            return "The server refused the connection. Check the address and port." + suffix;
        if (/timed out|timeout|did not answer/i.test(error))
            return "The connection timed out. If you use Tailscale, check App split tunneling and include Mr. Finance." + suffix;
        if (/could not be reached|error sending request|transport/i.test(error))
            return "Couldn’t connect. Use Test connection to check this app’s network access." + suffix;
        return "";
    }

    entry.make = function (Vue) {
        const result = make(Vue);
        const screen = result.component;
        const original = screen.data;
        const h = Vue.h;
        screen.data = function () {
            const base = original.call(this);
            let saved = "";
            try { saved = address(window.localStorage.getItem(savedKey) || ""); } catch (_) {}
            if (!base.server && !this.asked) base.server = saved;
            return Object.assign(base, {
                remember: !!saved && saved === address(base.server),
                deviceMode: base.deviceMode || "shared", reveal: false,
                checkId: 0, checking: false, status: "", initialFailure: this.failed || ""
            });
        };
        screen.mounted = function () {
            this.clearReveal = () => { if (document.hidden) this.reveal = false; };
            document.addEventListener("visibilitychange", this.clearReveal);
        };
        const cleanup = screen.beforeUnmount;
        screen.beforeUnmount = function () {
            this.checkId++;
            document.removeEventListener("visibilitychange", this.clearReveal);
            cleanup.call(this);
        };
        Object.assign(screen.methods, {
            savePreference(remember) {
                this.remember = remember;
                try {
                    if (remember && address(this.server)) window.localStorage.setItem(savedKey, address(this.server));
                    else window.localStorage.removeItem(savedKey);
                } catch (_) { this.remember = false; }
            },
            resetCheck() {
                this.checkId++;
                this.status = "";
                this.checking = false;
                this.error = this.initialFailure = "";
            },
            async checkServer() {
                if (this.busy || this.checking || this.codeAsk) return;
                this.resetCheck();
                const server = address(this.server);
                if (!server) {
                    this.error = "Enter a valid HTTPS server address.";
                    return;
                }
                const id = this.checkId;
                this.checking = true;
                let timer;
                try {
                    await Promise.race([
                        window.moquiDesktop.ssoProviders(server),
                        new Promise((_, reject) => {
                            timer = setTimeout(() => reject(new Error("Connection timed out")), 12000);
                        })
                    ]);
                    if (id === this.checkId) this.status = "Server responded. Sign in to open your books.";
                } catch (err) {
                    if (id !== this.checkId) return;
                    this.error = explain(err) || "The connection test failed. You can still try signing in.";
                } finally {
                    clearTimeout(timer);
                    if (id === this.checkId) this.checking = false;
                }
            },
            signInHere() {
                if (this.busy || !this.ready) return;
                this.resetCheck();
                this.reveal = false;
                if (!this.codeAsk) {
                    const server = address(this.server);
                    if (!server) {
                        this.error = "Enter a valid HTTPS server address.";
                        return;
                    }
                    this.server = server;
                    if (this.remember) this.savePreference(true);
                    if (this.savedPersonal) this.deviceMode = "personal";
                }
                this.submit();
            }
        });
        screen.computed.savedPersonal = function () {
            return this.accounts.some(a => a.deviceMode === "personal" &&
                a.username === this.username.trim() && address(a.server) === address(this.server));
        };
        screen.render = function () {
            const vm = this;
            const button = (title, action, disabled = false) =>
                h("button", { type: "button", class: "mf-link", disabled: disabled || vm.busy, onClick: action }, title);
            const field = (label, key, attrs, extra) => h("div", { class: "mf-field" }, [
                h("label", { for: "mf-" + key }, label),
                h("div", { class: "mf-input" }, [
                    h("input", { id: "mf-" + key, key, value: vm[key], disabled: vm.busy,
                        autocapitalize: "none", autocorrect: "off", spellcheck: false,
                        onInput: e => {
                            if (key === "server") {
                                vm.resetCheck();
                                vm.password = "";
                                vm.reveal = false;
                            }
                            vm[key] = e.target.value;
                            vm.error = vm.initialFailure = "";
                        }, ...attrs }), extra
                ])
            ]);
            const checkbox = (label, checked, change) => h("label", { class: "mf-remember" }, [
                h("input", { type: "checkbox", checked, disabled: vm.busy, onChange: e => change(e.target.checked) }), label
            ]);
            const failure = vm.error || vm.initialFailure;
            const items = vm.codeAsk ? [
                h("p", vm.codeAsk.text),
                field("Verification code", "code", { autocomplete: "one-time-code", enterkeyhint: "go" }),
                ...(vm.codeAsk.sendable || []).map(f => button("Send code to " + f.label, () => vm.sendCode(f.id))),
                vm.sent && h("p", { role: "status" }, "Code sent")
            ] : [
                field("Server", "server", { placeholder: "example.com", inputmode: "url", autocomplete: "url", enterkeyhint: "next" }),
                field("Username", "username", { autocomplete: "username", enterkeyhint: "next" }),
                field("Password", "password", { type: vm.reveal ? "text" : "password",
                    autocomplete: "current-password", enterkeyhint: "go" },
                    button(vm.reveal ? "Hide" : "Show", () => { vm.reveal = !vm.reveal; })),
                checkbox("Remember server address", vm.remember, vm.savePreference),
                vm.savedPersonal ? h("p", "This account keeps data on this phone. Remove the account to clear it.") :
                    vm.asksMode && checkbox("Keep account data after sign-out", vm.deviceMode === "personal",
                        checked => { vm.deviceMode = checked ? "personal" : "shared"; })
            ];
            return h("main", { class: "mf-entry" }, [
                h("div", { class: "mf-brand" }, [h("img", { src: "/shell/butler.png", alt: "" }), "Mr. Finance"]),
                h("form", { key: vm.codeAsk ? "code" : "login", onSubmit: e => {
                    e.preventDefault();
                    vm.signInHere();
                } }, [
                    h("h1", vm.codeAsk ? "Verify your sign-in" : "Sign in"),
                    ...items,
                    failure && h("p", { role: "alert", class: "mf-alert" }, explain(failure) || failure),
                    vm.status && h("p", { role: "status", class: "mf-status" }, vm.status),
                    h("button", { type: "submit", class: "mf-primary", disabled: !vm.ready || vm.busy },
                        vm.busy ? "Signing in…" : vm.codeAsk ? "Verify" : "Sign in"),
                    vm.codeAsk ? button("Back", vm.back) : null
                ]),
                h("footer", [
                    vm.canCancel && button("Cancel", vm.cancel),
                    !vm.codeAsk && button(vm.checking ? "Checking…" : "Test connection", vm.checkServer, vm.checking || !vm.server.trim()),
                    button("Privacy", vm.openPrivacy)
                ]),
                !vm.codeAsk && vm.accounts.map(a => h("div", { class: "mf-host", key: a.id }, [
                    button((a.display || a.username) + " · " + (a.serverName || a.server), () => {
                        vm.resetCheck();
                        vm.reveal = false;
                        vm.choose(a);
                    }),
                    button("Remove", () => vm.remove(a))
                ]))
            ]);
        };
        return result;
    };
})(globalThis.moqui);
