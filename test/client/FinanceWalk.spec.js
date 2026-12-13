feature("treasury opens Mr. Finance and saves a monthly food limit", {
    expect() {
        const page = browser.newPage({user: "finance.treasury", timeout: 10})
        page.allowProblems(/userPhoto\?userId=/)
        page.goto("/qapps/Finance/Overview").status === 200
        page.waitFor(() => document.querySelector(".mrf")?.innerText.includes("Operating account"))
        page.evaluate(() => !!document.querySelector('link[rel="icon"][href^="data:image/png"]'))
        page.getByRole("button", {name: "Budget", exact: true}).click()
        const spent = page
            .getByLabel("Food limit")
            .evaluate(input =>
                Number(input.closest(".mrf-sep").querySelector("small").innerText.split(" spent")[0].replace(/[$,]/g, ""))
            )
        page.getByLabel("Food limit").fill((spent + 170).toFixed(2))
        page.locator('form:has(input[aria-label="Food limit"])').getByRole("button", {name: "Save"}).click()
        page.waitFor(() => document.querySelector(".mrf")?.innerText.includes("$170.00 left"))
        page.getByRole("button", {name: "Banking", exact: true}).click()
        page.getByLabel("Destination account").evaluate(select => {
            select.value = Array.from(select.options).find(o => o.text.includes("Operating account")).value
            select.dispatchEvent(new Event("change", {bubbles: true}))
            return !!select.value
        })
        const month = page.getByLabel("Month", {exact: true}).value()
        page.getByLabel("Statement text").fill(
            "Date,Description,Amount,Reference\n" + month + "-02,Bookshop,-18.23,READ" + Date.now()
        )
        page.getByRole("button", {name: "Review statement", exact: true}).click()
        page.getByRole("button", {name: /Import 1 new rows/}).click()
        page.getByRole("button", {name: /^OK$/i}).click()
        page.waitFor(() => document.querySelector(".mrf")?.innerText.includes("1 imported"))
        page.getByRole("button", {name: "Transactions", exact: true}).click()
        page.getByLabel("Search merchants").fill("Bookshop")
        page.getByRole("button", {name: /Uncategorized/}).click()
        page.getByLabel("Note", {exact: true}).fill("Receipt saved")
        page.getByRole("button", {name: "Save changes", exact: true}).click()
        page.waitFor(() => !document.querySelector(".q-dialog") && document.querySelector(".mrf")?.innerText.includes("Bookshop"))
        page.getByLabel("Search merchants").fill("Receipt saved")
        page.text().includes("Bookshop")
    }
})
