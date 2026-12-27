package com.plaid.link.configuration;
public final class LinkTokenConfiguration {
    public final String token;
    LinkTokenConfiguration(String t) { token = t; }
    public static final class Builder { String token = ""; public Builder token(String t) { token = t; return this; } public LinkTokenConfiguration build() { return new LinkTokenConfiguration(token); } }
}
