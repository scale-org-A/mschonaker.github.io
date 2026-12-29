package naive;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;

public final class Plain7 {

    private Plain7() {
    }

    public static String run(String host, int port) throws Exception {
        String jar = ElasticsearchClient.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        try (RestClient rest = RestClient.builder(new HttpHost(host, port, "http")).build()) {
            ElasticsearchClient client = new ElasticsearchClient(
                new RestClientTransport(rest, new JacksonJsonpMapper()));
            return "plain7  ElasticsearchClient from " + jar.substring(jar.lastIndexOf('/') + 1)
                + "   server " + client.info().version().number();
        }
    }
}
