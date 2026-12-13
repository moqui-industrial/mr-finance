suite(["FinanceWalk"], {
    server: {
        components: ["mr-boss"],
        specs: ["AccountingClientFixtures"],
        conf: "conf/MoquiDevConf.xml",
        properties: {mail_capture_sends: "true"}
    }
})
