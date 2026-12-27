package auth

import journeys.Books
import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same
import java.io.File

/**
 * Auth & isolation tests for MR Finance:
 * - Legacy unused android/FinanceActivity.kt wrapper is removed.
 * - Active android/phone/src/main/java/FinanceActivity.kt keeps BiometricPrompt unlock,
 *   locks immediately on onStop(), and locks after 120 s of inactivity.
 */
object BiometricLockTest {
    @JvmField val STEPS = arrayOf(
        Step("legacy wrapper removed and active FinanceActivity present", "legacyWrapperRemoved"),
        Step("locks immediately on onStop() and clears sensitive dashboard", "locksOnStop"),
        Step("locks after 120 s idle and resets idle timer on user touch", "locksOnIdle120s"),
    )

    @JvmStatic fun legacyWrapperRemoved() {
        val root = File(System.getProperty("journey.root", "."))
        val legacy = File(root, "android/FinanceActivity.kt")
        val active = File(root, "android/phone/src/main/java/FinanceActivity.kt")
        check(!legacy.exists(), "Stale legacy wrapper android/FinanceActivity.kt must be removed")
        check(active.isFile, "Active android/phone/src/main/java/FinanceActivity.kt must remain intact")
        val src = active.readText()
        check(src.contains("BiometricPrompt"), "Active FinanceActivity must keep BiometricPrompt")
        check(src.contains("120_000"), "Active FinanceActivity must keep 120 s idle lock")
    }

    @JvmStatic fun locksOnStop() {
        val (phone, _) = Books.linked()
        phone.tap("Lock")
        same("Unlock your accounts", phone.title(), "locked screen before biometric unlock")
        phone.tap("Unlock saved accounts")
        check(phone.prompted(), "BiometricPrompt must be shown to unlock vault")
        phone.unlock()
        phone.see("Dashboard", "Bakery")
        // Leaving the activity triggers onStop() -> must immediately lock back to home().
        phone.leave().comeBack()
        same("Unlock your accounts", phone.title(), "onStop() must immediately lock")
        phone.notSee("Bakery")
    }

    @JvmStatic fun locksOnIdle120s() {
        val (phone, _) = Books.linked()
        phone.tap("Lock").tap("Unlock saved accounts").unlock()
        phone.see("Bakery")
        phone.idle(119_000)
        phone.see("Bakery")
        phone.touch() // resets the 120 s idle timer
        phone.idle(119_000)
        phone.see("Bakery")
        phone.idle(1_000)
        same("Unlock your accounts", phone.title(), "120 s idle must lock")
        phone.notSee("Bakery")
    }
}
