package io.github.mschonaker.search.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.mschonaker.search.SearchClient;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.util.List;

public final class Es8SearchClient implements SearchClient {

    private final RestClient rest;
    private final ElasticsearchClient client;

    public Es8SearchClient(URI endpoint) {
        this.rest = RestClient.builder(
            new HttpHost(endpoint.getHost(), endpoint.getPort(), endpoint.getScheme())).build();
        this.client = new ElasticsearchClient(
            new RestClientTransport(rest, new Jackson3JsonpMapper()));
    }

    @Override
    public String id() {
        return "es8";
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
