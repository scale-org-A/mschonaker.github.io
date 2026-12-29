package naive;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;

public final class Plain8 {

    private Plain8() {
    }

    public static String run(String host, int port) throws Exception {
        String jar = ElasticsearchClient.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        try (RestClient rest = RestClient.builder(new HttpHost(host, port, "http")).build()) {
            ElasticsearchClient client = new ElasticsearchClient(
                new RestClientTransport(rest, new Jackson3JsonpMapper()));
            return "plain8  ElasticsearchClient from " + jar.substring(jar.lastIndexOf('/') + 1)
                + "   server " + client.info().version().number();
        }
    }
}
