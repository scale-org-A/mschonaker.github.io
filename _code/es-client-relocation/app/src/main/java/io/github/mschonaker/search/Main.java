package io.github.mschonaker.search;

import java.net.URI;

public final class Main {

    public static void main(String[] args) throws Exception {
        URI endpoint = URI.create(System.getProperty("search.endpoint", "http://localhost:9200"));
        try (SearchClient client = SearchClients.fromProperty(endpoint)) {
            String id = client.id();
            String index = "demo-" + id;
            client.index(index, "1",
                "{\"text\":\"hello from " + id + "\",\"client\":\"" + id + "\"}");
            System.out.println("selected=" + id + " hits=" + client.search(index, "hello"));
        }
    }
}
