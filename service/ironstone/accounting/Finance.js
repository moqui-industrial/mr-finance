const lib = ec.resource.script("component://mr-mantle/service/mantle/ledger/EntityLib.js")
const bank = "mantle.account.ReconciliationServices."
const settings = "home.money.FinanceSetting"
const categories = [
    "Uncategorized",
    "Income",
    "Housing",
    "Food",
    "Transport",
    "Utilities",
    "Health",
    "Shopping",
    "Services",
    "Travel",
    "Other",
    "Transfer"
]
function categoryList(organizationPartyId) {
    return categories.concat(
        Array.from(lib.find(settings, {organizationPartyId, kind: "custom"}).orderBy("label").limit(100).list()).map(r => r.label)
    )
}
const merchant = line =>
    String(line.transName || "")
        .trim()
        .toLowerCase()
const key = line => lib.hash([line.paymentMethodId, line.fitId])
function monthOf(value) {
    const month = value || ec.l10n.format(ec.user.nowTimestamp, "yyyy-MM")
    if (!/^(19|20)\d\d-(0[1-9]|1[012])$/.test(month)) lib.denied("MONTH_INVALID", "Choose a month")
    return month
}
function save(p) {
    const {organizationPartyId, paymentMethodId, fitId, kind, label} = p
    lib.call(bank + "check#BankAccess", {organizationPartyId, paymentMethodId, need: "reconcile"})
    const options = categoryList(organizationPartyId)
    const details = JSON.parse(p.details || "{}")
    const clean = (v, max = 100) =>
        String(v || "")
            .trim()
            .slice(0, max)
    function put(kind, settingKey, amount, data = {}) {
        lib.call("store#" + settings, {organizationPartyId, kind, settingKey, label, amount, details: JSON.stringify(data)})
    }
    if (kind === "custom") {
        if (
            !label.trim() ||
            label !== label.trim() ||
            label.length > 40 ||
            options.length >= categories.length + 100 ||
            options.some(x => x.toLowerCase() === label.toLowerCase())
        )
            lib.denied("CATEGORY_INVALID", "Choose a unique category")
        put(kind, lib.hash(label.toLowerCase()))
        return
    }
    if (kind === "forget") {
        const id = {organizationPartyId, kind: "rule", settingKey: details.id}
        if (!details.id || !lib.one(settings, id)) lib.denied("RULE_MISSING", "Choose a saved rule")
        lib.call("delete#" + settings, id)
        return
    }
    if (kind === "category") {
        if (!options.includes(label) || !paymentMethodId || !fitId)
            lib.denied("CATEGORY_INVALID", "Choose a transaction and category")
        const line = lib.find("mantle.account.method.PaymentMethodTrans", {paymentMethodId, fitId}).forUpdate(true).one()
        const method = lib.one("mantle.account.method.PaymentMethod", {paymentMethodId})
        if (method.currencyUomId !== "USD") lib.denied("CURRENCY_INVALID", "Select a USD bank account")
        if (!line || line.noReconcile === "Y") lib.denied("LINE_INVALID", "Transaction unavailable")
        if (label === "Income" && toDecimal(line.transAmount).compare(0) < 0)
            lib.denied("CATEGORY_INVALID", "An outflow cannot be income")
        const existing = lib.one(settings, {organizationPartyId, kind, settingKey: key(line)})
        if (JSON.parse(existing?.details || "{}").pair) lib.denied("PAIRED", "Unpair this transfer first")
        const data = {
            note: clean(details.note, 500),
            tags: clean(details.tags),
            reviewed: details.reviewed === true,
            alias: clean(details.alias),
            dismiss: details.dismiss === true
        }
        if (details.split) {
            const {category, amount} = details.split
            if (
                !options.includes(category) ||
                category === label ||
                [label, category].some(x => ["Income", "Transfer"].includes(x)) ||
                !/^\d{1,10}(\.\d{1,2})?$/.test(String(amount)) ||
                toDecimal(amount).compare(0) <= 0 ||
                toDecimal(line.transAmount).add(amount).compare(0) >= 0
            )
                lib.denied("SPLIT_INVALID", "Split an expense into two positive parts")
            data.split = {category, amount: String(amount)}
        }
        put(kind, key(line), null, data)
        if (p.remember === "Y" && label !== "Transfer" && merchant(line))
            put("rule", lib.hash(merchant(line)), null, {name: line.transName})
        return
    }
    if (!/^\d{1,10}(\.\d{1,2})?$/.test(String(p.amount))) lib.denied("AMOUNT_INVALID", "Enter a nonnegative USD amount")
    if (kind === "position") {
        if (!["Asset", "Debt", "Investment"].includes(details.type) || !label.trim() || label.length > 60)
            lib.denied("POSITION_INVALID", "Enter a name and type")
        put(kind, monthOf(p.month) + ":" + lib.hash([details.type, label.trim().toLowerCase()]), p.amount, {
            type: details.type,
            month: monthOf(p.month)
        })
        return
    }
    if (kind === "budget" && options.includes(label) && !["Transfer", "Income"].includes(label))
        put(kind, monthOf(p.month) + ":" + label, p.amount, {
            rollover: details.rollover === true,
            bucket: ["Fixed", "Non-monthly", "Flex"].includes(details.bucket) ? details.bucket : "Flex"
        })
    else if (kind === "goal" && paymentMethodId) {
        const method = lib.one("mantle.account.method.PaymentMethod", {paymentMethodId})
        if (
            !["PmtBankAccount", "PmtOther"].includes(method.paymentMethodTypeEnumId) ||
            toDecimal(p.amount).isZero() ||
            method.currencyUomId !== "USD" ||
            !label.trim() ||
            label.length > 60
        )
            lib.denied("GOAL_INVALID", "Choose a USD account and a goal name")
        if (details.targetMonth && monthOf(details.targetMonth) < monthOf(p.month))
            lib.denied("MONTH_INVALID", "Choose a future goal date")
        put(kind, paymentMethodId, p.amount, {targetMonth: details.targetMonth || null})
    } else lib.denied("PLAN_INVALID", "Choose a category or account")
}
// Read complete pages or fail. A partial report can make a deficit look like a surplus.
function pages(noun, field, params) {
    const rows = []
    for (let pageIndex = 0; pageIndex < 50; pageIndex++) {
        const page = lib.call(bank + "find#" + noun, {...params, pageIndex, pageSize: 100})
        rows.push(...page[field])
        if (pageIndex >= page.pageMaxIndex) return rows
    }
    lib.denied("REPORT_TOO_LARGE", "More than 5000 records in this report")
}
function report(p) {
    const organizationPartyId = p.organizationPartyId,
        month = monthOf(p.month)
    const scope = lib.call(bank + "check#BankAccess", {organizationPartyId})
    const categories = categoryList(organizationPartyId)
    const [year, number] = month.split("-").map(Number)
    const first = new Date(Date.UTC(year, number - 3, 1))
    const fromDay = first.getUTCFullYear() + "-" + String(first.getUTCMonth() + 1).padStart(2, "0") + "-01"
    const thruDay = lib.calendarDateText(new Date(Date.UTC(year, number, 3)))
    const banks = pages("BankAccounts", "bankRows", {organizationPartyId})
    const lines = pages("BankLines", "lineRows", {organizationPartyId, fromDay, thruDay})
    const records = Array.from(lib.find(settings, {organizationPartyId}).limit(10001).list())
    if (records.length > 10000) lib.denied("PLAN_TOO_LARGE", "Too many saved settings")
    const lookup = new Map(records.map(row => [row.kind + ":" + row.settingKey, row]))
    const info = row => JSON.parse(row?.details || "{}")
    const rules = records
        .filter(r => r.kind === "rule")
        .map(r => ({id: r.settingKey, name: info(r).name || "Earlier merchant rule", category: r.label}))
    const canPost = scope.canReconcile && ec.user.hasPermission("ACCOUNTING_GL_POST")
    const accounts = banks.map(row => {
        const goal = lookup.get("goal:" + row.paymentMethodId)
        return {
            id: row.paymentMethodId,
            label: row.label,
            currency: row.currencyUomId,
            balance: row.ledgerBalance == null ? null : String(row.ledgerBalance),
            date: row.balanceDateText,
            open: row.openCount,
            feed: scope.canReconcile ? info(lookup.get("feed:" + row.paymentMethodId)) : null,
            goal: goal?.label,
            targetMonth: info(goal).targetMonth,
            target: goal ? String(goal.amount) : null
        }
    })
    const positions = records.filter(r => r.kind === "position").map(r => ({name: r.label, amount: String(r.amount), ...info(r)}))
    const snapshots = banks
        .filter(b => b.currencyUomId === "USD")
        .map(b => {
            const rows = Array.from(
                lib
                    .find("mantle.account.method.BankReconciliation", {
                        paymentMethodId: b.paymentMethodId,
                        statusId: "BrecFinished"
                    })
                    .orderBy("-statementThruDate")
                    .limit(36)
                    .list()
            ).map(x => ({day: lib.calendarDateText(x.statementThruDate), amount: String(x.closingBalance)}))
            if (b.balanceDateText && b.ledgerBalance != null) rows.push({day: b.balanceDateText, amount: String(b.ledgerBalance)})
            return {id: b.paymentMethodId, rows: rows.sort((a, b) => b.day.localeCompare(a.day))}
        })
    const worth = Array.from({length: 12}, (_, i) => {
        const date = lib.calendarDateText(new Date(Date.UTC(year, number - 12 + i, 1))).slice(0, 7)
        let assets = toDecimal(0),
            debt = toDecimal(0),
            missing = 0
        const items = []
        for (const a of snapshots) {
            const value = a.rows.find(x => x.day.slice(0, 7) <= date)
            if (!value) {
                missing++
                continue
            }
            assets = assets.add(value.amount)
            items.push({name: accounts.find(x => x.id === a.id).label, type: "Bank", amount: value.amount, month: value.day})
        }
        const seen = new Set()
        for (const item of positions.filter(x => x.month <= date).sort((a, b) => b.month.localeCompare(a.month))) {
            const id = item.type + ":" + item.name.trim().toLowerCase()
            if (seen.has(id)) continue
            seen.add(id)
            if (item.type === "Debt") debt = debt.add(item.amount)
            else assets = assets.add(item.amount)
            items.push(item)
        }
        return {
            month: date,
            assets: String(assets),
            debt: String(debt),
            net: items.length ? String(assets.subtract(debt)) : null,
            missing,
            items: i === 11 ? items : []
        }
    })
    const totals = new Map(),
        history = new Map(),
        transactions = []
    const periods = [2, 1, 0].map(offset => ({
        month: lib.calendarDateText(new Date(Date.UTC(year, number - 1 - offset, 1))).slice(0, 7),
        income: toDecimal(0),
        spending: toDecimal(0)
    }))
    const otherCurrencies = new Set(),
        matches = new Map(),
        previousSpend = new Map(),
        activity = []
    for (const line of lines) {
        if (line.state === "excluded" || line.currencyUomId !== "USD" || line.transAmount == null) continue
        const saved = lookup.get("category:" + key(line))
        if (saved?.label === "Transfer" || info(saved).split) continue
        const id = String(toDecimal(line.transAmount).setScale(2, "HALF_UP"))
        if (!matches.has(id)) matches.set(id, [])
        matches.get(id).push(line)
    }
    for (const line of lines) {
        if (line.state === "excluded") continue
        if (line.currencyUomId !== "USD") {
            otherCurrencies.add(line.currencyUomId || "Unknown")
            continue
        }
        if (line.transAmount == null) lib.denied("CURRENCY_INVALID", "Only USD bank lines can be combined")
        const amount = toDecimal(line.transAmount),
            day = line.postedDateText
        const details = info(lookup.get("category:" + key(line)))
        const rule = lookup.get("rule:" + lib.hash(merchant(line)))?.label
        const category =
            lookup.get("category:" + key(line))?.label ||
            (rule === "Income" && amount.compare(0) < 0 ? null : rule) ||
            "Uncategorized"
        const period = periods.find(item => day.startsWith(item.month))
        if (!period) continue
        const refund = amount.compare(0) > 0 && !["Uncategorized", "Income", "Transfer"].includes(category)
        if (category !== "Transfer") {
            if (amount.compare(0) >= 0 && !refund) period.income = period.income.add(amount)
            else {
                period.spending = period.spending.subtract(amount)
                const map = period === periods[2] ? totals : period === periods[1] ? previousSpend : null
                if (map) {
                    const split = details.split
                    map.set(category, (map.get(category) || toDecimal(0)).subtract(amount).subtract(split?.amount || 0))
                    if (split) map.set(split.category, (map.get(split.category) || toDecimal(0)).add(split.amount))
                }
            }
        }
        activity.push({
            day,
            amount: String(amount),
            category,
            refund,
            split: details.split,
            name: details.alias || line.transName || line.description,
            bank: line.bankLabel,
            paymentMethodId: line.paymentMethodId
        })
        if (!amount.isZero() && !refund && !details.dismiss && category !== "Transfer" && merchant(line)) {
            const id = lib.hash([line.paymentMethodId, merchant(line), String(amount.setScale(2, "HALF_UP"))])
            if (!history.has(id)) history.set(id, [])
            history.get(id).push({day, name: line.transName, amount: String(amount), bank: line.bankLabel})
        }
        if (!day.startsWith(month)) continue
        const opposite = String(amount.multiply(-1).setScale(2, "HALF_UP"))
        const partners =
            category === "Transfer" || details.split
                ? []
                : (matches.get(opposite) || [])
                      .filter(
                          x =>
                              x.paymentMethodId !== line.paymentMethodId &&
                              Math.abs(Date.parse(day) - Date.parse(x.postedDateText)) <= 259200000
                      )
                      .map(x => ({
                          paymentMethodId: x.paymentMethodId,
                          fitId: x.fitId,
                          bank: x.bankLabel,
                          day: x.postedDateText,
                          name: x.description
                      }))
        const mapping = canPost ? lookup.get("mapping:" + category) : null
        transactions.push({
            details,
            partners,
            refund,
            match: line.matchText,
            merchant: line.transName,
            mapping: mapping ? {value: mapping.label, label: info(mapping).label} : null,
            day,
            category,
            amount: String(amount),
            name: details.alias || line.description || "Bank transaction",
            bank: line.bankLabel,
            paymentMethodId: line.paymentMethodId,
            fitId: line.fitId,
            state: line.state,
            cleared: !!line.bankReconciliationId
        })
    }
    const budget = categories
        .filter(label => label !== "Transfer")
        .map(label => {
            const spent = totals.get(label) || toDecimal(0),
                current = lookup.get("budget:" + month + ":" + label),
                prior = lookup.get("budget:" + periods[1].month + ":" + label),
                carry =
                    info(current).rollover && prior
                        ? toDecimal(prior.amount).subtract(previousSpend.get(label) || 0)
                        : toDecimal(0),
                limit = current?.amount
            return {
                label,
                spent: String(spent),
                rollover: !!info(current).rollover,
                bucket: info(current).bucket || "Flex",
                carry: String(carry),
                prior: prior ? String(prior.amount) : null,
                limit: limit == null ? null : String(limit),
                left: limit == null ? null : String(toDecimal(limit).add(carry).subtract(spent))
            }
        })
    const recurring = []
    for (const group of history.values()) {
        const [latest, previous] = group
        if (!previous) continue
        const days = (Date.parse(latest.day) - Date.parse(previous.day)) / 86400000
        const cadence = days >= 26 && days <= 35 ? "Monthly" : days === 7 ? "Weekly" : days === 14 ? "Every two weeks" : null
        if (!cadence) continue
        const [y, m, d] = latest.day.split("-").map(Number)
        const next =
            cadence === "Monthly"
                ? new Date(Date.UTC(y, m, Math.min(d, new Date(Date.UTC(y, m + 1, 0)).getUTCDate())))
                : new Date(Date.parse(latest.day) + days * 86400000)
        recurring.push({...latest, cadence, next: lib.calendarDateText(next)})
    }
    const buckets = ["Fixed", "Non-monthly", "Flex"].map(bucket => {
        const rows = budget.filter(row => row.label !== "Income" && row.bucket === bucket)
        const limit = rows.reduce((sum, row) => sum.add(row.limit || 0).add(row.carry), toDecimal(0))
        const spent = rows.reduce((sum, row) => sum.add(row.spent), toDecimal(0))
        return {bucket, limit: String(limit), spent: String(spent), left: String(limit.subtract(spent))}
    })
    const trend = periods.map(item => ({
        month: item.month,
        income: String(item.income),
        spending: String(item.spending),
        net: String(item.income.subtract(item.spending))
    }))
    const {income, spending} = periods[2]
    return {
        organizationPartyId,
        month,
        trend,
        worth,
        activity,
        rules,
        buckets,
        canPost,
        otherCurrencies: [...otherCurrencies],
        accounts,
        transactions,
        budget,
        categories,
        recurring,
        editable: scope.canReconcile,
        income: String(income),
        spending: String(spending),
        net: String(income.subtract(spending))
    }
}
;({report, save})
