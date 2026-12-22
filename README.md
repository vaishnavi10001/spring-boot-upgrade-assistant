# Spring Boot upgrade assistant

An AI agent that plans Spring Boot 3 to 4 upgrades, with a source for every step.

**Status:** early development. The Java code can read a project's `pom.xml` and
work out its dependency versions, but there is no command to run it yet and no
upgrade analysis.

## Layout

- `java/`: holds the `pom.xml` parser; will hold the version gap report and MCP
  server
- `python/`: will hold the agent, command line, retrieval and evals

The two sides are separate builds and will talk only through MCP.

## Reading a project safely

The parser treats every project as untrusted. It only reads files inside the
project folder, never runs Maven, never uses the network, and refuses XML with a
`DOCTYPE`.

It reads the root `pom.xml` and any parent POMs stored in the project. When a
version can't be found there, it reports it as unknown with a reason. It lists
submodules, profiles and imported version lists (BOMs), but does not read or
apply them.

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
