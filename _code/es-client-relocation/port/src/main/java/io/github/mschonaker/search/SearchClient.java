package io.github.mschonaker.search;

import java.io.IOException;
import java.util.List;

public interface SearchClient extends AutoCloseable {

    String id();

    void index(String index, String documentId, String json) throws IOException;

    List<String> search(String index, String query) throws IOException;

    @Override
    void close() throws IOException;
}
