# es-client-relocation

One deployable JAR that talks to Elasticsearch 7, 8, and 9. The operator picks the
client with `-Dsearch.client=es7|es8|es9` when the process starts.

The unit of isolation is a build module. One module per client version, each shading
its own client and dependency tree under a private root, plus one shared port module
that is never shaded. The modules never depend on each other.

Elasticsearch is only the instance. Any library that keeps its package names across a
major version has this problem.

## Is the collision real? Measure it

`tools/package-census.py` compares the package sets of two builds of one library.

```bash
python3 tools/package-census.py
```

```
== elasticsearch-java
   7.17.29 vs 8.19.24: 168 shared packages -> collision
   7.17.29 vs 9.5.6: 168 shared packages -> collision
   8.19.24 vs 9.5.6: 225 shared packages -> collision
== lucene-core
   9.12.3 vs 10.6.0: 33 shared packages -> collision
== kafka-clients
   3.9.2 vs 4.4.0: 70 shared packages -> collision
== jackson-databind 2 vs 3
   2.22.2 vs 3.3.0: 0 shared packages -> coexists
```

Jackson 3 renamed its root from `com.fasterxml.jackson` to `tools.jackson`, so it is
the counter-example: zero shared packages means no shading and no module per version.
Elasticsearch, Lucene, and the Kafka client kept their names, so they need this.

## Layout

| Module | Contents |
|--------|----------|
| `port` | `SearchClient`, `SearchClientProvider`, `SearchClients`. JDK types only. |
| `es7-adapter` | `Es7SearchClient`, `Es7Provider`, shaded under `es7.*` (14 MB) |
| `es8-adapter` | `Es8SearchClient`, `Es8Provider`, `NameProbe`, shaded under `es8.*` (20 MB) |
| `es9-adapter` | `Es9SearchClient`, `Es9Provider`, shaded under `es9.*` (21 MB) |
| `app` | `Main`, `ProbeMain`, Testcontainers tests, fat JAR (55 MB) |
| `naive` | The failure case: three plain modules, no relocation |

## Versions

| Component | Version |
|-----------|---------|
| JDK | release 17 |
| Maven | 3.10.0 |
| co.elastic.clients:elasticsearch-java | 7.17.29, 8.19.24, 9.5.6 |
| org.elasticsearch.client:elasticsearch-rest-client | 7.17.18 and 8.19.25 (7.x/8.x low level) |
| co.elastic.clients:elasticsearch-rest5-client | 9.5.6 (9.x low level) |
| tools.jackson.core:jackson-databind | 3.0.0 (es8), 3.1.0 (es9) |
| com.fasterxml.jackson.core:jackson-databind | 2.22.0 (es7) |
| org.apache.maven.plugins:maven-shade-plugin | 3.6.2 |
| org.testcontainers:testcontainers-elasticsearch | 2.0.5 |
| org.junit.jupiter | 6.1.3 |
| Elasticsearch containers | 7.17.29 (Lucene 8.11.3), 8.19.24 (9.12.2), 9.5.6 (10.5.2) |

## Build and test

Docker is required. The shaded adapter jar only exists after `package`, so build and
install before you run the app tests.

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

## One artifact, three clusters

```bash
docker run -d --rm --name es7demo -p 9200:9200 -e discovery.type=single-node \
  -e xpack.security.enabled=false -e ES_JAVA_OPTS="-Xms512m -Xmx512m" \
  docker.elastic.co/elasticsearch/elasticsearch:7.17.29
docker run -d --rm --name es8demo -p 9201:9200 -e discovery.type=single-node \
  -e xpack.security.enabled=false -e ES_JAVA_OPTS="-Xms512m -Xmx512m" \
  docker.elastic.co/elasticsearch/elasticsearch:8.19.24
docker run -d --rm --name es9demo -p 9202:9200 -e discovery.type=single-node \
  -e xpack.security.enabled=false -e ES_JAVA_OPTS="-Xms512m -Xmx512m" \
  docker.elastic.co/elasticsearch/elasticsearch:9.5.6
```

```bash
java -Dsearch.client=es7 -Dsearch.endpoint=http://localhost:9200 -jar app/target/app-1.0.0.jar
java -Dsearch.client=es8 -Dsearch.endpoint=http://localhost:9201 -jar app/target/app-1.0.0.jar
java -Dsearch.client=es9 -Dsearch.endpoint=http://localhost:9202 -jar app/target/app-1.0.0.jar
```

```
selected=es7 hits=[{"text":"hello from es7","client":"es7"}]
selected=es8 hits=[{"text":"hello from es8","client":"es8"}]
selected=es9 hits=[{"text":"hello from es9","client":"es9"}]
```

## Version pairing, measured

`PUT <server>/matrix/_doc/x` with `Accept` and `Content-Type` set to
`application/vnd.elasticsearch+json; compatible-with=N`, plus plain JSON:

| server | cw=6 | cw=7 | cw=8 | cw=9 | cw=99 | cw=abc | plain json |
|---|---|---|---|---|---|---|---|
| 7.17.29 | 201 | 201 | 201 | 201 | 201 | 201 | 201 |
| 8.19.24 | 400 | 201 | 201 | 400 | 400 | 400 | 201 |
| 9.5.6 | 400 | 400 | 201 | 201 | 400 | 400 | 201 |

Client by cluster, index plus search through the fat JAR:

| | 7.17.29 | 8.19.24 | 9.5.6 |
|---|---|---|---|
| es7 client | ok | ok | `media_type_header_exception` |
| es8 client | ok | ok | ok |
| es9 client | ok | `Accept version must be either version 8 or 7, but found 9` | ok |

`ELASTIC_CLIENT_APIVERSIONING=true` changes none of it. It is a server setting, and the
string does not appear in any of the three client jars.

## Names, resources, pools, threads

`NameProbe` lives inside the shaded es8 adapter, so its own class file is relocated.

```bash
java -Dprobe.class=co.elastic.clients.elasticsearch.ElasticsearchClient \
  -cp app/target/app-1.0.0.jar io.github.mschonaker.search.ProbeMain
```

```
fromConstant -> es8.co.elastic.clients.elasticsearch.ElasticsearchClient
fromAssembledName -> java.lang.ClassNotFoundException: co.elastic.clients.elasticsearch.ElasticsearchClient
fromProperty -> java.lang.ClassNotFoundException: co.elastic.clients.elasticsearch.ElasticsearchClient
getResourceAsStream(original) -> null
getResourceAsStream(relocated) -> 8.19.24
threads at start = 6
threads es7 open = 21, new: [pool-N-thread-N, I/O dispatcher N]
threads es8 open = 36, new: [elasticsearch-rest-client-N-thread-N]
threads es9 open = 51
threads es9 closed = 36
threads es8 closed = 21
threads es7 closed = 6
```

The shade plugin rewrites a whole string constant that matches a relocation pattern.
It cannot rewrite a name assembled at runtime or supplied from configuration. Jakarta
JSON's provider property constant became `es9.jakarta.json.provider`. Resource paths
move with the classes.

## The failure case

```bash
mvn -pl naive/demo dependency:tree -Dverbose | grep elasticsearch-java
```

```
|  +- co.elastic.clients:elasticsearch-java:jar:7.17.29:compile
|  \- (co.elastic.clients:elasticsearch-java:jar:8.19.24:compile - omitted for conflict with 7.17.29)
   \- (co.elastic.clients:elasticsearch-java:jar:9.5.6:compile - omitted for conflict with 7.17.29)
```

```bash
mvn -pl naive/demo exec:java -Des7.port=9200 -Des8.port=9201 -Des9.port=9202
```

```
plain7  ElasticsearchClient from elasticsearch-java-7.17.29.jar   server 7.17.29
java.lang.NoClassDefFoundError: co/elastic/clients/json/jackson/Jackson3JsonpMapper
    at naive.Plain8.run (Plain8.java:17)
```

Forcing all three client jars onto one classpath does not help. First copy wins per
class name, so the 8.x path ran 9.x builders against an 8.x cluster:

```
co.elastic.clients.transport.TransportException: node: http://localhost:9201/,
status: 400, [es/ping] Expecting a response body, but none was sent
```

JPMS reports the same collisions up front:

```bash
java --module-path client8.jar:client9.jar --add-modules ALL-MODULE-PATH --list-modules
```

```
java.lang.module.ResolutionException: Module client9 contains package
co.elastic.clients.elasticsearch.sql.query, module client8 exports package
co.elastic.clients.elasticsearch.sql.query to client9
```

The relocated adapters resolve side by side:

```bash
java --module-path es7-adapter/target/es7-adapter-1.0.0.jar:es8-adapter/target/es8-adapter-1.0.0.jar:es9-adapter/target/es9-adapter-1.0.0.jar:port/target/port-1.0.0.jar \
  --add-modules ALL-MODULE-PATH --list-modules | grep adapter
```

```
es7.adapter@1.0.0 file:/.../es7-adapter-1.0.0.jar automatic
es8.adapter@1.0.0 file:/.../es8-adapter-1.0.0.jar automatic
es9.adapter@1.0.0 file:/.../es9-adapter-1.0.0.jar automatic
```

## Evidence

Environment: macOS arm64, JDK 17 and 27, Maven 3.10.0, Docker 29.9.2. Every output
block above is the transcript of the command printed directly over it, run in this
directory. The package census comes from `tools/package-census.py`, which reads jar
entries from Maven Central. Re-run any of them to check the numbers in the article.

## Notes

- `dependency-reduced-pom.xml` is generated in each adapter. Without it, consumers
  resolve the unshaded client transitively and re-create the collision. The reduced POM
  drops the port too, so `app` declares the port itself.
- `app` also excludes the client groups from all three adapters, because a single
  reactor build still resolves adapters from their in-memory POMs.
- `org.slf4j:slf4j-api` is filtered out of all three shaded jars. The application owns
  the logging API and the binding. `httpclient5` fails with `NoClassDefFoundError:
  org/slf4j/LoggerFactory` when the host forgets it.
- `javax.annotation` (jsr305) is relocated. Two unrelocated copies are a split package
  and JPMS refuses the boot layer.
- `unzip -Z1 <adapter>.jar | grep -cE '^(co/elastic|org/elasticsearch|com/fasterxml|tools/jackson|jakarta/json|org/apache/http)/'`
  prints `0` for each adapter when relocation is complete.
- Dropping `ServicesResourceTransformer` from the app merge leaves one provider line
  in `META-INF/services/io.github.mschonaker.search.SearchClientProvider`, and the run fails
  with `IllegalArgumentException: no search client registered for es9`.
