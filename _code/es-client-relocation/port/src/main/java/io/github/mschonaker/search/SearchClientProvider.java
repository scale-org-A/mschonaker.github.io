package io.github.mschonaker.search;

import java.net.URI;

public interface SearchClientProvider {

    String id();

    SearchClient open(URI endpoint);
}
