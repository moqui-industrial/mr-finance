const helper = () => ec.resource.script("component://mr-boss/test/Accounting/AccountingSpecLib.js")
const finance = "ironstone.accounting.FinanceServices."
const rec = "mantle.account.ReconciliationServices."
const params = {organizationPartyId: "BOSS_ACCT_ORG", month: "2028-02"}
const paymentMethodId = "BOSS_ACCT_BANK"
feature("statement review, labels, goals and monthly cash flow share one set of bank lines", {
    when() {
        const h = helper()
        return h.asUser("finance.treasury", () => {
            const statement = {
                paymentMethodId,
                formatEnumId: "SifCsv",
                statementText: ec.resource.getLocationText("component://mr-home/feeds/sample.csv").trim() + "\nbad,1,Broken,5"
            }
            const review = h.call(rec + "review#StatementImport", statement)
            h.call(rec + "commit#StatementImport", {statementImportId: review.statementImportId})
            const again = h.call(rec + "review#StatementImport", statement)
            const get = () => h.call(finance + "get#CashFlow", params).report
            const rows = get().transactions
            const save = p => h.call(finance + "save#Plan", {...params, ...p})
            for (const [name, label] of [
                ["Move", "Transfer"],
                ["Market", "Food"]
            ]) {
                const line = rows.find(r => r.name === name)
                save({paymentMethodId, fitId: line.fitId, kind: "category", label, remember: "Y"})
            }
            save({kind: "budget", label: "Food", amount: "15"})
            save({kind: "goal", paymentMethodId, label: "Reserve", amount: "1000"})
            const result = get()
            const prior = h.call(finance + "get#CashFlow", {...params, month: "2028-01"}).report
            return {review, again, result, prior, left: result.budget.find(r => r.label === "Food").left}
        })
    },
    then({review, again, result, prior, left}) {
        review.rejectedCount == 1
        again.duplicateCount == 4
        result.transactions.length == 3
        Number(result.net) == 68.2
        Number(result.spending) == 12.3
        Number(left) == 2.7
        result.accounts.some(r => r.goal === "Reserve")
        result.recurring.length == 1
        result.recurring[0].next === "2028-03-05"
        Number(result.trend[1].net) == -12.3
        Number(result.trend[2].net) == 68.2
        prior.transactions[0].category == "Food"
    }
})
feature("a reader cannot change plans and treasury cannot read another organization", {
    when() {
        const h = helper()
        const denied = h.asUser("finance.read", () =>
            h.refusal(finance + "save#Plan", {...params, kind: "budget", label: "Food", amount: "15"})
        )
        const outside = h.asUser("finance.treasury", () =>
            h.refusal(finance + "get#CashFlow", {...params, organizationPartyId: h.ids.foreignOrganizationPartyId})
        )
        return {denied, outside}
    },
    then({denied, outside}) {
        denied.includes("PERMISSION_DENIED")
        outside.includes("DENIED")
    }
})

function workflow(operation, payload) {
    return helper().call(finance + "run#Workflow", {
        organizationPartyId: params.organizationPartyId,
        operation,
        payload: JSON.stringify(payload)
    }).result
}
feature("a reviewed statement line creates a balanced journal and matches it once", {
    when() {
        const h = helper()
        return h.asUser("finance.admin", () => {
            const day = ec.l10n.format(ec.user.nowTimestamp, "yyyy-MM-dd")
            const review = workflow("review", {
                paymentMethodId,
                format: "SifCsv",
                text: "Date,Description,Amount,Reference\n" + day + ",Review fee,-17.83,MF123"
            })
            const committed = workflow("commit", {paymentMethodId, statementImportId: review.statementImportId})
            const read = () =>
                h
                    .call(finance + "get#CashFlow", {...params, month: day.slice(0, 7)})
                    .report.transactions.find(r => r.name === "Review fee")
            const line = read()
            const ref = {paymentMethodId, fitId: line.fitId}
            h.call(finance + "save#Plan", {
                ...params,
                ...ref,
                kind: "category",
                label: "Services",
                details: JSON.stringify({split: {category: "Food", amount: "3.00"}})
            })
            const choices = workflow("accounts", {...ref, search: "expense"}).choices
            const glAccountId = (choices[0] || workflow("accounts", ref).choices[0]).value
            const secondAccount = (choices[1] || workflow("accounts", ref).choices[1]).value
            const preview = workflow("preview", {...ref, glAccountId, secondAccount})
            const request = {...ref, glAccountId, secondAccount, fingerprint: preview.fingerprint}
            const refusePost = payload =>
                h.refusal(finance + "run#Workflow", {
                    organizationPartyId: params.organizationPartyId,
                    operation: "post",
                    payload: JSON.stringify(payload)
                })
            const stale = refusePost({...request, fingerprint: "old"})
            const posted = workflow("post", request)
            const repeated = refusePost(request)
            const matched = read()
            return {review, committed, preview, posted, matched, stale, repeated}
        })
    },
    then({review, committed, preview, posted, matched, stale, repeated}) {
        stale.includes("PREVIEW_CHANGED")
        repeated.includes("BANK_LINE_NOT_OPEN")
        review.newCount == 1
        committed.committedCount == 1
        preview.legs[0].debitCreditFlag === "C"
        preview.legs[1].debitCreditFlag === "D"
        preview.legs[2].debitCreditFlag === "D"
        toDecimal(preview.legs[0].amount).eq(toDecimal(preview.legs[1].amount).add(preview.legs[2].amount))
        !!posted.acctgTransId
        matched.state === "matched"
    }
})
feature("expense splits, refunds, positions and transfer pairing keep both months in balance", {
    when() {
        const h = helper()
        return h.asUser("finance.treasury", () => {
            const org = params.organizationPartyId,
                month = "2029-03"
            const get = () => h.call(finance + "get#CashFlow", {organizationPartyId: org, month}).report
            const save = p => h.call(finance + "save#Plan", {organizationPartyId: org, month, ...p})
            const add = (id, fitId, n, amount) =>
                h.call(rec + "create#PaymentMethodTrans", {
                    paymentMethodId: id,
                    fitId,
                    postedDate: new Date(2029, 2, n, 12).getTime(),
                    transAmount: amount,
                    transName: fitId
                })
            add(paymentMethodId, "MRF_OUT", 31, "-125.01")
            add(h.ids.closeBankPaymentMethodId, "MRF_IN", 32, "125.01")
            add(paymentMethodId, "MRF_BUY", 9, "-40")
            add(paymentMethodId, "MRF_REFUND", 11, "8")
            save({kind: "custom", label: "Pet care"})
            save({
                kind: "category",
                paymentMethodId,
                fitId: "MRF_BUY",
                label: "Food",
                details: JSON.stringify({split: {category: "Pet care", amount: "10"}, tags: "home", reviewed: true})
            })
            save({kind: "category", paymentMethodId, fitId: "MRF_REFUND", label: "Food"})
            save({kind: "position", label: "Loan", amount: "100", details: JSON.stringify({type: "Debt"})})
            save({kind: "budget", label: "Food", amount: "10", month: "2029-02"})
            save({kind: "budget", label: "Food", amount: "30", details: JSON.stringify({rollover: true})})
            const before = get()
            const line = before.transactions.find(t => t.fitId === "MRF_OUT")
            const ref = {paymentMethodId, fitId: line.fitId}
            workflow("pair", {...ref, other: line.partners[0]})
            const result = get()
            const next = h.call(finance + "get#CashFlow", {organizationPartyId: org, month: "2029-04"}).report
            workflow("unpair", ref)
            return {
                result,
                next,
                after: get(),
                food: result.budget.find(b => b.label === "Food"),
                pet: result.budget.find(b => b.label === "Pet care")
            }
        })
    },
    then({result, next, after, food, pet}) {
        Number(result.income) === 0
        Number(result.spending) === 32
        Number(food.spent) === 22
        Number(food.left) === 18
        Number(result.buckets.find(b => b.bucket === "Flex").spent) === 32
        Number(pet.spent) === 10
        Number(result.worth[11].debt) === 100
        Number(next.income) === 0
        Number(after.spending) === 157.01
    }
})
feature("inbox binds an account, skips a replay and stops on changed posted transactions", {
    when() {
        const h = helper()
        return h.asUser("finance.treasury", () => {
            const ref = ec.resource.getLocationReference(
                "runtime://tmp/mr-finance/" + params.organizationPartyId + "/" + paymentMethodId + ".json"
            )
            if (ref.getExists()) throw Error("Fixture path in use")
            const data = {
                organization: params.organizationPartyId,
                method: paymentMethodId,
                provider: "bluevine",
                source: "d".repeat(64),
                asOf: "2029-04-01T00:00:00+00:00",
                balance: "40.23",
                csv: "Date,Amount,Description,Reference\n2030-04-01,40.23,Test credit,MF91",
                corrections: []
            }
            try {
                ref.putText(JSON.stringify(data))
                const check = workflow("inspect", {paymentMethodId})
                const first = workflow("sync", {paymentMethodId, digest: check.summary.digest, auto: true})
                const replay = workflow("sync", {paymentMethodId, automatic: true})
                data.corrections.push({original: ["2030-04-01", "40.23", "Test credit"], replacement: null})
                data.asOf = "2030-04-02T00:00:00+00:00"
                ref.putText(JSON.stringify(data))
                const hold = workflow("sync", {paymentMethodId, automatic: true})
                workflow("pause", {paymentMethodId})
                return {check, first, replay, hold}
            } finally {
                ref.delete()
            }
        })
    },
    then({check, first, replay, hold}) {
        check.newCount === 1
        first.committedCount === 1
        replay.unchanged === true
        hold.complete === false
    }
})
