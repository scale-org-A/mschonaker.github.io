package io.github.mschonaker.search.es7;

import io.github.mschonaker.search.SearchClient;
import io.github.mschonaker.search.SearchClientProvider;

import java.net.URI;

public final class Es7Provider implements SearchClientProvider {

    @Override
    public String id() {
        return "es7";
    }

    @Override
    public SearchClient open(URI endpoint) {
        return new Es7SearchClient(endpoint);
    }
}
