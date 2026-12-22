# Spring Boot upgrade assistant

An AI agent that plans Spring Boot 3 to 4 upgrades, with a source for every step.

**Status:** early development. The Java and Python projects build and run their
tests, but there is no upgrade analysis yet.

## Layout

- `java/`: will hold the `pom.xml` parser, version gap report and MCP server
- `python/`: will hold the agent, command line, retrieval and evals

The two sides are separate builds and will talk only through MCP.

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
