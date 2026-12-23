# Spring Boot upgrade assistant

An AI agent that plans Spring Boot 3 to 4 upgrades, with a source for every step.

**Status:** early development. The Java code can read a project's `pom.xml` and
compare its dependency versions with Spring Boot 4.2.1. There is no command to
run it yet, and it does not write upgrade plans.

## Layout

- `java/`: holds the `pom.xml` parser and version gap report; will hold the MCP
  server
- `python/`: will hold the agent, command line, retrieval and evals

The two sides are separate builds and will talk only through MCP.

## Reading a project safely

The parser treats every project as untrusted. It only reads files inside the
project folder, never runs Maven, never uses the network, and never follows XML
entities to other files.

It reads the root `pom.xml` and any parent POMs stored in the project. When a
version can't be found there, it reports it as unknown with a reason. It lists
submodules, profiles and imported version lists (BOMs), but does not read or
apply them.

## Version gap report

For each dependency, the report shows the current version, the version Spring
Boot 4.2.1 manages, and what kind of change it is. Dependencies that Spring Boot
doesn't manage are listed separately. It also flags a Java version below 17, read
from Maven properties and the compiler plugin's settings.

The versions come from Spring's official lists, saved in
`java/src/main/resources/boot-versions` for 4.2.1 and the stable 3.x releases up
to December 2026. This keeps the tool offline and its results repeatable. To add
a release, run this from `java/` (needs Python 3.9 or later):

```bash
python3 scripts/save_boot_versions.py 3.5.0
```

## Setup

You need:

- JDK 21
- [uv](https://docs.astral.sh/uv/getting-started/installation/), which downloads
  Python 3.12 if you don't have it

Maven is not required, because the Maven wrapper downloads it.

Run the Java build and tests:

```bash
cd java && ./mvnw verify
```

Run the Python tests:

```bash
cd python && uv run pytest
```

If you have several JDKs on macOS, select 21 first:

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
```

## License

[MIT](LICENSE)
