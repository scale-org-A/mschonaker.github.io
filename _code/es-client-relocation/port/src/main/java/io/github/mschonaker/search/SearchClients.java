package io.github.mschonaker.search;

import java.net.URI;
import java.util.ServiceLoader;

public final class SearchClients {

    private SearchClients() {
    }

    public static SearchClient fromProperty(URI endpoint) {
        return open(System.getProperty("search.client", "es8"), endpoint);
    }

    public static SearchClient open(String id, URI endpoint) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (SearchClientProvider provider : ServiceLoader.load(SearchClientProvider.class, loader)) {
            if (provider.id().equals(id)) {
                return provider.open(endpoint);
            }
        }
        throw new IllegalArgumentException("no search client registered for " + id);
    }
}
