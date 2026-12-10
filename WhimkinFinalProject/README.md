# Whimkin

A headless-first Java project for a forest-spirit village editor. This milestone is only the project skeleton: it contains types and placeholders, not a working editor or database integration.

## Build the skeleton

Use JDK 25 and Maven 3.9+. From this directory:

```powershell
mvn clean verify
java -cp target/classes whimkin.app.DemoCli
mvn -Pgui clean verify
```

On this Windows PC, Maven was using JDK 17 by default. To use the installed JDK 25 for just the current PowerShell session, run this before building:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25.0.5.1'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn --version
```

The CLI prints a scaffold notice and exits. Neither build needs running databases. Maven may download dependencies on first use. The optional `gui` profile adds the JavaFX dependency and compiles the GUI stubs; it does not start a window.

## Project map

- `src/main/java/whimkin`: domain records, DTOs, exceptions, persistence contracts/stubs, service stubs, and the headless entry point.
- `src/gui/java/whimkin/ui`: optional GUI placeholders.
- `src/test/java/whimkin`: named locations for planned tests; no feature tests yet.
- `docs`: [architecture](docs/ARCHITECTURE.md), [demo plan](docs/DEMO.md), and [testing plan](docs/TESTING.md).

Next milestone: confirm the lab JDK, then add MongoDB and Redis client startup checks.
