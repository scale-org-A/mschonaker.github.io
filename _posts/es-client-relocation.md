---
id: es-client-relocation
title: "Three Elasticsearch Clients in One JVM"
summary: One artifact that talks to Elasticsearch 7, 8, and 9, selected by a property at load time. A narrow port, one shaded module per version, and relocation of every colliding package.
date: 2026-11-15
tags: elasticsearch, java, maven, architecture
image: /images/es-client-relocation.jpg
---

# Three Elasticsearch Clients in One JVM

A cluster migration does not move every cluster on the same day. Some are still on Elasticsearch 7.17, some on 8.19, the new ones on 9.5, and one application has to serve all three. The version is not known when you compile. It is known when the process starts, from configuration the operator sets.

The requirement, stated precisely: one artifact, one process, the operator sets `search.client=es7`, `es8`, or `es9`, and the application selects the client when it loads.

The obstacle is the Java class model. The official clients are `co.elastic.clients:elasticsearch-java` 7.17.29, 8.19.24, and 9.5.6, and all three publish classes under `co.elastic.clients.*`. The JVM resolves one class per fully qualified name for the whole process, so a classpath with three clients gives you one client plus two copies of everything that never loads.

Elasticsearch is the instance, not the problem. The problem is any library that keeps its package names across a major version.

## Not only Elasticsearch

A shared package is a package that one process can load only once. Counted from the class entries of two builds of each library:

| Library | Older | Newer | Shared packages |
|---|---|---|---|
| `elasticsearch-java` | 8.19.24 | 9.5.6 | 225 of 226 and 236 |
| `elasticsearch-java` | 7.17.29 | 8.19.24 | 168 of 174 and 226 |
| `lucene-core` | 9.12.3 | 10.6.0 | 33 of 35 and 36 |
| `kafka-clients` | 3.9.2 | 4.4.0 | 70 of 71 and 96 |
| `jackson-databind` | 2.22.2 | 3.3.0 | 0 of 23 and 36 |

The last row is the escape hatch. Jackson 3 moved its code from `com.fasterxml.jackson` to `tools.jackson` before releasing, so the two coexist with no build trick, which is why the 9.5.6 tree carries Jackson 2.22.2 and 3.1.0 databind side by side and nothing breaks. `javax` to `jakarta` was the same move.

So the first question is not how to shade, it is whether the library renamed its root packages. If it did, depend on both and you need none of this. If it did not, you are solving it yourself.

## What the classpath does

Maven keeps one version of a `groupId:artifactId` and drops the others without a warning. A project that depends on all three, through three library modules:

```
[INFO] |  +- co.elastic.clients:elasticsearch-java:jar:7.17.29:compile
[INFO] |  \- (co.elastic.clients:elasticsearch-java:jar:8.19.24:compile - omitted for conflict with 7.17.29)
[INFO]    \- (co.elastic.clients:elasticsearch-java:jar:9.5.6:compile - omitted for conflict with 7.17.29)
```

Two of the three versions no longer exist by the time the code is written, and they do not fail as missing JARs but as missing members of classes that are present:

```
plain7  ElasticsearchClient from elasticsearch-java-7.17.29.jar   server 7.17.29
java.lang.NoClassDefFoundError: co/elastic/clients/json/jackson/Jackson3JsonpMapper
    at naive.Plain8.run (Plain8.java:17)
```

`Jackson3JsonpMapper` arrived in the 8.x client. The 7.17 jar that won the race has no such class.

Force all three JARs onto the classpath by hand and nothing is fixed, because first copy wins per name. With the 9.x jar ahead of the 8.x jar, the 8.x code path ran 9.x request builders against an 8.x cluster:

```
co.elastic.clients.transport.TransportException:
node: http://localhost:9201/, status: 400, [es/ping] Expecting a response body, but none was sent
```

The ping came back 400 from a healthy cluster. Same code, same JARs, different order.

The overlap differs per major:

| | 7.17.29 | 8.19.24 | 9.5.6 |
|---|---|---|---|
| high-level client | `co.elastic.clients.*` | `co.elastic.clients.*` | `co.elastic.clients.*` |
| transport class | `…transport.rest_client.RestClientTransport` | same FQN as 7.x | `…transport.rest5_client.Rest5ClientTransport` |
| low-level client | `org.elasticsearch.client:elasticsearch-rest-client` 7.17.18 | `…:8.19.18` | `co.elastic.clients:elasticsearch-rest5-client` 9.5.6 |
| JSON mapper class | `JacksonJsonpMapper` (Jackson 2) | `Jackson3JsonpMapper` (Jackson 3) | `Jackson3JsonpMapper` (Jackson 3) |
| Jackson declared by the client POM | none, you add Jackson 2 | `tools.jackson` 3.0.0, runtime scope | `tools.jackson` 3.1.0 and `com.fasterxml.jackson` 2.22.2, runtime scope |
| `jakarta.json` / `org.eclipse.parsson` | 2.0.1 / 1.0.5 | 2.1.3 / 1.1.9 | 2.1.3 / 1.1.9 |
| `io.opentelemetry` | none | 1.29.0 | 1.67.0 |
| `commons-logging` | 1.1.3 | 1.2 | 1.3.5 |
| HTTP stack | HttpClient 4.5.14, httpcore 4.4.12 | HttpClient 4.5.14, httpcore 4.4.16 | HttpClient 5.6.3, httpcore5 5.4.3 |

So 7 and 8 collide on the transport class itself, 9 collides with everyone on `co.elastic.clients.*`, and each major pins different Jackson, Jakarta JSON, OpenTelemetry, and logging versions. Relocating `co.elastic.clients` alone is not enough; the transitives collide the same way the client does.

## Version pairing is a server rule

Each Java client puts its own major in the `compatible-with` parameter of `Accept` and `Content-Type`. The server's parser decides. A `PUT /matrix/_doc/1` against each server answers with:

| server | cw=6 | cw=7 | cw=8 | cw=9 | cw=99 | cw=abc | plain `application/json` |
|---|---|---|---|---|---|---|---|
| 7.17.29 | 201 | 201 | 201 | 201 | 201 | 201 | 201 |
| 8.19.24 | 400 | 201 | 201 | 400 | 400 | 400 | 201 |
| 9.5.6 | 400 | 400 | 201 | 201 | 400 | 400 | 201 |

8.19 and 9.5 each accept their own major and one back, which is the documented rule: REST API compatibility is honored across one major version. 7.17 accepts everything, including a value that is not a number, because it shipped before the check was tightened.

Run the three clients against the three clusters and the asymmetry is what decides the design:

| | 7.17.29 | 8.19.24 | 9.5.6 |
|---|---|---|---|
| **7.17.29 client** | ok | ok | refused |
| **8.19.24 client** | ok | ok | ok |
| **9.5.6 client** | ok | refused | ok |

The refusal that matters is the third row. The newest client is not a superset: the 9.x client cannot index into an 8.19 cluster, and the server says so:

```
es9.co.elastic.clients.elasticsearch._types.ElasticsearchException: [es/index] failed:
[media_type_header_exception] Invalid media-type value on headers [Content-Type, Accept];
caused by: [status_exception] Accept version must be either version 8 or 7, but found 9.
Accept=application/vnd.elasticsearch+json; compatible-with=9
```

`ELASTIC_CLIENT_APIVERSIONING=true` changes nothing: it is a server setting, the string appears in none of the three client jars, and there is no client-side switch to lean on. The documentation pairs the 8.x client with 8.19 servers and the 9.x client with 9.x, and calls anything else forward compatibility without guarantees.

I want the client that matches the cluster, and that forces three of them into one process.

## Design

The unit of isolation is a build module, not a class. One module per client version owns its own relocated copy of that client and its tree, one shared module holds the port, and the modules never depend on each other.

```mermaid
flowchart LR
    OP["operator<br/>search.client=es9"] -->|"read at load time"| FAC["SearchClients<br/>factory"]
    FAC -->|"ServiceLoader ▻ / providers ◅"| P["port<br/>SearchClient"]
    P -->|"selected"| A9["es9 adapter"]
    P -.->|"registered, never instantiated"| A8["es8 adapter"]
    P -.->|"registered, never instantiated"| A7["es7 adapter"]
    A9 --> C9["es9.co.elastic.clients.*<br/>es9.tools.jackson.*"]
    A8 --> C8["es8.co.elastic.clients.*<br/>es8.org.elasticsearch.client.*"]
    A7 --> C7["es7.co.elastic.clients.*<br/>es7.com.fasterxml.jackson.*"]
    C9 -->|"index and search ▻ / json ◅"| E9[("Elasticsearch 9.5.6<br/>node 1, node 2, ...")]
    C8 -->|"index and search ▻ / json ◅"| E8[("Elasticsearch 8.19.24<br/>node 1, node 2, ...")]
    C7 -->|"index and search ▻ / json ◅"| E7[("Elasticsearch 7.17.29<br/>node 1, node 2, ...")]
```

The port alone is not enough. An interface separates the code. It does not separate the class files. If all three adapters keep the original names, the JVM still resolves one `co.elastic.clients.elasticsearch.ElasticsearchClient` for the whole process, and the two adapters that lost the race silently run on the winner's classes. Relocation is what makes the versions coexist.

## Multi-module build

Six modules under one aggregator, `naive` itself an aggregator of four. Only the adapters and the three `plain*` modules name a client library, `app` names none, and no child POM repeats a version.

```xml
<groupId>io.github.mschonaker</groupId>
<artifactId>es-client-relocation</artifactId>
<version>1.0.0</version>
<packaging>pom</packaging>

<modules>
  <module>port</module>
  <module>es7-adapter</module>
  <module>es8-adapter</module>
  <module>es9-adapter</module>
  <module>app</module>
  <module>naive</module>
</modules>

<properties>
  <maven.compiler.release>17</maven.compiler.release>
  <es7.version>7.17.29</es7.version>
  <es8.version>8.19.24</es8.version>
  <es8.rest.version>8.19.25</es8.rest.version>
  <es9.version>9.5.6</es9.version>
  <jackson2.version>2.22.0</jackson2.version>
  <shade.version>3.6.2</shade.version>
  <junit.version>6.1.3</junit.version>
  <testcontainers.version>2.0.5</testcontainers.version>
  <slf4j.version>2.0.20</slf4j.version>
</properties>

<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.junit</groupId><artifactId>junit-bom</artifactId>
      <version>${junit.version}</version><type>pom</type><scope>import</scope>
    </dependency>
    <dependency>
      <groupId>org.testcontainers</groupId><artifactId>testcontainers-bom</artifactId>
      <version>${testcontainers.version}</version><type>pom</type><scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<build>
  <pluginManagement>
    <plugins>
      <plugin>
        <artifactId>maven-shade-plugin</artifactId>
        <version>${shade.version}</version>
      </plugin>
    </plugins>
  </pluginManagement>
</build>
```

`pluginManagement` carries weight because every adapter repeats the same execution block and changes only its relocation roots: an unchecked plugin version would shade one module differently from the others.

Two reactor rules follow. A shaded artifact exists only after `package`, because `shade` replaces the module's main artifact, so `mvn test` on the reactor builds `app` against unshaded `target/classes` and fails the way `naive` fails deliberately: build and install, then test. And a reactor resolves a sibling from its in-memory POM, not the reduced POM that `shade` writes to disk, so `app` excludes the client groups from all three adapters and declares `port` itself.

## Port

```java
public interface SearchClient extends AutoCloseable {

    String id();

    void index(String index, String documentId, String json) throws IOException;

    List<String> search(String index, String query) throws IOException;

    @Override
    void close() throws IOException;
}
```

Documents cross the boundary as JSON strings and hits come back as JSON strings, so no `ElasticsearchClient`, `SearchRequest`, or `JsonData` reaches the application. One extra type is the provider interface:

```java
public interface SearchClientProvider {

    String id();

    SearchClient open(URI endpoint);
}
```

## Adapters

Each adapter implements the port against one client's own API, so the three files differ.

```java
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
    public void index(String index, String documentId, String json) throws IOException {
        client.index(i -> i.index(index).id(documentId)
            .refresh(Refresh.WaitFor).withJson(new StringReader(json)));
    }
    // search(), id(), close()
}
```

```java
public final class Es9SearchClient implements SearchClient {

    private final Rest5Client rest;
    private final ElasticsearchClient client;

    public Es9SearchClient(URI endpoint) {
        this.rest = Rest5Client.builder(endpoint).build();
        this.client = new ElasticsearchClient(
            new Rest5ClientTransport(rest, new Jackson3JsonpMapper()));
    }
    // index(), search(), id(), close()
}
```

```java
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
}
```

Three differences. 7.17 has no `withJson(Reader)` overload, only `withJson(JsonParser, JsonpMapper)`, so the 7 adapter builds the parser itself. 7.17 has no `Jackson3JsonpMapper`, so it uses Jackson 2 and reads hits as `JsonData` while 8 and 9 read `tools.jackson.databind.JsonNode`. 9.5 takes a `java.net.URI` in its builder where 7 and 8 want an `org.apache.http.HttpHost` and 9 wants nothing from HttpComponents in that call. None of it leaks past the adapter.

Both 8.x and 9.x declare Jackson 3 at runtime scope only, and 7.x declares no Jackson at all, so every adapter adds its mapper dependency explicitly: `tools.jackson.core:jackson-databind` 3.0.0 and 3.1.0 for 8 and 9, `com.fasterxml.jackson.core:jackson-databind` 2.22.0 for 7.

## Relocation

Each adapter shades its client and its colliding transitives under a private root. Gradle knows this as the Shadow plugin's `relocate`.

```xml
<plugin>
  <artifactId>maven-shade-plugin</artifactId>
  <version>3.6.2</version>
  <executions>
    <execution>
      <phase>package</phase>
      <goals><goal>shade</goal></goals>
      <configuration>
        <createDependencyReducedPom>true</createDependencyReducedPom>
        <relocations>
          <relocation>
            <pattern>co.elastic.clients</pattern>
            <shadedPattern>es8.co.elastic.clients</shadedPattern>
          </relocation>
          <relocation>
            <pattern>org.elasticsearch.client</pattern>
            <shadedPattern>es8.org.elasticsearch.client</shadedPattern>
          </relocation>
          <relocation>
            <pattern>com.fasterxml.jackson</pattern>
            <shadedPattern>es8.com.fasterxml.jackson</shadedPattern>
          </relocation>
          <!-- org.apache.http, org.apache.hc, org.apache.commons.codec,
               org.apache.commons.logging, tools.jackson, jakarta.json,
               org.eclipse.parsson, io.opentelemetry, javax.annotation:
               same two lines each -->
        </relocations>
        <transformers>
          <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
        </transformers>
        <filters>
          <filter>
            <artifact>io.github.mschonaker:port</artifact>
            <excludes><exclude>**</exclude></excludes>
          </filter>
          <filter>
            <artifact>org.slf4j:slf4j-api</artifact>
            <excludes><exclude>**</exclude></excludes>
          </filter>
        </filters>
      </configuration>
    </execution>
  </executions>
</plugin>
```

Three settings carry the isolation.

`<createDependencyReducedPom>true</createDependencyReducedPom>`, because otherwise the adapter's published POM still lists `elasticsearch-java` and every consumer pulls an unshaded copy next to the shaded one. It also drops the port, which is why `app` declares the port itself.

The `port` filter keeps the shared interface out of the adapter jars. Three copies of one API on one classpath is a split-class problem.

The `slf4j-api` filter keeps the logging API out. The 9.x HTTP layer pulls `slf4j-api` 1.7.36, which fights the application's 2.x binding inside a fat jar, and classpath order decides the winner. The application owns logging: ship the API and one binding at the top level.

`javax.annotation` is relocated too, and only JPMS told me why. See Failure modes.

One command says whether the relocation is clean, for any adapter:

```bash
unzip -Z1 es8-adapter/target/es8-adapter-1.0.0.jar \
  | grep -cE '^(co/elastic|org/elasticsearch|com/fasterxml|tools/jackson|jakarta/json|org/apache/http)/'
```

It prints `0` for all three. Sizes: 14 MB, 20 MB, 21 MB per adapter, 55 MB for the application jar that merges all three without relocating anything again.

The adapter's own classes keep their original names. `io.github.mschonaker.search.es8.Es8SearchClient` sits unrelocated, because it implements the port and the application has to see it; relocation covers only what the module owns privately. Adding Elasticsearch 7 cost five files in one new module, one dependency in `app`, and one string in the test. Nothing changed in `port`, the 8.x module, the 9.x module, or `Main`.

## Registration and selection

```
META-INF/services/io.github.mschonaker.search.SearchClientProvider
    io.github.mschonaker.search.es8.Es8Provider
```

```java
public static SearchClient open(String id, URI endpoint) {
    ClassLoader loader = Thread.currentThread().getContextClassLoader();
    for (SearchClientProvider provider : ServiceLoader.load(SearchClientProvider.class, loader)) {
        if (provider.id().equals(id)) {
            return provider.open(endpoint);
        }
    }
    throw new IllegalArgumentException("no search client registered for " + id);
}
```

All three providers are on the classpath. Only the selected one builds a client, so the other two transports, connection pools, and dispatcher threads are never created.

`ServiceLoader` validates a public no-argument constructor while it locates a provider, before anything calls `get()`. That is why the port carries a second interface. Putting `Es8SearchClient` in the services file with a `URI` constructor failed discovery outright:

```
java.util.ServiceConfigurationError: io.github.mschonaker.search.SearchClient:
io.github.mschonaker.search.es8.Es8SearchClient Unable to get public no-arg constructor
```

So the services file names a two-line provider, and the client keeps the constructor it wants.

The loader is the thread context class loader, passed explicitly. In a servlet container the application class loader cannot see a provider in another application's archive; the request thread's TCCL can, and the javadoc warns against caching such a loader VM-wide.

## Experiment

Three clusters from the official images, through Testcontainers 2.0.5 (artifact `org.testcontainers:testcontainers-elasticsearch`): 7.17.29 (Lucene 8.11.3), 8.19.24 (9.12.2), 9.5.6 (10.5.2), single node, `xpack.security.enabled=false`.

One contract test, parameterized over the three ids. The only variable is the property:

```java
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
    }
}
```

Relocation breaks where a library reflects on itself, serializes by type, or loads a resource by name, so the test writes a document and reads it back. A `ping()` passes with a broken client; the Jackson and Jakarta JSON path does not.

The decisive test instantiates all three in one JVM, three live clusters at once:

```java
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
}
```

```bash
mvn clean install
```

```
client=es7 endpoint=http://localhost:52780 hit={"text":"hello from the es7 adapter","client":"es7"}
client=es8 endpoint=http://localhost:52782 hit={"text":"hello from the es8 adapter","client":"es8"}
client=es9 endpoint=http://localhost:52792 hit={"text":"hello from the es9 adapter","client":"es9"}
es7 on http://localhost:52780 -> [{"text":"alpha written by the seven client","client":"es7"}]
es8 on http://localhost:52782 -> [{"text":"bravo written by the eight client","client":"es8"}]
es9 on http://localhost:52792 -> [{"text":"charlie written by the nine client","client":"es9"}]
Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

The same artifact against three running clusters, chosen by the operator's flag:

```bash
java -Dsearch.client=es7 -Dsearch.endpoint=http://localhost:9200 -jar app-1.0.0.jar
java -Dsearch.client=es8 -Dsearch.endpoint=http://localhost:9201 -jar app-1.0.0.jar
java -Dsearch.client=es9 -Dsearch.endpoint=http://localhost:9202 -jar app-1.0.0.jar
```

```
selected=es7 hits=[{"text":"hello from es7","client":"es7"}]
selected=es8 hits=[{"text":"hello from es8","client":"es8"}]
selected=es9 hits=[{"text":"hello from es9","client":"es9"}]
```

## Failure modes

**Relocation rewrites constants, not names built at runtime.** The shade plugin maps any string constant that matches a relocation pattern, so `Class.forName("co.elastic.clients.elasticsearch.ElasticsearchClient")` inside an adapter became a lookup for `es8.co...` and worked. What breaks is a name that is assembled or supplied outside the class file:

```
fromConstant      -> es8.co.elastic.clients.elasticsearch.ElasticsearchClient
fromAssembledName -> java.lang.ClassNotFoundException: co.elastic.clients.elasticsearch.ElasticsearchClient
fromProperty      -> java.lang.ClassNotFoundException: co.elastic.clients.elasticsearch.ElasticsearchClient
```

`fromAssembledName` builds the name with `String.join(".", "co", "elastic", ...)`, so no constant matches the pattern. `fromProperty` reads it from configuration. A config value, a database column, a queue message, or a `-D` flag that still holds the original name fails at runtime. The rewrite reaches beyond class names: Jakarta JSON's provider property constant became `es9.jakarta.json.provider`, so `-Djakarta.json.provider=...` no longer reaches the relocated copy. Resource paths move too, so `getResourceAsStream("co/elastic/clients/version.properties")` returns null and the relocated path reads `8.19.24`.

**Service files collide.** `META-INF/services` entries are keyed by filename, so merging three adapter jars into one fat jar keeps one line and drops the others unless you add `ServicesResourceTransformer`. Without it the run failed with `IllegalArgumentException: no search client registered for es9`.

**JSON polymorphism that stores class names breaks.** The wire format does not store Java class names, and the client's union types resolve on a tag read from the JSON, which is why serialization survived here. Documents you write are a different case: a payload carrying `@class` or `@type` gets a relocated name written into the index, and the two names stop being interchangeable in both directions.

**Do not relocate what the host owns.** Move the client and its private tree, the twelve patterns in the block above. Leave the shared port and `org.slf4j` alone. Relocating Jackson or HttpClient is safe inside an adapter because nothing outside shares them. Relocating SLF4J gives the adapter a private logger that binds to nothing and your logs go silent.

**JPMS forbids split packages.** Two raw client jars cannot sit on the module path together, which is a classpath problem JPMS turns into a startup error:

```
java.lang.module.ResolutionException: Module client9 contains package
co.elastic.clients.elasticsearch.sql.query, module client8 exports package
co.elastic.clients.elasticsearch.sql.query to client9
```

Two modules cannot export the same package to a module that reads both. The classpath hides this, the module path does not. After relocation the three adapters resolve side by side, and the same check caught a second collision:

```
ResolutionException: Module a9 contains package javax.annotation.meta,
module a8 exports package javax.annotation.meta to a9
```

That is `jsr305`, pulled in by all three clients and copied unrelocated into all three jars. One more relocation entry for `javax.annotation` cleared it. JPMS found a second collision the classpath had absorbed silently.

**Three clients means three of everything.** Each brings its own pool and dispatcher threads. One JVM, all three clients open:

```
threads at start = 6
threads es7 open = 21, new: [pool-N-thread-N, I/O dispatcher N]
threads es8 open = 36, new: [elasticsearch-rest-client-N-thread-N]
threads es9 open = 51
threads es9 closed = 36
threads es8 closed = 21
threads es7 closed = 6
```

Fifteen threads per client plus sockets, and closing each returned them. Selecting lazily at load time is what keeps two unused clients from costing you thirty threads and two connection pools.

**Stack traces show relocated names.** The failures above read `es9.co.elastic.clients...`, `es7.org.elasticsearch.client...`. Symbols still resolve, source lookups do not, and the prefix is noise in a log query.

**Licensing is two checks.** The client POM declares Apache-2.0. The server is not: the source is triple-licensed under AGPLv3, SSPLv1, and the Elastic License 2.0, with parts under the Elastic License only. Shading changes neither, so keep the `LICENSE`, `NOTICE`, and `DEPENDENCIES` files the plugin merges into `META-INF`.

**This is a migration tool.** A private package root for every client class, a 55 MB jar, and traces nobody recognizes is a price worth paying for the length of a migration, not as a design. When the fleet is on one version, drop the unused adapters, then the port, and use the client directly. Keep the adapters thin meanwhile: each port method is one you implement per supported version.

## Advantages, caveats, and alternatives

This design buys one artifact that serves every cluster, a choice made at load time, and isolation that survives a JPMS module path. It costs a 55 MB jar, one implementation of every port method per version, relocated names in every stack trace, and the two build rules above.

**One client for all clusters.** Advantage: no shading, one dependency, no port, and it worked across all three of my clusters from the 8.x client. Caveat: the reach comes from how each server parses `compatible-with`, not from a support commitment, the workload was one index and one match query, and a 9.x client is refused by 8.19 outright. Take it when you have audited every endpoint you call and can live without 9.x features.

**Build profiles, two artifacts, or one container image per version.** Advantage: dead simple, no relocation, no relocated traces, and the closest competitor when the orchestrator may pick an image. Caveat: the decision lands before or at deploy time rather than at load time, so a fleet that mixes versions inside one process is out of reach, and a pipeline that pins one tag everywhere cannot use the image variant at all.

**One class loader per version.** Advantage: keeps the original package names, needs no build plugin, and works when you do not control the build. Caveat: loader lifecycle becomes yours forever, covering reflection, the TCCL, and serialization across loaders, and a mistake returns the same wrong-object errors with worse stack traces.

**JPMS module layers.** Advantage: the platform does the isolation and split packages become impossible rather than tolerated. Caveat: needs a modular build and a framework that lives with layers, which most Spring Boot and Quarkus applications are not.

**A thin client over `java.net.http`.** Advantage: no third-party client on the classpath at all, so there is nothing to collide. Caveat: you take on aggregations, ES|QL, and every generated request model, which is maintaining a code generator Elastic already runs.

**A sidecar that owns the version.** Advantage: several services migrate at once and the version decision sits with one platform team. Caveat: a network hop and a deployment that a single service does not need. It is this design's module-per-version boundary pushed out of the process, so it is worth taking when you would rather run a service than a build.

**Wait for the framework.** Advantage: free, and the supported path. Caveat: it only works if the migration can wait.

## References

Official sources:

- Elasticsearch Java client, compatibility policy and support table: https://www.elastic.co/docs/reference/elasticsearch/clients/java
- Elasticsearch Java client, connecting and transports: https://www.elastic.co/docs/reference/elasticsearch/clients/java and https://www.elastic.co/docs/reference/elasticsearch/clients/java/transport/rest5-client
- Elasticsearch Java client license, Apache-2.0: https://github.com/elastic/elasticsearch-java/blob/main/LICENSE.txt
- Elasticsearch REST API compatibility, the `compatible-with` parameter and the one-major rule: https://www.elastic.co/docs/reference/elasticsearch/rest-apis/compatibility
- maven-shade-plugin, Relocating Classes (v3.6.2): https://maven.apache.org/plugins/maven-shade-plugin/examples/class-relocation.html
- maven-shade-plugin, Resource Transformers (`ServicesResourceTransformer`): https://maven.apache.org/plugins/maven-shade-plugin/examples/resource-transformers.html
- `java.util.ServiceLoader` javadoc, JDK 17 (provider-configuration files, `stream()`, provider constructor, TCCL caching note): https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/util/ServiceLoader.html
- `java.lang.module` package javadoc, JDK 17, "Step 2: Computing the readability graph" (the rule that makes split packages fail resolution): https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/lang/module/package-summary.html
- Testcontainers Elasticsearch module (artifact rename, 7.17, 8.19, and 9.x tags): https://java.testcontainers.org/modules/elasticsearch/
- Elastic License 2.0: https://www.elastic.co/licensing/elastic-license
- Elasticsearch source license header: https://github.com/elastic/elasticsearch/blob/main/LICENSE.txt

Ecosystem sources: none used. Versions read from `maven-metadata.xml` on Maven Central on 2026-11-15: `elasticsearch-java` 7.17.29, 8.19.24, 9.5.6; `elasticsearch-rest-client` 7.17.29 and 8.19.25; `elasticsearch-rest5-client` 9.5.6; `maven-shade-plugin` 3.6.2; `testcontainers-elasticsearch` 2.0.5; `lucene-core` 9.12.3 and 10.6.0; `kafka-clients` 3.9.2 and 4.4.0; `jackson-databind` 2.22.2 and `tools.jackson.core:jackson-databind` 3.3.0.
