package io.github.mschonaker.search;

import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

public final class ProbeMain {

    private static final ThreadMXBean BEAN = ManagementFactory.getThreadMXBean();
    private static Set<String> previous = Set.of();

    public static void main(String[] args) throws Exception {
        literals();
        resources();
        threads();
    }

    private static void literals() throws Exception {
        Class<?> probe = Class.forName("io.github.mschonaker.search.es8.NameProbe");
        for (String method : new String[] {"fromConstant", "fromAssembledName", "fromProperty"}) {
            try {
                System.out.println(method + " -> " + probe.getMethod(method).invoke(null));
            } catch (Throwable failure) {
                System.out.println(method + " -> " + failure.getCause());
            }
        }
    }

    private static void resources() {
        ClassLoader loader = ProbeMain.class.getClassLoader();
        String original = "co/elastic/clients/version.properties";
        String relocated = "es8/co/elastic/clients/version.properties";
        System.out.println("getResourceAsStream(original) -> "
            + (loader.getResourceAsStream(original) == null ? "null" : "found"));
        try (InputStream in = loader.getResourceAsStream(relocated)) {
            Properties props = new Properties();
            props.load(in);
            System.out.println("getResourceAsStream(relocated) -> " + props.getProperty("version"));
        } catch (Exception e) {
            System.out.println("getResourceAsStream(relocated) -> " + e);
        }
    }

    private static void threads() throws Exception {
        report("at start");

        try (SearchClient seven = SearchClients.open("es7", endpoint("es7", 9200))) {
            report("es7 open");
            try (SearchClient eight = SearchClients.open("es8", endpoint("es8", 9201))) {
                report("es8 open");
                try (SearchClient nine = SearchClients.open("es9", endpoint("es9", 9202))) {
                    report("es9 open");
                    seven.index("probe", "1", "{\"text\":\"alpha es7\",\"client\":\"es7\"}");
                    eight.index("probe", "1", "{\"text\":\"bravo es8\",\"client\":\"es8\"}");
                    nine.index("probe", "1", "{\"text\":\"charlie es9\",\"client\":\"es9\"}");
                    System.out.println("es7 hits = " + seven.search("probe", "alpha"));
                    System.out.println("es8 hits = " + eight.search("probe", "bravo"));
                    System.out.println("es9 hits = " + nine.search("probe", "charlie"));
                }
                report("es9 closed");
            }
            report("es8 closed");
        }
        report("es7 closed");
    }

    private static URI endpoint(String id, int fallbackPort) {
        return URI.create(System.getProperty("search.endpoint." + id, "http://localhost:" + fallbackPort));
    }

    private static void report(String label) {
        System.out.println("threads " + label + " = " + BEAN.getThreadCount()
            + ", new: " + java.util.Arrays.toString(newNames()));
        previous = threadNames();
    }

    private static String[] newNames() {
        return threadNames().stream().filter(name -> !previous.contains(name)).toArray(String[]::new);
    }

    private static Set<String> threadNames() {
        Set<String> names = new LinkedHashSet<>();
        for (ThreadInfo info : BEAN.getThreadInfo(BEAN.getAllThreadIds())) {
            if (info != null) {
                names.add(info.getThreadName().replaceAll("\\d+", "N"));
            }
        }
        return names;
    }
}
