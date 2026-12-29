package naive;

public final class CollisionDemo {

    public static void main(String[] args) throws Exception {
        String host = System.getProperty("cluster.host", "localhost");
        System.out.println(Plain7.run(host, Integer.getInteger("es7.port", 9200)));
        System.out.println(Plain8.run(host, Integer.getInteger("es8.port", 9201)));
        System.out.println(Plain9.run(host, Integer.getInteger("es9.port", 9202)));
    }
}
