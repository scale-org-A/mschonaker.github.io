package naive;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.rest5_client.Rest5ClientTransport;
import co.elastic.clients.transport.rest5_client.low_level.Rest5Client;

import java.net.URI;

public final class Plain9 {

    private Plain9() {
    }

    public static String run(String host, int port) throws Exception {
        String jar = ElasticsearchClient.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        try (Rest5Client rest = Rest5Client.builder(URI.create("http://" + host + ":" + port)).build()) {
            ElasticsearchClient client = new ElasticsearchClient(
                new Rest5ClientTransport(rest, new Jackson3JsonpMapper()));
            return "plain9  ElasticsearchClient from " + jar.substring(jar.lastIndexOf('/') + 1)
                + "   server " + client.info().version().number();
        }
    }
}
