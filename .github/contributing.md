# DebugTools Contributing Guide

Hi! We're really excited that you are interested in contributing to DebugTools

## Pull Request Guidelines

Checkout a topic branch from the relevant branch, e.g. `main`, and merge back against that branch.

## Development Setup

Use JDK 21 and [Maven](https://maven.apache.org/). From the repository root, build the Agent and install the shared libraries in your local Maven repository.

```sh
mvn -pl debug-tools-attach,debug-tools-common -am clean install -DskipTests -Dlicense.skip=true -Dspotless.skip=true
```

This creates `dist/debug-tools-agent.jar` and copies the versioned Agent into the IntelliJ IDEA plugin resources. Repeat this step after changing the Agent or shared libraries. Both plugins have their own build tools.

### IntelliJ IDEA

Use the included Gradle wrapper to download the IntelliJ Platform SDK, run the tests and build the ZIP in `debug-tools-idea/dist/`.

```sh
cd debug-tools-idea
./gradlew test buildPlugin
```

### OpenIDEA

Install Rust with the `wasm32-wasip2` target, Python 3.9+, Git and `patch`. From the repository root, run the following commands to create the package in `debug-tools-openidea/dist/`.

```sh
cd debug-tools-openidea
./scripts/build.sh
```

See the [OpenIDEA test prerequisites](../debug-tools-openidea/README.md#构建和验证) before running `./scripts/test.py`.
