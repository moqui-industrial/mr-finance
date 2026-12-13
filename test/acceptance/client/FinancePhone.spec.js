feature("a phone shows cash flow and account actions without sideways scrolling", {
    expect() {
        const page = browser.newPage({user: "finance.treasury", viewport: {width: 390, height: 844}})
        page.allowProblems(/userPhoto\?userId=/)
        page.goto("/qapps/Finance/Overview").status === 200
        page.waitFor(() => document.querySelector(".mrf")?.innerText.includes("Operating account"))
        page.evaluate(() => document.querySelector(".mrf").scrollWidth <= 390 && document.documentElement.scrollWidth <= 390)
        page.getByRole("button", {name: "Accounts", exact: true}).click()
        page.getByRole("link", {name: /Reconcile balances/}).isVisible()
        page.getByRole("button", {name: /Operating account/}).click()
        page.getByLabel("Search merchants").isVisible()
        page.evaluate(() => document.querySelector(".mrf").scrollWidth <= 390 && document.documentElement.scrollWidth <= 390)
        for (const title of ["Budget", "Reports", "Banking", "Net worth", "Rules", "Goals", "Recurring"]) {
            page.getByRole("button", {name: title, exact: true}).click()
            assert(
                page.evaluate(
                    () => document.querySelector(".mrf").scrollWidth <= 390 && document.documentElement.scrollWidth <= 390
                ),
                title + " must fit the phone"
            )
        }
    }
})
