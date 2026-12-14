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
let blocked = true;
let exchanges = 0;
window.moquiDesktop = {
    async ssoProviders(server) {
        calls++;
        check(server === 'example.org', 'normalize server');
        if (blocked) throw new Error('operation timed out');
        return [];
    },
    async signIn(request) {
        exchanges++;
        check(request.password === 'synthetic', 'pass password to native sign-in');
        check(request.deviceMode === 'shared', 'no persistent storage by default');
        return request.code ? {status: 'ok'} : {status: 'code', text: 'Code required'};
    }
};
check(!view().includes('Password'), 'no credentials before connection');
const opened = [], saved = new Map();
window.localStorage = {
    getItem: k => saved.get(k), setItem: (k,v) => saved.set(k,v), removeItem: k => saved.delete(k)
};
window.moquiDesktop.openExternal = async link => opened.push(link);
check(view().includes('Open Finance in browser'), 'browser available before native check');
vm.server = 'https://example.org/qapps/Finance/Overview/';
await vm.openFinance();
check(!calls && !saved.size && opened[0] === 'https://example.org/qapps/Finance/Overview', 'browser without probe or storage');
vm.savePreference(true);
check(component.data.call({}).server === 'example.org', 'restore only saved server');
vm.savePreference(false);
check(!saved.size, 'forget address');
for (const input of ['http://example.org', 'user@example.org', 'https://example.org?password=a']) {
    vm.server = input;
    await vm.openFinance();
    check(opened.length === 1, 'reject unsafe browser link');
    await vm.checkServer();
    check(!calls && vm.phase === 'address', 'reject unsafe input');
}
vm.server = ' https://example.org/qapps/Finance/Overview/ ';
await vm.checkServer();
check(view().includes('Try again') && !view().includes('Password'), 'timeout recovery');
check(view().includes('timed out'), 'specific timeout message');
await vm.openFinance();
check(opened.length === 2 && !vm.retryOnReturn && vm.phase === 'address', 'browser after timeout');
const outstanding = vm.checkServer();
await vm.openFinance();
await outstanding;
check(opened.length === 3 && vm.phase === 'address', 'ignore native result after choosing browser');
blocked = false;
await vm.checkServer();
check(view().includes('Password') && !view().includes('Single sign-on'), 'password only');
vm.username = 'tester';
vm.password = 'synthetic';
vm.submit();
await Promise.resolve();
check(!vm.password && view().includes('Verification code'), 'second factor');
vm.code = '123456';
vm.submit();
await Promise.resolve();
check(exchanges === 2 && !vm.busy, 'verification completed');
vm.editAddress();
check(!vm.username && !vm.code && !vm.checked, 'change server clears identity');
vm.server = 'example.org';
const pending = vm.checkServer();
vm.editAddress();
await pending;
check(vm.phase === 'address', 'ignore stale response');
const listeners = new Set();
globalThis.document = {
    hidden: false,
    addEventListener: (_, fn) => listeners.add(fn),
    removeEventListener: (_, fn) => listeners.delete(fn)
};
vm.server = '';
component.mounted.call(vm);
vm.server = 'example.org';
vm.password = 'synthetic';
vm.offline('Connection timed out');
check(!vm.password && vm.retryOnReturn, 'drop password before retry');
window.moquiDesktop.ssoProviders = async () => [{ id: 'test', description: 'Example ID' }];
for (const fn of listeners) fn();
await new Promise(resolve => setTimeout(resolve, 0));
check(view().includes('Continue with Example ID') && vm.phase === 'login', 'resume and show provider');
vm.accounts = [{ server: 'https://example.org', username: 'tester', deviceMode: 'personal' }];
vm.username = 'tester';
check(view().includes('already keeps data') && !view().includes('checkbox'), 'existing personal account');
vm.offline('certificate rejected');
check(view().includes('verify this server') && !vm.retryOnReturn, 'TLS warning');
await vm.openFinance();
check(opened.length === 3 && !view().includes('Open Finance in browser'), 'no shortcut from certificate error');
vm.editAddress();
window.moquiDesktop.openExternal = async () => { throw new Error('No browser'); };
await vm.openFinance();
check(view().includes('https://example.org/qapps/Finance/Overview'), 'manual fallback when browser missing');
component.beforeUnmount.call(vm);
check(!listeners.size, 'remove listeners on exit');
print('Sign-in checks passed');
