package io.github.mschonaker.search.es9;

import io.github.mschonaker.search.SearchClient;
import io.github.mschonaker.search.SearchClientProvider;

import java.net.URI;

public final class Es9Provider implements SearchClientProvider {

    @Override
    public String id() {
        return "es9";
    }

    @Override
    public SearchClient open(URI endpoint) {
        return new Es9SearchClient(endpoint);
    }
}
