package telemetry

import journeys.Books
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same
import org.moqui.mrfinance.AttemptEmitter
import java.util.concurrent.atomic.AtomicLong

/**
 * Host JVM end-to-end replay and unit tests for MR Finance story attempt emitters (Phase P10a).
 * Drives the real FinanceActivity with FakePlaid and fake Android views across all 5 goal tasks.
 */
object AttemptEmitterTest {
    @JvmField val STEPS = arrayOf(
        Step("tf1off Default off means off and emits zero records", "offMeansOff"),
        Step("tf2lnk Link a bank emits plaid_closed, Plaid error codes, and ok completion with zero PII", "linkBank"),
        Step("tf3ref Refresh accounts emits ok, item_login_required, and refresh_unavailable", "refreshAccounts"),
        Step("tf4cat Categorize transaction emits attempt ok and undo emits moqui.undo with zero PII", "categorizeAndUndo"),
        Step("tf5bdg Set a budget emits attempt ok with zero amount or category PII", "setBudget"),
        Step("tf6fnd Find a transaction emits zero-result moqui.search bucket and completes on open with zero PII", "findTransaction"),
        Step("tf7grd Level gating, bounded queue <= 512, off clears queue, and safeCode privacy guard", "levelQueueAndGuard"),
    )

    private fun assertNoCanary(records: List<AttemptEmitter.Record>, vararg canaries: String) {
        val text = records.joinToString("\n") { r ->
            "${r.kind}|${r.name}|" + r.attributes.entries.joinToString(";") { "${it.key}=${it.value}" }
        }
        for (c in canaries) {
            check(!text.contains(c), "Privacy leak: found canary [$c] in $text")
        }
    }

    @JvmStatic fun offMeansOff() {
        same(AttemptEmitter.Level.OFF, AttemptEmitter.getLevel(), "default level must be OFF")
        val (phone, _) = Books.linked()
        phone.tab("Transactions")
        phone.tap("Bakery").type("Category or Income", "Meals").tap("Save decision").unlock()
        phone.tap("Undo last change").unlock()
        same(0, AttemptEmitter.snapshot().size, "OFF must emit zero records")
    }

    @JvmStatic fun linkBank() {
        val now = AtomicLong(1_750_000_000_000L)
        AttemptEmitter.setClock { now.addAndGet(50) }
        val (phone, plaid) = Books.linked()
        phone.tap("Lock").tap("Switch to Company").tap("Unlock saved accounts").unlock()

        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)

        // 1. Plaid closed
        phone.tap("Add account with Plaid").unlock()
        phone.exitLink()
        val closed = AttemptEmitter.drain().filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_LINK_BANK }
        same(1, closed.size, "expected 1 plaid_closed span")
        same(AttemptEmitter.OUTCOME_FAILED, closed[0].attributes["moqui.attempt.outcome"], "failed")
        same("plaid_closed", closed[0].attributes["moqui.attempt.reason"], "reason plaid_closed")

        // 2. Plaid error from explain(): INVALID_API_KEYS
        plaid.fail("link/token/create", "INVALID_API_KEYS")
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        val badKeys = AttemptEmitter.drain().filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_LINK_BANK }
        same(1, badKeys.size, "expected 1 invalid_api_keys span")
        same(AttemptEmitter.OUTCOME_FAILED, badKeys[0].attributes["moqui.attempt.outcome"], "failed")
        same("invalid_api_keys", badKeys[0].attributes["moqui.attempt.reason"], "reason invalid_api_keys")

        // 3. Full Link + Finish -> ok
        phone.tap("Unlock saved accounts").unlock().tap("Add account with Plaid").unlock()
        val biz = plaid.bank("access-secret-999", "ins_biz").apply {
            account("b1", "SecretOperatingAcct", "98765.43", mask = "4321")
            add("ads", "b1", Books.day(2), "123.45", "SecretVendor")
        }
        phone.finishLink(plaid.linkable(biz), biz.institution)
        phone.unlock()
        val recs = AttemptEmitter.drain()
        val linkOk = recs.filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_LINK_BANK }
        same(1, linkOk.size, "expected 1 link ok span")
        same(AttemptEmitter.OUTCOME_OK, linkOk[0].attributes["moqui.attempt.outcome"], "link ok")
        assertNoCanary(recs, "SecretOperatingAcct", "98765", "SecretVendor", "access-secret", "4321")
    }

    @JvmStatic fun refreshAccounts() {
        val now = AtomicLong(1_750_000_100_000L)
        AttemptEmitter.setClock { now.addAndGet(50) }
        val (phone, plaid) = Books.linked()
        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)

        // 1. Refresh ok
        phone.tap("Refresh").unlock()
        val okSpans = AttemptEmitter.drain().filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_REFRESH_ACCOUNTS }
        same(1, okSpans.size, "expected 1 refresh ok span")
        same(AttemptEmitter.OUTCOME_OK, okSpans[0].attributes["moqui.attempt.outcome"], "refresh ok")

        // 2. ITEM_LOGIN_REQUIRED
        plaid.fail("accounts/get", "ITEM_LOGIN_REQUIRED")
        phone.tap("Refresh").unlock()
        val loginReq = AttemptEmitter.drain().filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_REFRESH_ACCOUNTS }
        same(1, loginReq.size, "expected 1 item_login_required span")
        same(AttemptEmitter.OUTCOME_FAILED, loginReq[0].attributes["moqui.attempt.outcome"], "failed")
        same("item_login_required", loginReq[0].attributes["moqui.attempt.reason"], "reason item_login_required")

        // 3. Network down with cached dashboard -> refresh_unavailable
        plaid.down["accounts/get"] = 1
        phone.tap("Refresh").unlock()
        val unavail = AttemptEmitter.drain().filter { it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_REFRESH_ACCOUNTS }
        same(1, unavail.size, "expected 1 refresh_unavailable span")
        same(AttemptEmitter.OUTCOME_FAILED, unavail[0].attributes["moqui.attempt.outcome"], "failed")
        same("refresh_unavailable", unavail[0].attributes["moqui.attempt.reason"], "reason refresh_unavailable")
    }

    @JvmStatic fun categorizeAndUndo() {
        val now = AtomicLong(1_750_000_200_000L)
        AttemptEmitter.setClock { now.addAndGet(50) }
        val (phone, _) = Books.linked()
        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)

        phone.tab("Transactions")
        phone.tap("Bakery").type("Category or Income", "SecretDiningCat").type("Note", "Private note 42").tap("Save decision").unlock()
        phone.tap("Undo last change").unlock()

        val recs = AttemptEmitter.drain()
        val catSpan = recs.single { it.name == AttemptEmitter.SPAN_ATTEMPT && it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_CATEGORIZE }
        same(AttemptEmitter.OUTCOME_OK, catSpan.attributes["moqui.attempt.outcome"], "categorize ok")
        check((catSpan.attributes["moqui.input.pointer"] as Long) >= 2L, "pointer >= 2")

        val undo = recs.single { it.name == AttemptEmitter.EVENT_UNDO }
        same(AttemptEmitter.UNDO_CHANGE, undo.attributes["moqui.undo.of"], "undo.of")
        assertNoCanary(recs, "Bakery", "SecretDiningCat", "Private note", "Checking")
    }

    @JvmStatic fun setBudget() {
        val now = AtomicLong(1_750_000_300_000L)
        AttemptEmitter.setClock { now.addAndGet(50) }
        val (phone, _) = Books.linked()
        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)

        phone.tab("Budget").tap("Create budget")
        phone.type("Income", "7654").type("Category", "SecretFood").type("Amount", "888")
        phone.tap("Review budget").tap("Save budget").unlock()

        val recs = AttemptEmitter.drain()
        val budgetSpan = recs.single { it.name == AttemptEmitter.SPAN_ATTEMPT && it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_SET_BUDGET }
        same(AttemptEmitter.OUTCOME_OK, budgetSpan.attributes["moqui.attempt.outcome"], "budget ok")
        check((budgetSpan.attributes["moqui.attempt.steps"] as Long) >= 2L, "steps >= 2")
        assertNoCanary(recs, "7654", "SecretFood", "888")
    }

    @JvmStatic fun findTransaction() {
        val now = AtomicLong(1_750_000_400_000L)
        AttemptEmitter.setClock { now.addAndGet(50) }
        val (phone, _) = Books.linked()
        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)

        phone.tab("Transactions")
        phone.type("Search merchants, accounts or categories", "NoSuchSecretMerchant99").tap("Search")
        phone.type("Search merchants, accounts or categories", "Bakery").tap("Search")
        phone.tap("Bakery")

        val recs = AttemptEmitter.drain()
        val searches = recs.filter { it.name == AttemptEmitter.EVENT_SEARCH }
        check(searches.any { it.attributes["moqui.search.scope"] == "transactions" && it.attributes["moqui.search.results"] == "0" },
            "expected zero-result moqui.search bucket")
        check(searches.any { it.attributes["moqui.search.scope"] == "transactions" && it.attributes["moqui.search.results"] == "1" },
            "expected 1-result moqui.search bucket")

        val findOk = recs.single { it.name == AttemptEmitter.SPAN_ATTEMPT && it.attributes["moqui.attempt.task"] == AttemptEmitter.TASK_FIND_TRANSACTION && it.attributes["moqui.attempt.outcome"] == AttemptEmitter.OUTCOME_OK }
        same(AttemptEmitter.OUTCOME_OK, findOk.attributes["moqui.attempt.outcome"], "find transaction ok")
        assertNoCanary(recs, "NoSuchSecretMerchant99", "Bakery")
    }

    @JvmStatic fun levelQueueAndGuard() {
        AttemptEmitter.setLevel(AttemptEmitter.Level.ERROR)
        AttemptEmitter.start(AttemptEmitter.TASK_LINK_BANK)
        AttemptEmitter.end(AttemptEmitter.TASK_LINK_BANK, AttemptEmitter.OUTCOME_FAILED, "plaid_closed")
        AttemptEmitter.start(AttemptEmitter.TASK_SET_BUDGET)
        AttemptEmitter.end(AttemptEmitter.TASK_SET_BUDGET, AttemptEmitter.OUTCOME_OK)
        AttemptEmitter.undo(AttemptEmitter.UNDO_CHANGE)
        AttemptEmitter.search("transactions", 0, false)
        same(1, AttemptEmitter.drain().size, "ERROR level admits only failed attempt")

        AttemptEmitter.setLevel(AttemptEmitter.Level.INTERACTION)
        for (i in 0 until 600) AttemptEmitter.undo(AttemptEmitter.UNDO_CHANGE)
        same(AttemptEmitter.MAX_QUEUE, AttemptEmitter.snapshot().size, "queue bounded at 512")

        AttemptEmitter.setLevel(AttemptEmitter.Level.OFF)
        same(0, AttemptEmitter.snapshot().size, "OFF clears queue")

        same(null, AttemptEmitter.safeCode("$1,234.56"), "currency rejected")
        same(null, AttemptEmitter.safeCode("Checking 12345678"), "account number rejected")
        same(null, AttemptEmitter.safeCode("alice@example.com"), "email rejected")
        same(null, AttemptEmitter.safeCode("a".repeat(65)), ">64 chars rejected")
        same("item_login_required", AttemptEmitter.safeCode("item_login_required"), "valid code accepted")
    }
}
