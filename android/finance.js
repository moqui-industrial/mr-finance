// Customize the bundled sign-in screen. Authentication and MFA stay in the native client.
(function (moqui) {
    "use strict";
    const savedKey = "finance.httpsServer";
    const entry = moqui.qvtBundled["Shell/SignIn"];
    const make = entry.make.bind(entry);
    const connectionError = /could not be reached|timed out|did not answer|not secure|does not trust|certificate|connection|transport|error sending request/i;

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

    entry.make = function (Vue) {
        const result = make(Vue);
        const screen = result.component;
        const original = screen.data;
        const h = Vue.h;
        screen.data = function () {
            const base = original.call(this);
            let saved = "";
            try { saved = address(window.localStorage.getItem(savedKey) || ""); } catch (_) {}
            const resume = !!base.server;
            if (!resume && !this.asked) base.server = saved;
            return Object.assign(base, {
                resume, remember: !!saved && saved === base.server, browserError: "", opening: false,
                deviceMode: base.deviceMode || "shared", phase: "address",
                reason: "", checked: "", reveal: false, checkId: 0,
                initialFailure: this.failed || "", retryOnReturn: false
            });
        };
        screen.mounted = function () {
            if (this.resume && !this.asked) this.checkServer();
            this.clearReveal = () => { if (document.hidden) this.reveal = false; };
            document.addEventListener("visibilitychange", this.clearReveal);
            this.resumeCheck = () => {
                if (!document.hidden && this.retryOnReturn && this.phase === "offline") this.checkServer();
            };
            document.addEventListener("visibilitychange", this.resumeCheck);
        };
        const cleanup = screen.beforeUnmount;
        screen.beforeUnmount = function () {
            this.checkId++;
            document.removeEventListener("visibilitychange", this.resumeCheck);
            document.removeEventListener("visibilitychange", this.clearReveal);
            cleanup.call(this);
        };
        screen.watch.error = function (message) {
            if (connectionError.test(message)) {
                this.back();
                this.offline(message);
            }
        };
        Object.assign(screen.methods, {
            savePreference(remember) {
                this.remember = remember;
                try {
                    if (remember) window.localStorage.setItem(savedKey, address(this.server));
                    else window.localStorage.removeItem(savedKey);
                } catch (_) { this.remember = false; }
            },
            async openFinance() {
                if (this.opening || this.busy || this.reason === "tls") return;
                const server = address(this.server);
                if (!server) {
                    this.reason = "Enter a server name or an HTTPS Finance link.";
                    return;
                }
                this.checkId++;
                this.retryOnReturn = false;
                this.server = server;
                this.phase = "address";
                this.password = this.code = this.browserError = this.reason = "";
                this.reveal = false;
                this.opening = true;
                if (this.remember) this.savePreference(true);
                try {
                    await window.moquiDesktop.openExternal("https://" + server + "/qapps/Finance/Overview");
                } catch (_) {
                    this.browserError = "Couldn’t open a browser. Open this link in your browser: https://" + server + "/qapps/Finance/Overview";
                } finally { this.opening = false; }
            },
            editAddress() {
                this.checkId++;
                this.back();
                this.browserError = "";
                this.initialFailure = this.password = this.username = this.checked = this.reason = "";
                this.providers = [];
                this.phase = "address";
                this.reveal = this.retryOnReturn = false;
            },
            offline(detail) {
                this.phase = "offline";
                this.reason = /certificate|not secure|untrusted|invalid peer|tls handshake/i.test(detail) ? "tls" :
                    /lookup|resolve|dns error/i.test(detail) ? "dns" :
                    /timed out|timeout/i.test(detail) ? "timeout" :
                    /refused/i.test(detail) ? "refused" : "network";
                this.retryOnReturn = this.reason !== "tls";
                this.password = "";
                this.reveal = false;
            },
            async checkServer() {
                if (this.busy || this.opening || this.phase === "checking") return;
                const server = address(this.server);
                if (!server) {
                    this.phase = "address";
                    this.reason = "Enter a server name or HTTPS address without a username or query.";
                    return;
                }
                const id = ++this.checkId;
                this.reason = this.error = this.browserError = "";
                if (this.remember) this.savePreference(true);
                this.server = server;
                this.retryOnReturn = false;
                this.phase = "checking";
                let timer;
                try {
                    const providers = await Promise.race([
                        window.moquiDesktop.ssoProviders(server),
                        new Promise((_, reject) => {
                            timer = setTimeout(() => reject(new Error("Connection timed out")), 12000);
                        })
                    ]);
                    if (id !== this.checkId) return;
                    this.providers = providers || [];
                    this.checked = server;
                    this.phase = "login";
                    if (connectionError.test(this.initialFailure)) this.initialFailure = "";
                } catch (err) {
                    if (id === this.checkId) this.offline(String(err && err.message || err));
                } finally { clearTimeout(timer); }
            },
            selectBook(account) {
                this.choose(account);
                if (!account.signedIn) this.checkServer();
            }
        });
        screen.render = function () {
            const vm = this;
            const button = (title, action, kind = "link", disabled = false) =>
                h("button", { type: "button", class: "mf-" + kind, disabled: disabled || vm.busy,
                    onClick: action }, title);
            const primary = (title, disabled = false) =>
                h("button", { type: "submit", class: "mf-primary", disabled: disabled || vm.busy }, title);
            const field = (label, key, attrs, extra) => h("div", { class: "mf-field" }, [
                h("label", { for: "mf-" + key }, label),
                h("div", { class: "mf-input" }, [
                    h("input", { id: "mf-" + key, key, value: vm[key], disabled: vm.busy || vm.opening,
                        autocapitalize: "none", autocorrect: "off", spellcheck: false,
                        onInput: e => { vm.browserError = ""; vm[key] = e.target.value; vm.reason = ""; vm.initialFailure = ""; vm.error = ""; },
                        ...attrs }), extra
                ])
            ]);
            const text = value => h("p", value);
            const alert = value => value && h("p", { role: "alert", class: "mf-alert" }, value);
            const host = h("div", { class: "mf-host" }, [
                h("span", { dir: "ltr" }, vm.server), button("Change", vm.editAddress)
            ]);
            let title, items;
            const addressStep = vm.phase === "address";
            const savedPersonal = vm.accounts.some(a => a.deviceMode === "personal" &&
                a.username === vm.username.trim() && address(a.server) === vm.checked);
            if (addressStep) {
                title = "Connect to your books";
                items = [
                    text("Use your browser’s existing sign-in or sign in separately in the app."),
                    field("Server address", "server", { placeholder: "example.com", inputmode: "url",
                        autocomplete: "url", enterkeyhint: "go" }),
                    h("label", { class: "mf-remember" }, [
                        h("input", { type: "checkbox", checked: vm.remember, disabled: vm.opening,
                            onChange: e => vm.savePreference(e.target.checked) }),
                        "Remember this server on this phone"
                    ]),
                    alert(vm.reason || vm.browserError),
                    primary(vm.opening ? "Opening…" : "Open Finance in browser", !vm.server.trim() || vm.opening),
                    button("Sign in through the app", vm.checkServer, "provider", !vm.server.trim() || vm.opening),
                    ...vm.accounts.map(a => h("div", { class: "mf-host", key: a.id }, [
                        button((a.display || a.username) + " · " + (a.serverName || a.server), () => vm.selectBook(a)),
                        button("Remove", () => vm.remove(a))
                    ]))
                ];
            } else if (vm.phase === "checking") {
                title = "Checking connection";
                items = [host, h("progress", { "aria-label": title }), text("Checking your server before sign-in…"),
                    button("Open Finance in browser", vm.openFinance, "provider")];
            } else if (vm.phase === "offline") {
                const tls = vm.reason === "tls";
                title = tls ? "Can’t verify this server" : "App connection failed";
                const explanation = {
                    dns: "The app couldn’t find the server address.",
                    timeout: "The app timed out waiting for the server.",
                    refused: "The server refused the app’s connection.",
                    network: "The app couldn’t connect to this address."
                };
                items = [host, h("div", { role: "alert" }, tls
                    ? [text("Check the address and your phone’s date and time. Ask your administrator to check the HTTPS certificate.")]
                    : [text(explanation[vm.reason] + " You can still try your browser."),
                       text("If the browser works, check whether your VPN excludes Mr. Finance.")]),
                    !tls && button("Open Finance in browser", vm.openFinance, "primary"),
                    button("Try again", vm.checkServer, tls ? "primary" : "provider")];
            } else if (vm.codeAsk) {
                title = "Verify your sign-in";
                items = [text(vm.codeAsk.text), field("Verification code", "code", { autocomplete: "one-time-code" }),
                    alert(vm.error), primary("Verify", !vm.ready),
                    ...(vm.codeAsk.sendable || []).map(f => button("Send code to " + f.label, () => vm.sendCode(f.id))),
                    vm.sent && text("Code sent"), button("Back", vm.back)];
            } else if (vm.waiting) {
                title = "Check your browser";
                items = [text("Finish signing in there, then return to Mr. Finance."), button("Cancel", vm.cancelSso)];
            } else {
                title = "Sign in";
                items = [host,
                    field("Username", "username", { autocomplete: "username", enterkeyhint: "next" }),
                    field("Password", "password", { type: vm.reveal ? "text" : "password",
                        autocomplete: "current-password", enterkeyhint: "go" },
                        button(vm.reveal ? "Hide" : "Show", () => { vm.reveal = !vm.reveal; })),
                    savedPersonal ? text("This account already keeps data on this phone. Remove the saved account to clear it.") :
                    vm.asksMode && h("label", { class: "mf-remember" }, [
                        h("input", { type: "checkbox", checked: vm.deviceMode === "personal", disabled: vm.busy,
                            onChange: e => { vm.deviceMode = e.target.checked ? "personal" : "shared"; } }),
                        "Keep account data on this phone after sign-out"
                    ]),
                    alert(vm.error || vm.initialFailure), primary(vm.busy ? "Signing in…" : "Sign in", !vm.ready),
                    ...vm.providers.map(p => button("Continue with " + (p.description || p.id), () => vm.sso(p), "provider"))
                ];
            }
            return h("main", { class: "mf-entry" }, [
                h("div", { class: "mf-brand" }, [h("img", { src: "/shell/butler.png", alt: "" }), "Mr. Finance"]),
                h("form", { key: vm.phase + !!vm.codeAsk, onSubmit: e => {
                    e.preventDefault();
                    if (vm.busy || vm.waiting) return;
                    if (addressStep) return vm.openFinance();
                    if (vm.phase === "offline") return vm.checkServer();
                    if (vm.phase !== "login" || vm.checked !== vm.server) return;
                    vm.reveal = false;
                    if (savedPersonal) vm.deviceMode = "personal";
                    vm.initialFailure = "";
                    vm.submit();
                } }, [h("h1", { "aria-live": "polite" }, title), ...items]),
                h("footer", [vm.canCancel && button("Cancel", vm.cancel), button("Privacy", vm.openPrivacy)])
            ]);
        };
        return result;
    };
})(globalThis.moqui);
