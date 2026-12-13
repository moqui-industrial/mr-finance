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
        for (const title of ["Cash Flow", "Budget", "Reports", "Banking", "Net worth", "Rules", "Goals", "Recurring"]) {
            if (!["Budget", "Cash Flow"].includes(title)) page.getByRole("button", {name: "Navigation", exact: true}).click()
            page.getByRole("button", {name: title, exact: true}).click()
            assert(
                page.evaluate(
                    () => document.querySelector(".mrf").scrollWidth <= 390 && document.documentElement.scrollWidth <= 390
                ),
                title + " must fit the phone"
            )
        }
        // A user without an active organization sees setup instructions without invented balances.
        page.evaluate(() => {
            const original = window.fetch
            window.fetch = (url, options) => {
                if (!String(url).includes("/Finance/Overview/summary")) return original(url, options)
                window.fetch = original
                return Promise.resolve(new Response(JSON.stringify({needsOrganization:true}), {status:200}))
            }
            const month = document.querySelector(".mrf input[type=month]")
            month.value = "2026-12"
            return month.dispatchEvent(new Event("change", {bubbles:true}))
        })
        page.waitFor(() => document.querySelector(".mrf")?.innerText.includes("Mercury through Plaid"))
        page.getByRole("button", {name:"Dashboard", exact:true}).click()
        page.getByRole("link", {name:"Open Banking", exact:true}).isVisible()
        page.evaluate(() => !document.querySelector(".mrf").innerText.includes("$") && !document.querySelector(".mrf-wealth"))
        page.getByRole("button", {name:"Transactions", exact:true}).click()
        page.evaluate(() => !document.querySelector(".mrf-entry") && document.querySelector(".mrf").scrollWidth <= 390)
    }
})
