package contracts

import journeys.Books
import journeys.FakePlaid
import journeys.Journey.Step
import journeys.Journey.same
import java.io.File

/**
 * Contract: the reason that the released app shows for each Plaid error code (FinanceActivity.explain), on the
 * dashboard after a failed refresh of a one-bank book. The baseline is test/contracts/plaid-reasons.txt, one line a
 * case: `<error code, or network> | <the red reason line>`. A change of any reason fails until the owner approves
 * the new baseline.
 */
object PlaidReasons {
    @JvmField val STEPS = arrayOf(Step("plaid-reasons The reason of each Plaid error code matches test/contracts/plaid-reasons.txt", "check"))

    @JvmStatic fun check() {
        val baseline = File(System.getProperty("journey.root"), "test/contracts/plaid-reasons.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(" | ", limit = 2) }
        val (phone, plaid) = Books.linked()
        val seen = mutableListOf<String>()
        for ((code, _) in baseline) {
            if (code == "network") plaid.down["accounts/get"] = 1 else plaid.fail("accounts/get", code)
            phone.tap("Refresh").unlock()
            phone.tab("Dashboard")
            val t = phone.texts()
            val reason = t[t.indexOfFirst { it.endsWith(" · Refresh unavailable") } + 1]
            seen.add("$code | $reason")
        }
        same(baseline.map { it.joinToString(" | ") }.joinToString("\n"), seen.joinToString("\n"), "the reasons")
    }
}
