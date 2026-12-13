'use strict'
const el = id => document.getElementById(id)
let key = location.hash.slice(1)
history.replaceState(null, '', location.pathname)
let data, limit = 100, expiry, idleSeconds, timer, closed = false
function closeViewer() {
    if (closed) return
    closed = true
    clearTimeout(timer)
    data = null
    const message = document.createElement('p')
    message.textContent = 'Viewer closed. Restart the launcher to open it again.'
    document.querySelector('main').replaceChildren(message)
    if (key) fetch('/close', {method:'POST', headers:{'X-Viewer':key}, body:'{}', keepalive:true}).catch(() => {})
    key = ''
}
function renew() {
    clearTimeout(timer)
    expiry = Date.now() + idleSeconds * 1000
    timer = setTimeout(closeViewer, idleSeconds * 1000)
}
window.addEventListener('pagehide', closeViewer)
document.addEventListener('visibilitychange', () => {
    if (Date.now() >= expiry) closeViewer()
})
el('close').onclick = closeViewer
function node(tag, text) {
    const n = document.createElement(tag)
    n.textContent = text
    return n
}
async function api(path, params = {}) {
    if (closed || !key || Date.now() >= expiry) {
        closeViewer()
        throw Error('Viewer closed.')
    }
    const response = await fetch('/' + path, {method:'POST', headers:{'Content-Type':'application/json','X-Viewer':key},body:JSON.stringify(params)})
    if (!response.ok || closed || Date.now() >= expiry) {
        closeViewer()
        throw Error('Viewer closed.')
    }
    const result = await response.json()
    if (closed) throw Error('Viewer closed.')
    if (result.error) throw Error(result.error)
    if (idleSeconds) renew()
    return result
}
async function run(action) {
    const buttons = document.querySelectorAll('button:not(#close)')
    buttons.forEach(b => b.disabled = true)
    el('status').setAttribute('role','status')
    el('status').textContent = 'Checking Plaid…'
    try {
        await action()
    } catch (error) {
        if (closed) return
        el('status').setAttribute('role','alert')
        el('status').textContent = error.message
    } finally {
        buttons.forEach(b => b.disabled = false)
    }
}
function money(value, currency) {
    if (value == null) return 'Unavailable'
    const [whole, decimals=''] = value.split('.')
    return whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '.' + decimals.padEnd(2,'0') + ' ' + currency
}
// Scale integers to the finest fraction in each currency before adding.
function total(values, currency) {
    const scale = Math.max(2, ...new Set(values.map(v => (v.split('.')[1] || '').length)))
    let sum = 0n
    for (const value of values) {
        const [units, fraction=''] = value.split('.')
        sum += BigInt(units + fraction.padEnd(scale,'0'))
    }
    const digits = (sum < 0n ? -sum : sum).toString().padStart(scale+1,'0')
    return money((sum < 0n ? '-' : '') + digits.slice(0,-scale) + '.' + digits.slice(-scale), currency)
}
function label(a) { return a.name + (a.mask ? ' ••' + a.mask : '') }
function render() {
    const query = el('search').value.trim().toLowerCase()
    const account = el('filter').value
    const rows = data.rows.filter(r => (!account || r.account === account) &&
        [r.name,r.date,r.amount,r.currency].join(' ').toLowerCase().includes(query))
    const groups = new Map()
    for (const r of rows) {
        if (r.pending) continue
        if (!groups.has(r.currency)) groups.set(r.currency, [])
        groups.get(r.currency).push(r.amount)
    }
    el('totals').textContent = rows.length + ' transactions · Posted net activity: ' +
        (Array.from(groups, ([currency,values]) => total(values,currency)).join(' / ') || 'No posted transactions')
    el('rows').replaceChildren()
    for (const r of rows.slice(0,limit)) {
        const line = node('div',''), info = node('div',r.name), amount = node('b',money(r.amount,r.currency))
        line.className = 'line'
        info.append(node('br',''),node('small',r.date+' · '+label(data.accounts[r.account])+(r.pending?' · Pending':'')))
        if (!r.amount.startsWith('-') && /[1-9]/.test(r.amount)) amount.className = 'credit'
        line.append(info,amount)
        el('rows').append(line)
    }
    el('more').hidden = rows.length <= limit
}
function connected(active) {
    el('setup').hidden = active
    el('connected').hidden = !active
    el('authorize').hidden = true
    el('link').removeAttribute('href')
}
async function refresh(path='refresh') {
    data = await api(path)
    connected(true)
    el('status').textContent = data.status === 'HISTORICAL_UPDATE_COMPLETE' ?
        'Plaid returned the available history.' : 'History may be incomplete. Refresh later for updates.'
    el('checked').textContent = 'Last checked ' + new Date(data.checked).toLocaleString()
    const before = el('filter').value
    el('filter').replaceChildren(new Option('All accounts',''))
    el('accounts').replaceChildren()
    for (const [id,a] of Object.entries(data.accounts)) {
        el('filter').add(new Option(label(a),id))
        const card = node('article',label(a))
        card.append(node('strong',money(a.balance,a.currency)),node('small','Available · '+money(a.available,a.currency)))
        el('accounts').append(card)
    }
    if (Object.hasOwn(data.accounts,before)) el('filter').value = before
    render()
}
async function coverage() {
    connected(false)
    el('bank').replaceChildren()
    el('start').hidden = true
    const {choices} = await api('institutions')
    for (const [id,name] of Object.entries(choices)) el('bank').add(new Option(name,id))
    el('start').hidden = !el('bank').length
    el('status').textContent = el('bank').length ? 'Choose your institution.' : 'Plaid found no supported Mercury connection for this app.'
}
el('retry').onclick = () => run(coverage)
el('start').onclick = () => run(async () => {
    const result = await api('start',{institution:el('bank').value})
    el('link').href = result.url
    el('authorize').hidden = false
    el('status').textContent = 'Ready for authorization.'
})
el('finish').onclick = () => run(async () => {
    try { await refresh('finish') }
    catch (error) { if ((await api('state')).connected) connected(true); throw error }
})
el('refresh').onclick = () => run(() => refresh())
el('disconnect').onclick = () => {
    if (confirm('Revoke this Plaid connection and clear this view?')) run(async () => {
        await api('disconnect')
        data = null
        for (const id of ['accounts','filter','rows','totals','checked']) el(id).replaceChildren()
        el('search').value = ''
        connected(false)
        el('status').textContent = 'Disconnected. Plaid confirmed removal of this connection.'
        el('start').hidden = !el('bank').length
    })
}
el('more').onclick = () => { limit += 100; render() }
el('filter').onchange = el('search').oninput = () => { limit = 100; render() }
run(async () => {
    const session = await api('open')
    key = session.key
    idleSeconds = session.idleSeconds
    renew()
    const state = await api('state')
    el('env').textContent = state.environment === 'production' ? 'Plaid · Read only' : 'Sandbox · Test data'
    if (state.connected) { connected(true); await refresh() }
    else await coverage()
})
