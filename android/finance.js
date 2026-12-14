// Customize the bundled sign-in screen. Authentication and MFA stay in the native client.
(function (moqui) {
    "use strict";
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
            return Object.assign(base, {
                deviceMode: base.deviceMode || "shared", phase: "address",
                reason: "", checked: "", reveal: false, checkId: 0,
                initialFailure: this.failed || "", retryOnReturn: false
            });
        };
        screen.mounted = function () {
            if (this.server && !this.asked) this.checkServer();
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
            editAddress() {
                this.checkId++;
                this.back();
                this.initialFailure = this.password = this.username = this.checked = this.reason = "";
                this.providers = [];
                this.phase = "address";
                this.reveal = this.retryOnReturn = false;
            },
            offline(detail) {
                this.phase = "offline";
                this.reason = /certificate|secure|trust|tls/i.test(detail) ? "tls" : "network";
                this.retryOnReturn = this.reason === "network";
                this.password = "";
                this.reveal = false;
            },
            async checkServer() {
                if (this.busy || this.phase === "checking") return;
                const server = address(this.server);
                if (!server) {
                    this.phase = "address";
                    this.reason = "Enter a server name or HTTPS address without a username or query.";
                    return;
                }
                const id = ++this.checkId;
                this.reason = this.error = "";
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
                    h("input", { id: "mf-" + key, key, value: vm[key], disabled: vm.busy,
                        autocapitalize: "none", autocorrect: "off", spellcheck: false,
                        onInput: e => { vm[key] = e.target.value; vm.reason = ""; vm.initialFailure = ""; vm.error = ""; },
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
                    text("Paste your Finance link or enter the server address you use to sign in to MR Moqui."),
                    field("Server address", "server", { placeholder: "example.com", inputmode: "url",
                        autocomplete: "url", enterkeyhint: "go" }),
                    alert(vm.reason), primary("Continue", !vm.server.trim()),
                    ...vm.accounts.map(a => h("div", { class: "mf-host", key: a.id }, [
                        button((a.display || a.username) + " · " + (a.serverName || a.server), () => vm.selectBook(a)),
                        button("Remove", () => vm.remove(a))
                    ]))
                ];
            } else if (vm.phase === "checking") {
                title = "Checking connection";
                items = [host, h("progress", { "aria-label": title }), text("Checking your server before sign-in…")];
            } else if (vm.phase === "offline") {
                const tls = vm.reason === "tls";
                title = tls ? "Can’t verify this server" : "Can’t reach your server";
                items = [host, h("div", { role: "alert" }, tls
                    ? [text("Check the address and your phone’s date and time. Ask your administrator to check the HTTPS certificate.")]
                    : [h("ol", { class: "mf-steps" }, [
                        h("li", "Check the address and your Wi-Fi or mobile data."),
                        h("li", "Using Tailscale? Sign in to the right network and make sure Mr. Finance can use the VPN."),
                        h("li", "Return here to reconnect automatically or tap Try again.")
                    ])]),
                    primary("Try again")];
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
                    if (addressStep || vm.phase === "offline") return vm.checkServer();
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
