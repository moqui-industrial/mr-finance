const lib = ec.resource.script("component://mr-mantle/service/mantle/ledger/EntityLib.js")
const policy = ec.resource.script("component://mr-mantle/service/mantle/ledger/AccountingPolicy.js")
const bank = "mantle.account.ReconciliationServices."
const journal = "mantle.ledger.JournalServices."
const setting = "home.money.FinanceSetting"
const fail = (code, message) => lib.denied(code, message)
const key = line => lib.hash([line.paymentMethodId, line.fitId])
const idOf = line => ({paymentMethodId: line.paymentMethodId, fitId: line.fitId})
function access(org, id) {
    if (!id || typeof id !== "string") fail("BANK_REQUIRED", "Choose a bank account")
    lib.call(bank + "check#BankAccess", {organizationPartyId: org, paymentMethodId: id, need: "reconcile"})
    const method = lib.one("mantle.account.method.PaymentMethod", {paymentMethodId: id})
    if (method.currencyUomId !== "USD" || !["PmtBankAccount", "PmtOther"].includes(method.paymentMethodTypeEnumId))
        fail("BANK_TYPE", "Choose a USD bank account")
    return method
}
function locked(org, p) {
    const method = access(org, p.paymentMethodId)
    if (!p.fitId || typeof p.fitId !== "string") fail("LINE_REQUIRED", "Select a transaction")
    const line = lib.find("mantle.account.method.PaymentMethodTrans", idOf(p)).forUpdate(true).one()
    if (!line || line.noReconcile === "Y" || !line.postedDate || line.transAmount == null)
        fail("LINE_INVALID", "Line unavailable")
    return {method, line}
}
function store(organizationPartyId, kind, settingKey, label, details) {
    lib.call("store#" + setting, {organizationPartyId, kind, settingKey, label, details: JSON.stringify(details)})
}
function pair(org, p) {
    const [a, b] = [p, p.other].sort((a, b) => key(a).localeCompare(key(b))).map(item => locked(org, item).line)
    if (
        a.paymentMethodId === b.paymentMethodId ||
        !toDecimal(a.transAmount).add(b.transAmount).isZero() ||
        toDecimal(a.transAmount).isZero() ||
        Math.abs(Date.parse(lib.bookDay(null, a.postedDate)) - Date.parse(lib.bookDay(null, b.postedDate))) > 259200000
    )
        fail("TRANSFER_INVALID", "Select equal and opposite lines on different accounts within three days")
    for (const line of [a, b]) {
        const saved = lib.one(setting, {organizationPartyId: org, kind: "category", settingKey: key(line)})
        const details = JSON.parse(saved?.details || "{}")
        if (saved?.label === "Transfer" || details.split) fail("TRANSFER_CHANGED", "Refresh the lines before pairing")
        store(org, "category", key(line), "Transfer", {
            ...details,
            previous: saved?.label || "Uncategorized",
            pair: key(line === a ? b : a)
        })
    }
    return {message: "Both sides marked as a transfer"}
}
function unpair(org, p) {
    const line = locked(org, p).line
    const first = key(line)
    const row = lib.one(setting, {organizationPartyId: org, kind: "category", settingKey: first})
    const other = JSON.parse(row?.details || "{}").pair
    if (!other) fail("PAIR_MISSING", "This transfer has changed")
    for (const id of [first, other].sort()) {
        const saved = lib.find(setting, {organizationPartyId: org, kind: "category", settingKey: id}).forUpdate(true).one()
        const {previous, pair, ...rest} = JSON.parse(saved?.details || "{}")
        if (pair !== (id === first ? other : first)) fail("PAIR_CHANGED", "Refresh the transfer")
        store(org, "category", id, previous, rest)
    }
    return {message: "Transfer labels restored"}
}
function review(org, p) {
    access(org, p.paymentMethodId)
    if (!p.text || typeof p.text !== "string" || p.text.length > 2000000 || !["SifCsv", "SifOfx"].includes(p.format))
        fail("FILE_INVALID", "Choose a CSV or OFX file under 2 MB")
    const result = lib.call(bank + "review#StatementImport", {
        paymentMethodId: p.paymentMethodId,
        statementText: p.text,
        formatEnumId: p.format
    })
    const detail = lib.call(bank + "get#StatementImport", {statementImportId: result.statementImportId})
    return {
        ...result,
        warnings: detail.warnings,
        rows: detail.importRows.slice(0, 100).map(row => ({
            date: row.postedDateText,
            name: row.transName,
            amount: row.transAmount,
            status: row.statusText,
            error: row.error
        }))
    }
}
function commit(org, p) {
    access(org, p.paymentMethodId)
    const data = lib.call(bank + "get#StatementImport", {statementImportId: p.statementImportId})
    if (data.statementImport.paymentMethodId !== p.paymentMethodId || !data.canCommit)
        fail("REVIEW_CHANGED", "Review this statement again")
    const result = lib.call(bank + "commit#StatementImport", {statementImportId: p.statementImportId})
    return {
        ...result,
        message:
            result.committedCount +
            " imported · " +
            result.duplicateCount +
            " duplicates · " +
            result.rejectedCount +
            " rejected · " +
            result.failedCount +
            " failed"
    }
}
function apply(org, p) {
    access(org, p.paymentMethodId)
    const result = lib.call(bank + "apply#Rules", {organizationPartyId: org, paymentMethodId: p.paymentMethodId})
    return {
        message:
            result.appliedCount + " matched · " + result.suggestedCount + " suggestions · " + result.errorRows.length + " errors",
        errors: result.errorRows
    }
}
function candidates(org, p) {
    locked(org, p)
    const out = lib.call(bank + "find#BankLineCandidates", idOf(p))
    return {matches: out.candidateRows.map(row => ({value: row.value, label: row.label}))}
}
function match(org, p) {
    locked(org, p)
    lib.call(bank + "reconcile#BankLine", {...idOf(p), candidate: p.candidate})
    return {message: "Matched to the existing record"}
}
function accounts(org, p) {
    policy.organization({organizationPartyId: org}, "glPost")
    const method = access(org, p.paymentMethodId)
    if (!method.glAccountId) fail("CASH_REQUIRED", "Assign the bank cash account in Accounting")
    const search = String(p.search || "")
        .trim()
        .toLowerCase()
    const rows = Array.from(
        lib
            .find("mantle.ledger.account.GlAccountAndOrganization", {organizationPartyId: org})
            .orderBy("accountCode,glAccountId")
            .limit(5001)
            .list()
    )
    if (rows.length > 5000) fail("CHART_LIMIT", "The chart exceeds 5000 accounts")
    return {
        choices: rows
            .filter(a => a.glAccountId !== method.glAccountId && a.disallowPosting !== "Y" && lib.active(a))
            .map(a => ({value: a.glAccountId, label: [a.accountCode, a.accountName].filter(Boolean).join(" · ")}))
            .filter(a => a.label.toLowerCase().includes(search))
            .slice(0, 100)
    }
}
// Never create a second journal where a payment, deposit or existing entry could explain the line.
function entry(org, p, post) {
    policy.organization({organizationPartyId: org}, "glPost")
    const {method, line} = locked(org, p)
    const reference = idOf(line),
        organizationPartyId = org
    if (line.paymentId || line.paymentDepositId || line.acctgTransId)
        fail("BANK_LINE_NOT_OPEN", "The bank line has already been matched")
    lib.call(bank + "check#BankLineOpen", reference)
    if (lib.call(bank + "find#BankLineCandidates", reference).candidateRows.length)
        fail("MATCH_FIRST", "Review existing accounting matches first")
    const category = lib.one(setting, {organizationPartyId, kind: "category", settingKey: key(line)})
    if (!category || ["Uncategorized", "Transfer"].includes(category.label))
        fail("CATEGORY_REQUIRED", "Save a category before posting")
    const split = JSON.parse(category.details || "{}").split
    if (split && (!p.secondAccount || p.secondAccount === method.glAccountId || split.category === "Uncategorized"))
        fail("ACCOUNT_INVALID", "Choose the split posting account and category")
    if (!method.glAccountId || !p.glAccountId || method.glAccountId === p.glAccountId)
        fail("ACCOUNT_INVALID", "Choose distinct posting accounts")
    const amount = toDecimal(line.transAmount),
        incoming = amount.compare(0) > 0
    if (amount.isZero() || !amount.eq(amount.setScale(2, "HALF_UP"))) fail("AMOUNT_INVALID", "Use a nonzero USD amount in cents")
    const value = String(incoming ? amount : amount.multiply(-1))
    const legs = [method.glAccountId, p.glAccountId].map((glAccountId, i) => {
        const {row} = policy.account(org, glAccountId, line.postedDate)
        return {
            glAccountId,
            label: [row.accountCode, row.accountName].filter(Boolean).join(" · "),
            debitCreditFlag: incoming === (i === 0) ? "D" : "C",
            amount: value
        }
    })
    if (split) {
        if (incoming || toDecimal(split.amount).compare(0) <= 0 || toDecimal(value).compare(split.amount) <= 0)
            fail("SPLIT_INVALID", "Review the expense split again")
        legs[1].amount = String(toDecimal(value).subtract(split.amount))
        const {row} = policy.account(org, p.secondAccount, line.postedDate)
        legs.push({
            glAccountId: p.secondAccount,
            label: [row.accountCode, row.accountName].filter(Boolean).join(" · "),
            debitCreditFlag: "D",
            amount: split.amount
        })
    }
    const day = lib.bookDay(null, line.postedDate)
    const fingerprint = lib.hash([org, reference, day, category.label, split?.category || null, legs, ec.user.userId])
    if (!post) return {legs, day, category: category.label, fingerprint}
    if (p.fingerprint !== fingerprint) fail("PREVIEW_CHANGED", "Review the amounts and accounts again")
    const operationKey = "MF" + lib.hash([org, reference]).slice(0, 36)
    const {acctgTransId} = lib.call(journal + "store#DraftEntry", {
        organizationPartyId,
        transactionDate: line.postedDate,
        amountUomId: "USD",
        description: "Bank activity · " + category.label + " · " + day
    })
    const ids = legs.map(
        ({glAccountId, debitCreditFlag, amount}) =>
            lib.call(journal + "store#DraftLine", {
                organizationPartyId,
                acctgTransId,
                glAccountId,
                debitCreditFlag,
                amount
            }).acctgTransEntrySeqId
    )
    const preview = lib.call(journal + "preview#Entry", {organizationPartyId, acctgTransId})
    if (!preview.valid) fail("POSTING_REFUSED", preview.findings.map(f => f.message || f.code).join(", "))
    lib.call(journal + "post#Entry", {
        organizationPartyId,
        acctgTransId,
        operationKey,
        previewId: preview.previewId,
        inputFingerprint: preview.inputFingerprint,
        changeReason: "Reviewed bank line " + operationKey
    })
    lib.call(bank + "reconcile#BankLine", {...reference, candidate: "entry:" + acctgTransId + ":" + ids[0]})
    store(org, "mapping", category.label, p.glAccountId, {label: legs[1].label})
    if (split) store(org, "mapping", split.category, p.secondAccount, {label: legs[2].label})
    return {acctgTransId, message: "Posted and matched journal " + acctgTransId}
}
// Only an operator-created snapshot at the account's fixed location can supply a source.
function inbox(org, p) {
    const id = p.paymentMethodId
    access(org, id)
    if (![org, id].every(x => /^[A-Za-z0-9_-]{1,63}$/.test(x))) fail("INVALID_DESTINATION", "Invalid destination")
    const ref = ec.resource.getLocationReference("runtime://tmp/mr-finance/" + org + "/" + id + ".json")
    if (!ref.getExists()) fail("NO_SNAPSHOT", "No local snapshot for this account")
    const raw = String(ref.getText())
    if (raw.length > 3000000) fail("FEED_SIZE", "Split this snapshot into smaller statements")
    const data = JSON.parse(raw)
    if (
        data.organization !== org ||
        data.method !== id ||
        !["mercury", "bluevine", "macu"].includes(data.provider) ||
        !/^[a-f0-9]{64}$/.test(data.source) ||
        !Number.isFinite(Date.parse(data.asOf)) ||
        !Array.isArray(data.corrections) ||
        typeof data.csv !== "string" ||
        !data.csv.startsWith("Date,Amount,Description,Reference")
    )
        fail("FEED_INVALID", "Snapshot does not match the destination")
    const previous = lib.one(setting, {organizationPartyId: org, kind: "feed", settingKey: id})
    const state = JSON.parse(previous?.details || "{}")
    if (previous && (state.source !== data.source || state.provider !== data.provider))
        fail("SOURCE_CHANGED", "Provider account changed")
    if (previous && data.asOf < state.asOf) fail("STALE_SNAPSHOT", "Older snapshot refused")
    const digest = lib.hash(raw)
    const summary = {
        provider: data.provider,
        source: data.source,
        asOf: data.asOf,
        balance: data.balance,
        digest,
        correctionCount: data.corrections.length,
        auto: state.auto === true
    }
    return {summary, state, data}
}
function inspect(org, p) {
    const {summary, data} = inbox(org, p)
    if (summary.correctionCount || data.csv.trim().split("\n").length < 2)
        return {summary: {...summary, corrections: data.corrections.slice(0, 20)}, rows: [], newCount: 0}
    return {...review(org, {paymentMethodId: p.paymentMethodId, format: "SifCsv", text: data.csv}), summary}
}
function sync(org, p) {
    const id = p.paymentMethodId
    access(org, id)
    lib.find("mantle.account.method.PaymentMethod", {paymentMethodId: id}).forNoKeyUpdate(true).one()
    const {summary, state, data} = inbox(org, p)
    if (p.automatic === true) {
        if (!state.auto) fail("SYNC_DISABLED", "Automatic imports are disabled")
        if (state.digest === summary.digest && state.complete) return {message: "Already imported", unchanged: true}
    } else {
        if (p.digest !== summary.digest) fail("FEED_CHANGED", "Review the latest snapshot")
        summary.auto = p.auto === true
    }
    const finish = (message, complete, counts = {}) => {
        store(org, "feed", id, summary.provider, {
            ...summary,
            message,
            complete,
            checked: ec.l10n.format(ec.user.nowTimestamp, "yyyy-MM-dd HH:mm")
        })
        return {message, complete, ...counts}
    }
    if (summary.correctionCount) return finish("Correction review required. No lines imported.", false)
    if (data.csv.trim().split("\n").length < 2) return finish("No posted lines in this snapshot", true)
    // Mantle commits records independently. Complete the review transaction first.
    const reviewed = ec.service
        .sync()
        .name(bank + "review#StatementImport")
        .parameters({paymentMethodId: id, formatEnumId: "SifCsv", statementText: data.csv})
        .disableAuthz()
        .requireNewTransaction(true)
        .throwOnError(true)
        .call()
    if (reviewed.rejectedCount) return finish("Rejected rows require review. No lines imported.", false)
    const result = commit(org, {paymentMethodId: id, statementImportId: reviewed.statementImportId})
    return finish(result.message, !result.failedCount && !result.rejectedCount, result)
}
function pause(org, p) {
    const id = p.paymentMethodId
    access(org, id)
    lib.find("mantle.account.method.PaymentMethod", {paymentMethodId: id}).forNoKeyUpdate(true).one()
    const row = lib.one(setting, {organizationPartyId: org, kind: "feed", settingKey: id})
    if (!row) fail("NO_FEED", "No linked snapshot")
    store(org, "feed", id, row.label, {...JSON.parse(row.details), auto: false})
    return {message: "Automatic imports paused"}
}
const operations = {
    inspect,
    sync,
    pause,
    review,
    commit,
    apply,
    pair,
    unpair,
    accounts,
    candidates,
    match,
    preview: (org, p) => entry(org, p, false),
    post: (org, p) => entry(org, p, true)
}
function run(context) {
    const {organizationPartyId, operation, payload} = context
    lib.call(bank + "check#BankAccess", {organizationPartyId, need: "reconcile"})
    if (!Object.hasOwn(operations, operation)) fail("OPERATION_INVALID", "Unknown operation")
    return operations[operation](organizationPartyId, JSON.parse(payload))
}
;({run})
