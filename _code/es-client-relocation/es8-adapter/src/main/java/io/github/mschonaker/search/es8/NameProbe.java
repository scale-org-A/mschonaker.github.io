package io.github.mschonaker.search.es8;

public final class NameProbe {

    private NameProbe() {
    }

    public static String fromConstant() throws Exception {
        return Class.forName("co.elastic.clients.elasticsearch.ElasticsearchClient").getName();
    }

    public static String fromAssembledName() throws Exception {
        String name = String.join(".", "co", "elastic", "clients", "elasticsearch", "ElasticsearchClient");
        return Class.forName(name).getName();
    }

    public static String fromProperty() throws Exception {
        return Class.forName(System.getProperty("probe.class")).getName();
    }
}
