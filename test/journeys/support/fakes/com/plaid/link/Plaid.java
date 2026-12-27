package com.plaid.link;
public final class Plaid {
    public static PlaidHandler createPlaidLinkSession(android.content.Context c, com.plaid.link.configuration.LinkTokenConfiguration config) {
        if (config.token.isEmpty()) throw new IllegalStateException("No link token");
        return new PlaidHandler(config.token);
    }
}
