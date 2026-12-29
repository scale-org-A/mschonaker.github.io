package io.github.mschonaker.search.es9;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;
import io.github.mschonaker.search.SearchClient;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.util.List;

public final class Es9SearchClient implements SearchClient {

    private final Rest5Client rest;
    private final ElasticsearchClient client;

    public Es9SearchClient(URI endpoint) {
        this.rest = Rest5Client.builder(endpoint).build();
        this.client = new ElasticsearchClient(
            new Rest5ClientTransport(rest, new Jackson3JsonpMapper()));
    }

    @Override
    public String id() {
        return "es9";
    }

    @Override
    public void index(String index, String documentId, String json) throws IOException {
        client.index(i -> i.index(index).id(documentId).refresh(Refresh.WaitFor).withJson(new StringReader(json)));
    }

    @Override
    public List<String> search(String index, String query) throws IOException {
        SearchResponse<JsonNode> response = client.search(
            s -> s.index(index).query(q -> q.match(m -> m.field("text").query(query))),
            JsonNode.class);
        return response.hits().hits().stream().map(hit -> hit.source().toString()).toList();
    }

    @Override
    public void close() throws IOException {
        rest.close();
    }
}
