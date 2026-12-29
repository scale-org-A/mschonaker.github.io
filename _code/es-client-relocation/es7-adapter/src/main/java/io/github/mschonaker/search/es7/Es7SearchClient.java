package io.github.mschonaker.search.es7;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.json.JsonData;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.mschonaker.search.SearchClient;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.util.List;

public final class Es7SearchClient implements SearchClient {

    private final RestClient rest;
    private final JsonpMapper mapper;
    private final ElasticsearchClient client;

    public Es7SearchClient(URI endpoint) {
        this.rest = RestClient.builder(
            new HttpHost(endpoint.getHost(), endpoint.getPort(), endpoint.getScheme())).build();
        this.mapper = new JacksonJsonpMapper();
        this.client = new ElasticsearchClient(new RestClientTransport(rest, mapper));
    }

    @Override
    public String id() {
        return "es7";
    }

    @Override
    public void index(String index, String documentId, String json) throws IOException {
        client.index(i -> i.index(index).id(documentId).refresh(Refresh.WaitFor)
            .withJson(mapper.jsonProvider().createParser(new StringReader(json)), mapper));
    }

    @Override
    public List<String> search(String index, String query) throws IOException {
        SearchResponse<JsonData> response = client.search(
            s -> s.index(index).query(q -> q.match(m -> m.field("text").query(query))),
            JsonData.class);
        return response.hits().hits().stream().map(hit -> hit.source().toJson().toString()).toList();
    }

    @Override
    public void close() throws IOException {
        rest.close();
    }
}
