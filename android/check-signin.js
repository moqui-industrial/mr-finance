// Run with gjs -m android/check-signin.js /path/to/target/finance-shell
import GLib from 'gi://GLib';

function check(ok, label) {
    if (!ok) throw new Error(label);
}
globalThis.moqui = {};
globalThis.URL = class {
    constructor(value) {
        const uri = GLib.Uri.parse(value, GLib.UriFlags.NONE);
        this.protocol = uri.get_scheme() + ':';
        this.host = this.hostname = uri.get_host();
        this.pathname = uri.get_path();
    }
};
for (const file of ['bundled-screens.js', 'finance.js']) {
    const [, source] = GLib.file_get_contents(ARGV[0] + '/shell/js/' + file);
    (0, eval)(new TextDecoder().decode(source));
}
const { component } = moqui.qvtBundled['Shell/SignIn'].make({ h: (...args) => args });
const vm = { state: { deviceMode: 'choose' }, failed: '' };
Object.assign(vm, component.data.call(vm));
for (const [name, fn] of Object.entries(component.methods)) vm[name] = fn.bind(vm);
for (const [name, fn] of Object.entries(component.computed)) Object.defineProperty(vm, name, { get: fn.bind(vm) });
const view = () => JSON.stringify(component.render.call(vm));
let calls = 0;
let exchanges = 0;
const saved = new Map();
window.localStorage = {
    getItem: k => saved.get(k), setItem: (k,v) => saved.set(k,v), removeItem: k => saved.delete(k)
};
window.moquiDesktop = {
    async ssoProviders(...args) {
        calls++;
        check(args.length === 1 && args[0] === 'example.org', 'diagnostic receives only server');
        throw new Error('os error 101');
    },
    async signIn(request) {
        exchanges++;
        check(request.server === 'example.org', 'normalized address');
        check(request.username === 'tester', 'trim username');
        check(request.password === 'synthetic', 'native password and second factor');
        check(request.deviceMode === 'shared', 'no persistent storage by default');
        return request.code ? {status: 'ok'} : {status: 'code', text: 'Code required'};
    }
};
const listeners = new Set();
globalThis.document = {
    hidden: false,
    addEventListener: (_, fn) => listeners.add(fn),
    removeEventListener: (_, fn) => listeners.delete(fn)
};
component.mounted.call(vm);
check(view().includes('Password') && view().includes('Username') && !view().includes('browser'), 'direct native form');
vm.username = ' tester ';
vm.password = 'synthetic';
for (const input of ['http://example.org', 'user@example.org', 'https://example.org?password=a']) {
    vm.server = input;
    vm.signInHere();
    check(!exchanges && !calls && !!vm.error, 'reject unsafe server before sending');
}
vm.server = ' https://example.org/qapps/Finance/Overview/ ';
vm.signInHere();
await Promise.resolve();
check(!calls && exchanges === 1 && !vm.error && !saved.size, 'native login without preflight');
check(!vm.password && view().includes('Verification code'), 'second factor');
vm.code = '123456';
vm.signInHere();
await Promise.resolve();
check(exchanges === 2 && !vm.busy && !vm.error, 'verification completed');
vm.back();
vm.savePreference(true);
check(component.data.call({}).server === 'example.org', 'restore saved address');
vm.savePreference(false);
check(!saved.size, 'forget address');
await vm.checkServer();
check(calls === 1 && view().includes('Android 101') && !vm.checking, 'route diagnosis');
for (const [error, hint] of [['os error 13','denied'],['certificate','certificate'],['dns error','Permissions → Network'],
         ['operation timed out','timed out'],['os error 111','refused']]) {
    window.moquiDesktop.ssoProviders = async () => { throw new Error(error); };
    await vm.checkServer();
    check(view().includes(hint) && view().includes('Password'), error);
}
window.moquiDesktop.ssoProviders = async () => [];
const pending = vm.checkServer();
vm.password = 'synthetic';
vm.signInHere();
await pending;
check(exchanges === 3 && !vm.status && !vm.checking, 'test cannot delay or overwrite login');
vm.back();
vm.accounts = [{ server: 'https://example.org', username: 'tester', deviceMode: 'personal' }];
check(view().includes('keeps data'), 'saved personal mode');
vm.reveal = true;
document.hidden = true;
for (const fn of listeners) fn();
check(!vm.reveal, 'hide password when backgrounded');
component.beforeUnmount.call(vm);
check(!listeners.size, 'remove listeners on exit');
print('Native sign-in checks passed');
