#!/usr/bin/env python3
"""Report how many Java packages two builds of one library share.

A shared package is a package one process can load only once, which is what forces a
shaded module per version. A library that renamed its root packages across the major
version has no shared packages and needs neither.

Reads jar entries from Maven Central. No third-party dependencies.
"""
import io
import urllib.request
import zipfile

BASE = "https://repo1.maven.org/maven2/"

# label -> list of (display name, groupId, artifactId, version)
LIBS = {
    "elasticsearch-java": [
        ("7.17.29", "co.elastic.clients", "elasticsearch-java", "7.17.29"),
        ("8.19.24", "co.elastic.clients", "elasticsearch-java", "8.19.24"),
        ("9.5.6", "co.elastic.clients", "elasticsearch-java", "9.5.6"),
    ],
    "lucene-core": [
        ("9.12.3", "org.apache.lucene", "lucene-core", "9.12.3"),
        ("10.6.0", "org.apache.lucene", "lucene-core", "10.6.0"),
    ],
    "kafka-clients": [
        ("3.9.2", "org.apache.kafka", "kafka-clients", "3.9.2"),
        ("4.4.0", "org.apache.kafka", "kafka-clients", "4.4.0"),
    ],
    # Jackson 3 and Jackson 2 are different coordinates on purpose: that is the point.
    "jackson-databind 2 vs 3": [
        ("2.22.2", "com.fasterxml.jackson.core", "jackson-databind", "2.22.2"),
        ("3.3.0", "tools.jackson.core", "jackson-databind", "3.3.0"),
    ],
}


def jar_url(group, artifact, version):
    return "%s%s/%s/%s/%s-%s.jar" % (
        BASE, group.replace(".", "/"), artifact, version, artifact, version)


def packages(spec):
    name, group, artifact, version = spec
    with urllib.request.urlopen(jar_url(group, artifact, version), timeout=180) as response:
        raw = response.read()
    found = set()
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        for entry in archive.namelist():
            if entry.endswith(".class") and not entry.startswith("META-INF"):
                pkg = entry.rsplit("/", 1)[0].replace("/", ".")
                if pkg and pkg != "module-info.class":
                    found.add(pkg)
    return name, group, found


def main():
    for label, specs in LIBS.items():
        measured = [packages(spec) for spec in specs]
        print("== %s" % label)
        for name, group, pkgs in measured:
            roots = sorted({p.split(".")[0] + "." + p.split(".")[1] for p in pkgs if "." in p})
            print("   %-8s %-28s %3d packages  roots: %s"
                  % (name, group, len(pkgs), ", ".join(roots[:3])))
        for i in range(len(measured)):
            for j in range(i + 1, len(measured)):
                left, right = measured[i], measured[j]
                shared = left[2] & right[2]
                verdict = "coexists" if not shared else "collision"
                print("   %s vs %s: %d shared packages -> %s"
                      % (left[0], right[0], len(shared), verdict))


if __name__ == "__main__":
    main()
