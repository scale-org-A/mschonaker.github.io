package io.github.mschonaker.search.es8;

import io.github.mschonaker.search.SearchClient;
import io.github.mschonaker.search.SearchClientProvider;

import java.net.URI;

public final class Es8Provider implements SearchClientProvider {

    @Override
    public String id() {
        return "es8";
    }

    @Override
    public SearchClient open(URI endpoint) {
        return new Es8SearchClient(endpoint);
    }
}
