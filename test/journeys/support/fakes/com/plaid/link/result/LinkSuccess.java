package com.plaid.link.result;
public final class LinkSuccess extends LinkResult {
    final String token; final LinkSuccessMetadata metadata;
    public LinkSuccess(String token, LinkSuccessMetadata m) { this.token = token; metadata = m; }
    public String getPublicToken() { return token; }
    public LinkSuccessMetadata getMetadata() { return metadata; }
}
