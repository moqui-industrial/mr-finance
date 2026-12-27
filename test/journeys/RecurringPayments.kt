package journeys

import journeys.Journey.Step
import journeys.Journey.check
import journeys.Journey.same

/** Story RecurringPayments: the Recurring page (FinanceActivity.calendar, Bill.dates) of a saved book. */
object RecurringPayments {
    @JvmField val STEPS = arrayOf(
        Step("crc1v Recurring: Scheduled payments, the total and the forecast text", "crc1v"),
        Step("crc2a Save Rent 100 monthly from the first: Rent under its date; 0 gives Check the name, amounts and date.", "crc2a"),
        Step("crc4m Regression: a monthly payment from 2028-01-31 falls on 2028-02-29 and 2028-03-31", "crc4m"),
        Step("crc5s Charges of one merchant in three months: Review possible subscriptions, the form with the last amount; Cancel saves nothing", "crc5s"),
        Step("crc6n A payment due later this month shows in Needs attention", "crc6n"),
    )

    private fun recurring(phone: Phone) = phone.tab("Dashboard").tap("Recurring")

    @JvmStatic fun crc1v() {
        val (phone, _) = Books.linked()
        recurring(phone)
        phone.see("Scheduled payments", "$0.00", "Forecast only. Posted transactions determine spending.", "Add recurring payment")
    }

    @JvmStatic fun crc2a() {
        val (phone, _) = Books.linked()
        recurring(phone).tap("Add recurring payment")
        phone.type("Merchant", "Rent").type("Payment", "0").tap("Save payment")
        same(listOf("Check the name, amounts and date."), phone.device.toasts, "the message for 0")
        check(!phone.prompted(), "no save")
        phone.type("Payment", "100").tap("Save payment").unlock()
        recurring(phone)
        val date = Books.month.atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d"))
        val t = phone.texts()
        check(t.indexOf(date) in 0 until t.indexOf("Rent"), "Rent under $date: $t")
        phone.see("$100.00")
    }

    @JvmStatic fun crc4m() {
        fake.Clock.set("2028-01-31T12:00") // the phone's date: the month end of the first payment
        val (phone, _) = Books.linked()
        recurring(phone).tap("Add recurring payment")
        same("2028-01-01", phone.field("First due date (YYYY-MM-DD)").text.toString(), "the default first date")
        phone.type("Merchant", "Rent").type("Payment", "100").type("First due date (YYYY-MM-DD)", "2028-01-31").tap("Save payment").unlock()
        recurring(phone)
        phone.see("January 2028", "Mon, Jan 31", "Rent")
        phone.tap("Next month")
        phone.see("February 2028", "Tue, Feb 29", "Rent")
        phone.tap("Next month")
        phone.see("March 2028", "Fri, Mar 31", "Rent")
    }

    @JvmStatic fun crc5s() {
        val (phone, _) = Books.linked()
        recurring(phone)
        phone.see("Review possible subscriptions", "Confirm the schedule before adding a forecast.", "Transit", "$30.00")
        phone.tap("Transit")
        same("Recurring payment", phone.title(), "the form")
        same("Transit", phone.field("Merchant").text.toString(), "the merchant")
        same("30.00", phone.field("Payment").text.toString(), "the last amount")
        same(Books.day(8, 1), phone.field("First due date (YYYY-MM-DD)").text.toString(), "the last date")
        phone.tap("Cancel")
        same(true, phone.ledger().bills.isEmpty(), "no saved payment")
        phone.see("Review possible subscriptions")
    }

    @JvmStatic fun crc6n() {
        val (phone, _) = Books.linked()
        val due = Books.month.atEndOfMonth().toString()
        recurring(phone).tap("Add recurring payment")
        phone.type("Merchant", "Rent").type("Payment", "100").type("First due date (YYYY-MM-DD)", due).tap("Save payment").unlock()
        phone.tab("Dashboard")
        phone.see("Needs attention", "Rent · $due", "$100.00")
    }
}
