package io.github.mschonaker.search;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchClientTest {

    private static final Map<String, ElasticsearchContainer> CONTAINERS = Map.of(
        "es7", container("7.17.29"),
        "es8", container("8.19.24"),
        "es9", container("9.5.6"));

    private static ElasticsearchContainer container(String version) {
        return new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:" + version))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m");
    }

    private static URI endpoint(String id) {
        return URI.create("http://" + CONTAINERS.get(id).getHttpHostAddress());
    }

    @BeforeAll
    static void startContainers() {
        CONTAINERS.values().forEach(ElasticsearchContainer::start);
    }

    @AfterAll
    static void stopContainers() {
        CONTAINERS.values().forEach(ElasticsearchContainer::stop);
    }

    @AfterEach
    void clearProperty() {
        System.clearProperty("search.client");
    }

    @ParameterizedTest
    @ValueSource(strings = {"es7", "es8", "es9"})
    void contract(String id) throws Exception {
        System.setProperty("search.client", id);

        try (SearchClient client = SearchClients.fromProperty(endpoint(id))) {
            assertEquals(id, client.id());

            String index = "contract-" + id;
            client.index(index, "1",
                "{\"text\":\"hello from the " + id + " adapter\",\"client\":\"" + id + "\"}");

            List<String> hits = client.search(index, "hello");
            assertEquals(1, hits.size());
            assertTrue(hits.get(0).contains("\"client\":\"" + id + "\""));
            System.out.println("client=" + client.id() + " endpoint=" + endpoint(id) + " hit=" + hits.get(0));
        }
    }

    @Test
    void allThreeClientsCoexist() throws Exception {
        try (SearchClient seven = SearchClients.open("es7", endpoint("es7"));
             SearchClient eight = SearchClients.open("es8", endpoint("es8"));
             SearchClient nine = SearchClients.open("es9", endpoint("es9"))) {

            seven.index("coexist", "1", "{\"text\":\"alpha written by the seven client\",\"client\":\"es7\"}");
            eight.index("coexist", "1", "{\"text\":\"bravo written by the eight client\",\"client\":\"es8\"}");
            nine.index("coexist", "1", "{\"text\":\"charlie written by the nine client\",\"client\":\"es9\"}");

            assertEquals(1, seven.search("coexist", "alpha").size());
            assertEquals(1, eight.search("coexist", "bravo").size());
            assertEquals(1, nine.search("coexist", "charlie").size());

            assertTrue(seven.search("coexist", "charlie").isEmpty());
            assertTrue(nine.search("coexist", "alpha").isEmpty());

            System.out.println("es7 on " + endpoint("es7") + " -> " + seven.search("coexist", "alpha"));
            System.out.println("es8 on " + endpoint("es8") + " -> " + eight.search("coexist", "bravo"));
            System.out.println("es9 on " + endpoint("es9") + " -> " + nine.search("coexist", "charlie"));
        }
    }

    @Test
    void unknownIdFails() {
        try {
            SearchClients.open("es10", URI.create("http://localhost:1"));
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("es10"));
        }
    }
}
